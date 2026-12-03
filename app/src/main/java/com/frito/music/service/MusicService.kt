package com.frito.music.service

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.frito.music.audio.AudioEffectManagerProvider
import com.frito.music.audio.VolumeBoostAudioProcessor
import com.frito.music.data.network.yt.PlaybackHttpClient
import com.frito.music.data.network.yt.StreamClientUtils
import com.frito.music.data.network.yt.YouTubeRepository
import com.frito.music.data.preferences.AppBehaviorPreferences
import com.frito.music.data.preferences.CrossfadePreferences
import com.frito.music.data.preferences.StorageCacheManager
import com.frito.music.downloader.OnlineQualityResolver
import com.frito.music.widget.FritoMusicWidgetProvider
import com.music.innertube.YouTube
import com.music.innertube.models.WatchEndpoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException

@androidx.media3.common.util.UnstableApi
class MusicService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var cache: SimpleCache? = null

    private val mediaOkHttpClient: OkHttpClient
        get() = PlaybackHttpClient.client

    companion object {
        private val VIDEO_PARAM_REGEX = Regex("[?&]v=([A-Za-z0-9_-]{6,})")
        private val ITAG_PARAM_REGEX = Regex("[?&]itag=(\\d+)")
        const val LAZY_STREAM_SCHEME = "fritostream"
        @Volatile
        var isUiControllerAttached: Boolean = false
        @Volatile
        var isAppInForeground: Boolean = true

        @Volatile
        private var activeInstance: MusicService? = null

        private val _sleepTimerRemainingMs = MutableStateFlow(0L)
        val sleepTimerRemainingMs: StateFlow<Long> = _sleepTimerRemainingMs.asStateFlow()

        private val _sleepStopAfterCurrent = MutableStateFlow(false)
        val sleepStopAfterCurrent: StateFlow<Boolean> = _sleepStopAfterCurrent.asStateFlow()

        fun startSleepTimer(minutes: Int) {
            if (minutes <= 0) {
                cancelSleepTimer()
                return
            }
            _sleepStopAfterCurrent.value = false
            _sleepTimerRemainingMs.value = minutes * 60_000L
            activeInstance?.startSleepCountdown()
        }

        fun setSleepStopAfterCurrent() {
            activeInstance?.cancelSleepTimerInternal(clearAfterCurrent = false)
            _sleepTimerRemainingMs.value = 0L
            _sleepStopAfterCurrent.value = true
        }

        fun cancelSleepTimer() {
            activeInstance?.cancelSleepTimerInternal(clearAfterCurrent = true)
            _sleepTimerRemainingMs.value = 0L
            _sleepStopAfterCurrent.value = false
        }
    }

    /**
     * Resuelve URIs perezosas (`fritostream://<videoId>?t=...&a=...`) justo cuando
     * ExoPlayer o fadePlayer abren el stream en el hilo de red de Media3, evitando
     * errores con Uri.EMPTY y permitiendo que crossfade y widget funcionen incluso
     * sin pasar por la UI.
     */
    private fun resolveLazyUriAndBound(dataSpec: DataSpec): DataSpec {
        val uri = dataSpec.uri
        val effectiveSpec = if (uri.scheme == LAZY_STREAM_SCHEME) {
            val videoId = uri.host.orEmpty()
            val title = uri.getQueryParameter("t").orEmpty()
            val artist = uri.getQueryParameter("a").orEmpty()
            if (videoId.isBlank()) {
                throw IOException("ID de stream inválido en $uri")
            }
            val resolvedUrl = runBlocking(Dispatchers.IO) {
                YouTubeRepository.getStreamUrl(videoId).getOrNull()
                    ?: OnlineQualityResolver.resolveAlternativesOnly(this@MusicService, title, artist)?.streamUrl
                    ?: YouTubeRepository.resolveAlternateYouTubeStream(videoId, title, artist).getOrNull()
            } ?: throw IOException("No se pudo resolver stream perezoso para $videoId")
            dataSpec.buildUpon()
                .setUri(Uri.parse(resolvedUrl))
                .build()
        } else {
            dataSpec
        }
        return StreamClientUtils.boundRemoteStreamLength(effectiveSpec)
    }

    private fun createUpstreamDataSourceFactory(): DataSource.Factory {
        val okHttpFactory = OkHttpDataSource.Factory(mediaOkHttpClient)
        return DefaultDataSource.Factory(this, okHttpFactory)
    }

    /**
     * Política de errores de carga: un HTTP 401/403/404 es definitivo (URL
     * caducada o bloqueada por bot-detection). Devolver C.TIME_UNSET corta los reintentos
     * para que PlayerViewModel re-resuelva de inmediato.
     */
    private fun createLoadErrorPolicy(): LoadErrorHandlingPolicy =
        object : DefaultLoadErrorHandlingPolicy() {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val e = loadErrorInfo.exception
                if (e is HttpDataSource.InvalidResponseCodeException &&
                    (e.responseCode == 401 || e.responseCode == 403 || e.responseCode == 404)
                ) {
                    return C.TIME_UNSET
                }
                return super.getRetryDelayMsFor(loadErrorInfo)
            }
        }

    private fun createDataSourceFactory(): DataSource.Factory {
        val defaultDataSource = createUpstreamDataSourceFactory()

        val cachedDataSource: DataSource.Factory = cache?.let { cacheInstance ->
            CacheDataSource.Factory()
                .setCache(cacheInstance)
                .setUpstreamDataSourceFactory(defaultDataSource)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .setCacheKeyFactory { dataSpec ->
                    val uri = dataSpec.uri
                    val url = uri.toString()
                    val customKey = dataSpec.key
                    val baseVideoId = when {
                        !customKey.isNullOrEmpty() -> customKey.removePrefix("video_")
                        uri.scheme == LAZY_STREAM_SCHEME && !uri.host.isNullOrBlank() -> uri.host!!
                        else -> VIDEO_PARAM_REGEX.find(url)?.groupValues?.get(1)
                    }
                    if (baseVideoId.isNullOrBlank()) {
                        url
                    } else if (uri.scheme == "http" || uri.scheme == "https") {
                        val itag = uri.getQueryParameter("itag")
                            ?: ITAG_PARAM_REGEX.find(url)?.groupValues?.get(1)
                        when {
                            !itag.isNullOrBlank() -> "video_${baseVideoId}_itag_${itag}"
                            !uri.host.isNullOrBlank() -> "video_${baseVideoId}_alt_${uri.host.hashCode()}"
                            else -> "video_$baseVideoId"
                        }
                    } else {
                        "video_$baseVideoId"
                    }
                }
        } ?: defaultDataSource

        return ResolvingDataSource.Factory(cachedDataSource) { dataSpec ->
            resolveLazyUriAndBound(dataSpec)
        }
    }

    /**
     * RenderersFactory con VolumeBoostAudioProcessor incrustado en el AudioSink
     * para garantizar sobrevolumen real (100%–200%) tanto en archivos locales como
     * en streaming, en cualquier dispositivo Android.
     */
    private fun createBoostRenderersFactory(): DefaultRenderersFactory {
        val eqManager = AudioEffectManagerProvider.getManager(this)
        return object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                val boostProcessor = VolumeBoostAudioProcessor {
                    eqManager.getCurrentBoostPercentFast()
                }
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(boostProcessor))
                    .build()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()

        cache = try {
            val cacheDir = File(cacheDir, "stream-cache")
            val cacheLimit = StorageCacheManager.getMusicCacheLimitBytes(this)
            val evictor = LeastRecentlyUsedCacheEvictor(cacheLimit)
            val databaseProvider = StandaloneDatabaseProvider(this)
            SimpleCache(cacheDir, evictor, databaseProvider)
        } catch (e: Exception) {
            Log.w("MusicService", "No se pudo iniciar la caché de streams", e)
            null
        }
        PlayerCacheHolder.cache = cache

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(60_000, 180_000, 300, 1_000)
            .setTargetBufferBytes(12 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        val mediaSourceFactory = DefaultMediaSourceFactory(createDataSourceFactory())
            .setLoadErrorHandlingPolicy(createLoadErrorPolicy())

        val player = ExoPlayer.Builder(this, createBoostRenderersFactory())
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekParameters(SeekParameters.EXACT)
            .build()

        mediaSession = MediaSession.Builder(this, player).build()

        activeInstance = this

        val eqManager = AudioEffectManagerProvider.getManager(this)
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                eqManager.attachAudioSession(audioSessionId)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updateWidget()
                if (isPlaying) {
                    if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
                        eqManager.reapplyBoostIfNeeded()
                    }
                    startCrossfadeMonitoring(player)
                    startNextTrackPreloadMonitor(player)
                    startEarlyNextTrackWarmup(player)
                    if (_sleepTimerRemainingMs.value > 0L && sleepTimerJob?.isActive != true) {
                        startSleepCountdown()
                    }
                } else {
                    if (!player.playWhenReady && !isPerformingHandover) {
                        crossfadeJob?.cancel()
                        preloadMonitorJob?.cancel()
                        earlyWarmJob?.cancel()
                        cancelCrossfade(player)
                    }
                }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                if (repeatMode == Player.REPEAT_MODE_ONE) {
                    crossfadeJob?.cancel()
                    cancelCrossfade(player)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED &&
                    player.repeatMode == Player.REPEAT_MODE_OFF &&
                    AppBehaviorPreferences.isAutoplayEnabled(this@MusicService)
                ) {
                    triggerAutoplayRadioIfEligible(player, resumeImmediately = true)
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                    serviceRecoveryAttempts.clear()
                    preloadedNextMediaId = null
                    earlyWarmedNextMediaId = null
                }
                if (player.isPlaying) {
                    startEarlyNextTrackWarmup(player)
                }
                if (_sleepStopAfterCurrent.value && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    _sleepStopAfterCurrent.value = false
                    player.pause()
                    player.volume = 1f
                }
                updateWidget()
            }

            override fun onPlayerError(error: PlaybackException) {
                // Recuperar autónomamente siempre que la app esté en segundo plano o pantalla apagada
                // (no solo cuando se destruyó el controller): evita que se detenga en Doze al terminar una pista.
                if (!isUiControllerAttached || !isAppInForeground) {
                    recoverDetachedStreamPlayback(player)
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK && !isPerformingHandover) {
                    cancelCrossfade(player)
                }
            }
        })
        if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
            eqManager.attachAudioSession(player.audioSessionId)
        }
    }

    // ── Motor de Crossfade real, Precarga Inteligente, Autoplay Radio y Sleep Timer ──
    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var crossfadeJob: Job? = null
    private var activeFadeJob: Job? = null
    private var serviceRecoveryJob: Job? = null
    private var preloadMonitorJob: Job? = null
    private var earlyWarmJob: Job? = null
    private var nextTrackCacheJob: Job? = null
    private var autoplayJob: Job? = null
    private var sleepTimerJob: Job? = null
    private val serviceRecoveryAttempts = mutableMapOf<String, Int>()
    private var preloadedNextMediaId: String? = null
    private var earlyWarmedNextMediaId: String? = null
    private var lastAutoplaySeedVideoId: String? = null
    private var fadePlayer: ExoPlayer? = null
    private var isCrossfading = false
    private var isPerformingHandover = false
    private var preloadedMediaId: String? = null

    /**
     * Precarga y pre-buffer inteligente de la siguiente pista (funciona incluso con Crossfade DESACTIVADO
     * y con la pantalla bloqueada): cuando faltan ~25s, resuelve la URL del siguiente ítem si es perezoso
     * y descarga los primeros 2 MB (o hasta 12 MB en Wi-Fi) al SimpleCache compartido.
     */
    private fun startNextTrackPreloadMonitor(player: ExoPlayer) {
        preloadMonitorJob?.cancel()
        preloadMonitorJob = serviceScope.launch {
            while (isActive) {
                if (!player.isPlaying) {
                    delay(1_200L)
                    continue
                }
                val duration = player.duration
                val position = player.currentPosition
                if (duration <= 0L || position < 0L) {
                    delay(1_000L)
                    continue
                }
                val remainingMs = duration - position
                val triggerWindowMs = if (duration < 40_000L) duration / 2L else 25_000L

                if (remainingMs in 1_000L..triggerWindowMs) {
                    val nextIndex = player.nextMediaItemIndex
                    if (nextIndex == C.INDEX_UNSET) {
                        if (player.repeatMode == Player.REPEAT_MODE_OFF &&
                            AppBehaviorPreferences.isAutoplayEnabled(this@MusicService)
                        ) {
                            triggerAutoplayRadioIfEligible(player, resumeImmediately = false)
                        }
                    } else if (nextIndex in 0 until player.mediaItemCount) {
                        val nextItem = player.getMediaItemAt(nextIndex)
                        if (preloadedNextMediaId != nextItem.mediaId) {
                            preloadedNextMediaId = nextItem.mediaId
                            launchNextTrackPrefetch(player, nextIndex, nextItem)
                        }
                    }
                    delay(4_000L)
                } else {
                    val sleepMs = (remainingMs - triggerWindowMs).coerceIn(1_000L, 6_000L)
                    delay(sleepMs)
                }
            }
        }
    }

    private fun replaceLazyMediaItemUri(
        player: ExoPlayer,
        nextIndex: Int,
        expectedMediaId: String,
        videoId: String,
        resolvedUrl: String
    ) {
        if (nextIndex !in 0 until player.mediaItemCount || player.currentMediaItemIndex == nextIndex) {
            return
        }
        val currentAtNext = player.getMediaItemAt(nextIndex)
        if (currentAtNext.mediaId != expectedMediaId) return

        val updatedExtras = android.os.Bundle(currentAtNext.mediaMetadata.extras ?: android.os.Bundle()).apply {
            putString("path", resolvedUrl)
            putString("videoId", videoId)
        }
        val updatedMeta = currentAtNext.mediaMetadata.buildUpon()
            .setExtras(updatedExtras)
            .build()
        player.replaceMediaItem(
            nextIndex,
            currentAtNext.buildUpon()
                .setUri(Uri.parse(resolvedUrl))
                .setMediaMetadata(updatedMeta)
                .setCustomCacheKey(videoId)
                .build()
        )
    }

    /**
     * Pre-resolución temprana SOLO de URL del siguiente tema (1.5 s después de arrancar):
     * deja la URL real ya lista en el MediaItem sin escribir fragmentos parciales en caché.
     */
    private fun startEarlyNextTrackWarmup(player: ExoPlayer) {
        earlyWarmJob?.cancel()
        earlyWarmJob = serviceScope.launch {
            delay(1_500L)
            if (!player.isPlaying) return@launch
            val nextIndex = player.nextMediaItemIndex
            if (nextIndex == C.INDEX_UNSET || nextIndex !in 0 until player.mediaItemCount) return@launch
            val nextItem = player.getMediaItemAt(nextIndex)
            if (earlyWarmedNextMediaId == nextItem.mediaId) return@launch
            val nextUri = nextItem.localConfiguration?.uri ?: return@launch
            if (nextUri.scheme != LAZY_STREAM_SCHEME) {
                earlyWarmedNextMediaId = nextItem.mediaId
                return@launch
            }
            val videoId = nextItem.mediaMetadata.extras?.getString("videoId")
                ?: nextItem.localConfiguration?.customCacheKey
                ?: nextUri.host
                ?: return@launch
            if (videoId.isBlank()) return@launch

            earlyWarmedNextMediaId = nextItem.mediaId
            val title = nextItem.mediaMetadata.title?.toString().orEmpty()
            val artist = nextItem.mediaMetadata.artist?.toString().orEmpty()
            val expectedDurationMs = nextItem.mediaMetadata.extras?.getLong("durationMs") ?: 0L
            val expectedMediaId = nextItem.mediaId

            val resolvedUrl = withContext(Dispatchers.IO) {
                withTimeoutOrNull(14_000L) {
                    YouTubeRepository.getStreamUrl(videoId).getOrNull()
                        ?: OnlineQualityResolver.resolveAlternativesOnly(this@MusicService, title, artist)?.streamUrl
                        ?: YouTubeRepository.resolveAlternateYouTubeStream(videoId, title, artist, expectedDurationMs).getOrNull()
                }
            }
            if (!resolvedUrl.isNullOrBlank()) {
                replaceLazyMediaItemUri(player, nextIndex, expectedMediaId, videoId, resolvedUrl)
            }
        }
    }

    private fun launchNextTrackPrefetch(player: ExoPlayer, nextIndex: Int, nextItem: MediaItem) {
        val nextUri = nextItem.localConfiguration?.uri ?: return
        val uriStr = nextUri.toString()
        val isOnline = uriStr.startsWith("http://") ||
            uriStr.startsWith("https://") ||
            uriStr.startsWith("$LAZY_STREAM_SCHEME://")
        if (!isOnline) return

        val extras = nextItem.mediaMetadata.extras
        val videoId = extras?.getString("videoId")
            ?: nextItem.localConfiguration?.customCacheKey
            ?: nextUri.host.takeIf { nextUri.scheme == LAZY_STREAM_SCHEME }
            ?: return
        if (videoId.isBlank()) return

        val title = nextItem.mediaMetadata.title?.toString().orEmpty()
        val artist = nextItem.mediaMetadata.artist?.toString().orEmpty()
        val expectedMediaId = nextItem.mediaId

        nextTrackCacheJob?.cancel()
        nextTrackCacheJob = serviceScope.launch(Dispatchers.IO) {
            val resolvedUrl = if (nextUri.scheme == LAZY_STREAM_SCHEME) {
                withTimeoutOrNull(14_000L) {
                    YouTubeRepository.getStreamUrl(videoId).getOrNull()
                        ?: OnlineQualityResolver.resolveAlternativesOnly(this@MusicService, title, artist)?.streamUrl
                }
            } else {
                uriStr
            }

            if (resolvedUrl.isNullOrBlank()) return@launch

            // 1. Si era fritostream://, actualizar su MediaItem con la URL HTTPS real sin tocar la pista activa
            if (nextUri.scheme == LAZY_STREAM_SCHEME) {
                withContext(Dispatchers.Main) {
                    replaceLazyMediaItemUri(player, nextIndex, expectedMediaId, videoId, resolvedUrl)
                }
            }

            // 2. Pre-descargar bytes en SimpleCache usando CacheWriter (2 MB datos / hasta 12 MB en Wi-Fi)
            val cacheInstance = cache ?: return@launch
            runCatching {
                val prefetchBytes = if (
                    AppBehaviorPreferences.isOnWifi(this@MusicService) &&
                    AppBehaviorPreferences.isPreloadFullTrackOnWifi(this@MusicService)
                ) {
                    12L * 1024L * 1024L
                } else {
                    2L * 1024L * 1024L
                }
                val parsedUri = Uri.parse(resolvedUrl)
                val cacheKey = buildFormatSafeCacheKey(parsedUri, videoId)
                val upstream = createUpstreamDataSourceFactory()
                val cacheDataSource = CacheDataSource.Factory()
                    .setCache(cacheInstance)
                    .setUpstreamDataSourceFactory(upstream)
                    .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                    .createDataSourceForDownloading()

                val rawSpec = DataSpec.Builder()
                    .setUri(parsedUri)
                    .setPosition(0L)
                    .setLength(prefetchBytes)
                    .setKey(cacheKey)
                    .build()
                val boundedSpec = StreamClientUtils.boundRemoteStreamLength(rawSpec)
                CacheWriter(cacheDataSource, boundedSpec, null, null).cache()
                Log.d("MusicService", "Pre-buffer anticipado listo para $title ($videoId)")
            }.onFailure { e ->
                Log.d("MusicService", "Pre-buffer omitido para $videoId: ${e.message}")
            }
        }
    }

    private fun buildFormatSafeCacheKey(uri: Uri, baseVideoId: String): String {
        val url = uri.toString()
        val itag = uri.getQueryParameter("itag")
            ?: ITAG_PARAM_REGEX.find(url)?.groupValues?.get(1)
        return when {
            !itag.isNullOrBlank() -> "video_${baseVideoId}_itag_$itag"
            !uri.host.isNullOrBlank() -> "video_${baseVideoId}_alt_${uri.host.hashCode()}"
            else -> "video_$baseVideoId"
        }
    }

    /**
     * Autoplay / Radio continua nativa dentro de MusicService:
     * Cuando termina una canción buscada suelta o la última pista de Stream, encola canciones
     * relacionadas reales de YouTube Music incluso con la pantalla apagada.
     */
    private fun triggerAutoplayRadioIfEligible(player: ExoPlayer, resumeImmediately: Boolean) {
        val currentItem = player.currentMediaItem ?: return
        val currentUri = currentItem.localConfiguration?.uri?.toString().orEmpty()
        val isOnline = currentUri.startsWith("http://") ||
            currentUri.startsWith("https://") ||
            currentUri.startsWith("$LAZY_STREAM_SCHEME://")
        if (!isOnline) return

        val videoId = currentItem.mediaMetadata.extras?.getString("videoId")
            ?: currentItem.localConfiguration?.customCacheKey
            ?: return
        if (videoId.isBlank() || lastAutoplaySeedVideoId == videoId) return
        if (autoplayJob?.isActive == true) return

        lastAutoplaySeedVideoId = videoId
        val existingVideoIds = buildSet {
            for (i in 0 until player.mediaItemCount) {
                val item = player.getMediaItemAt(i)
                val vid = item.mediaMetadata.extras?.getString("videoId")
                    ?: item.localConfiguration?.customCacheKey
                if (!vid.isNullOrBlank()) add(vid)
            }
        }

        autoplayJob = serviceScope.launch {
            val relatedSongs = withContext(Dispatchers.IO) {
                withTimeoutOrNull(12_000L) {
                    YouTube.next(WatchEndpoint(videoId = videoId)).getOrNull()?.items
                        ?.filter { it.id.isNotBlank() && it.id !in existingVideoIds }
                        ?.distinctBy { it.id }
                        ?.take(12)
                        .orEmpty()
                }.orEmpty()
            }
            if (relatedSongs.isEmpty()) return@launch

            val baseCount = player.mediaItemCount
            val newItems = relatedSongs.mapIndexed { idx, song ->
                val artistStr = song.artists.joinToString(", ") { it.name }.ifBlank { "Stream" }
                val albumStr = song.album?.name ?: "Radio FritoMusic"
                val durationMs = (song.duration?.toLong() ?: 0L) * 1000L
                val lazyUri = Uri.Builder()
                    .scheme(LAZY_STREAM_SCHEME)
                    .authority(song.id)
                    .appendQueryParameter("t", song.title)
                    .appendQueryParameter("a", artistStr)
                    .build()
                val extras = android.os.Bundle().apply {
                    putString("path", lazyUri.toString())
                    putString("album", albumStr)
                    putString("videoId", song.id)
                    putLong("durationMs", durationMs)
                }
                val meta = MediaMetadata.Builder()
                    .setTitle(song.title)
                    .setArtist(artistStr)
                    .setAlbumTitle(albumStr)
                    .setExtras(extras)
                    .apply {
                        if (song.thumbnail.isNotBlank()) setArtworkUri(Uri.parse(song.thumbnail))
                    }
                    .build()
                MediaItem.Builder()
                    .setMediaId("autoplay_${System.currentTimeMillis()}_$idx")
                    .setUri(lazyUri)
                    .setCustomCacheKey(song.id)
                    .setMediaMetadata(meta)
                    .build()
            }

            val wasAtLast = player.currentMediaItemIndex >= baseCount - 1
            player.addMediaItems(newItems)
            if (resumeImmediately && wasAtLast && player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            }
            Log.i("MusicService", "Autoplay Radio encoló ${newItems.size} canciones relacionadas para $videoId")
        }
    }

    private fun startSleepCountdown() {
        sleepTimerJob?.cancel()
        val player = mediaSession?.player as? ExoPlayer ?: return
        sleepTimerJob = serviceScope.launch {
            while (isActive && _sleepTimerRemainingMs.value > 0L) {
                val rem = _sleepTimerRemainingMs.value
                // Fade-out suave en los últimos 5 segundos
                if (rem <= 5_000L && player.isPlaying) {
                    val vol = (rem.toFloat() / 5_000f).coerceIn(0.05f, 1f)
                    player.volume = vol
                }
                delay(500L)
                val nextRem = (_sleepTimerRemainingMs.value - 500L).coerceAtLeast(0L)
                _sleepTimerRemainingMs.value = nextRem
                if (nextRem == 0L) {
                    player.pause()
                    player.volume = 1f
                    break
                }
            }
        }
    }

    private fun cancelSleepTimerInternal(clearAfterCurrent: Boolean) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        (mediaSession?.player as? ExoPlayer)?.let { p ->
            if (!isCrossfading && !isPerformingHandover) p.volume = 1f
        }
        if (clearAfterCurrent) {
            _sleepStopAfterCurrent.value = false
        }
    }

    private fun getOrCreateFadePlayer(): ExoPlayer {
        fadePlayer?.let { return it }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(10_000, 30_000, 500, 1_000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val mediaSourceFactory = DefaultMediaSourceFactory(createDataSourceFactory())
            .setLoadErrorHandlingPolicy(createLoadErrorPolicy())

        val fp = ExoPlayer.Builder(this, createBoostRenderersFactory())
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                false
            )
            .build()
        fadePlayer = fp
        return fp
    }

    private fun startCrossfadeMonitoring(player: ExoPlayer) {
        crossfadeJob?.cancel()
        crossfadeJob = serviceScope.launch {
            CrossfadePreferences.configFlow(this@MusicService).collectLatest { config ->
                if (!config.enabled) {
                    if (player.volume < 1f) player.volume = 1f
                    if (isCrossfading || preloadedMediaId != null) {
                        cancelCrossfade(player)
                    }
                    return@collectLatest
                }

                while (isActive) {
                    if (!player.isPlaying || isCrossfading || isPerformingHandover) {
                        delay(400)
                        continue
                    }

                    if (player.repeatMode == Player.REPEAT_MODE_ONE) {
                        if (player.volume < 1f) player.volume = 1f
                        if (isCrossfading || preloadedMediaId != null) {
                            cancelCrossfade(player)
                        }
                        delay(800)
                        continue
                    }

                    val currentUri = player.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
                    val isOnline = currentUri.startsWith("http://") ||
                        currentUri.startsWith("https://") ||
                        currentUri.startsWith("$LAZY_STREAM_SCHEME://")
                    val isApplicable = if (isOnline) config.applyToOnline else config.applyToOffline

                    if (!isApplicable) {
                        if (player.volume < 1f) player.volume = 1f
                        delay(800)
                        continue
                    }

                    val duration = player.duration
                    val position = player.currentPosition
                    if (duration <= 0 || position <= 0) {
                        delay(350)
                        continue
                    }

                    val fadeMs = config.durationSeconds * 1000L
                    val remainingMs = duration - position
                    val nextIndex = player.nextMediaItemIndex

                    if (nextIndex == C.INDEX_UNSET) {
                        if (remainingMs in 100L..fadeMs) {
                            val progress = (remainingMs.toFloat() / fadeMs).coerceIn(0f, 1f)
                            player.volume = progress
                            delay(150)
                        } else {
                            if (player.volume < 1f) player.volume = 1f
                            val sleepMs = (remainingMs - fadeMs).coerceIn(250L, 4_000L)
                            delay(sleepMs)
                        }
                        continue
                    }

                    val preloadThresholdMs = fadeMs + 10_000L
                    if (remainingMs <= preloadThresholdMs) {
                        val nextItem = player.getMediaItemAt(nextIndex)
                        val nextUri = nextItem.localConfiguration?.uri
                        if (nextUri != null && nextUri != Uri.EMPTY && preloadedMediaId != nextItem.mediaId) {
                            try {
                                val fp = getOrCreateFadePlayer()
                                fp.stop()
                                fp.clearMediaItems()
                                fp.volume = 0f
                                fp.playbackParameters = player.playbackParameters
                                fp.setMediaItem(nextItem)
                                fp.prepare()
                                fp.pause()
                                preloadedMediaId = nextItem.mediaId
                                Log.d("MusicService", "Crossfade: Pre-bufferizado ${nextItem.mediaMetadata.title}")
                            } catch (e: Exception) {
                                Log.w("MusicService", "Error al pre-bufferizar pista de crossfade", e)
                            }
                        }
                    }

                    if (remainingMs in 300L..fadeMs) {
                        triggerOverlappingCrossfade(player, remainingMs.coerceAtMost(fadeMs), nextIndex)
                        delay(200)
                    } else {
                        val sleepMs = (remainingMs - preloadThresholdMs).coerceIn(250L, 5_000L)
                        delay(sleepMs)
                    }
                }
            }
        }
    }

    private fun triggerOverlappingCrossfade(player: ExoPlayer, effectiveFadeMs: Long, nextIndex: Int) {
        if (isCrossfading || isPerformingHandover || !player.isPlaying) return
        if (nextIndex !in 0 until player.mediaItemCount) return
        val nextItem = player.getMediaItemAt(nextIndex)
        val nextUri = nextItem.localConfiguration?.uri
        if (nextUri == null || nextUri == Uri.EMPTY) return

        val fp = getOrCreateFadePlayer()
        if (preloadedMediaId != nextItem.mediaId) {
            fp.stop()
            fp.clearMediaItems()
            fp.volume = 0f
            fp.playbackParameters = player.playbackParameters
            fp.setMediaItem(nextItem)
            fp.prepare()
            preloadedMediaId = nextItem.mediaId
        } else {
            fp.playbackParameters = player.playbackParameters
        }

        isCrossfading = true
        Log.i(
            "MusicService",
            "Iniciando Crossfade superpuesto (${effectiveFadeMs}ms): ${player.currentMediaItem?.mediaMetadata?.title} -> ${nextItem.mediaMetadata.title}"
        )

        activeFadeJob?.cancel()
        activeFadeJob = serviceScope.launch {
            var waitBuf = 0
            while (waitBuf < 16 && fp.playbackState != Player.STATE_READY) {
                delay(50)
                waitBuf++
            }

            if (!isCrossfading || !player.isPlaying) {
                cancelCrossfade(player)
                return@launch
            }

            fp.volume = 0f
            fp.play()

            val stepMs = 40L
            val steps = (effectiveFadeMs / stepMs).coerceAtLeast(1)

            for (i in 1..steps) {
                delay(stepMs)
                if (!isCrossfading || !player.isPlaying) break
                val progress = i.toFloat() / steps
                val angle = progress * (Math.PI / 2.0)

                val outVol = kotlin.math.cos(angle).toFloat().coerceIn(0f, 1f)
                val inVol = kotlin.math.sin(angle).toFloat().coerceIn(0f, 1f)

                player.volume = outVol
                fp.volume = inVol
            }

            val queueStillMatches = nextIndex in 0 until player.mediaItemCount &&
                player.getMediaItemAt(nextIndex).mediaId == nextItem.mediaId

            if (!isCrossfading || !player.isPlaying || !queueStillMatches) {
                cancelCrossfade(player)
                return@launch
            }

            isPerformingHandover = true
            try {
                player.volume = 0f
                val initialHandoffPos = fp.currentPosition
                player.seekTo(nextIndex, initialHandoffPos)
                player.play()

                var waitReady = 0
                while (waitReady < 25 && player.playbackState != Player.STATE_READY) {
                    delay(50)
                    waitReady++
                }
                val livePos = fp.currentPosition
                if (kotlin.math.abs(livePos - player.currentPosition) > 150L) {
                    player.seekTo(nextIndex, livePos)
                }

                player.volume = 1f
                fp.stop()
                fp.clearMediaItems()
                preloadedMediaId = null
            } finally {
                isPerformingHandover = false
                isCrossfading = false
            }
            Log.i("MusicService", "Crossfade superpuesto completado exitosamente")
        }
    }

    private fun cancelCrossfade(player: ExoPlayer) {
        activeFadeJob?.cancel()
        activeFadeJob = null
        isCrossfading = false
        preloadedMediaId = null
        fadePlayer?.stop()
        fadePlayer?.clearMediaItems()
        player.volume = 1f
    }

    private fun updateWidget() {
        val player = mediaSession?.player ?: return
        val currentItem = player.currentMediaItem
        val title = currentItem?.mediaMetadata?.title?.toString()
        val artist = currentItem?.mediaMetadata?.artist?.toString()
        val artworkUri = currentItem?.mediaMetadata?.artworkUri?.toString()
        FritoMusicWidgetProvider.notifyWidgetUpdate(
            context = this,
            title = title,
            artist = artist,
            isPlaying = player.isPlaying,
            albumUri = artworkUri
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            FritoMusicWidgetProvider.KEY_PLAY_PAUSE -> {
                mediaSession?.player?.let { p ->
                    if (p.mediaItemCount > 0) {
                        if (p.isPlaying) p.pause() else p.play()
                    }
                }
            }
            FritoMusicWidgetProvider.KEY_NEXT -> {
                mediaSession?.player?.let { p ->
                    if (p.mediaItemCount > 0) p.seekToNextMediaItem()
                }
            }
            FritoMusicWidgetProvider.KEY_PREV -> {
                mediaSession?.player?.let { p ->
                    if (p.mediaItemCount > 0) p.seekToPreviousMediaItem()
                }
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    /**
     * Recuperación autónoma cuando el UI controller (`PlayerViewModel`) no está adjunto
     * (pantalla bloqueada/app en segundo plano prolongado) para reanudar exactamente en `resumePosMs`.
     */
    private fun recoverDetachedStreamPlayback(player: ExoPlayer) {
        val currentIndex = player.currentMediaItemIndex
        val currentItem = player.currentMediaItem ?: return
        val extras = currentItem.mediaMetadata.extras
        val videoId = extras?.getString("videoId")
            ?: currentItem.localConfiguration?.customCacheKey
            ?: return
        if (videoId.isBlank()) return

        val attempt = (serviceRecoveryAttempts[videoId] ?: 0) + 1
        serviceRecoveryAttempts[videoId] = attempt
        val resumePosMs = player.currentPosition.coerceAtLeast(0L)
        val shouldResume = player.playWhenReady || player.isPlaying
        val targetMediaId = currentItem.mediaId

        if (attempt > 2) {
            if (player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
                if (shouldResume) player.play()
            } else {
                runCatching { player.stop() }
            }
            return
        }

        val title = currentItem.mediaMetadata.title?.toString().orEmpty()
        val artist = currentItem.mediaMetadata.artist?.toString().orEmpty()
        val expectedDurationMs = extras?.getLong("durationMs") ?: 0L
        serviceRecoveryJob?.cancel()
        serviceRecoveryJob = serviceScope.launch {
            val freshUrl = withContext(Dispatchers.IO) {
                YouTubeRepository.invalidateStreamUrl(videoId)
                PlayerCacheHolder.removeForVideoSync(videoId)
                withTimeoutOrNull(14_000L) {
                    if (attempt >= 2) {
                        OnlineQualityResolver.resolveAlternativesOnly(this@MusicService, title, artist)
                            ?.streamUrl
                            ?.takeIf { YouTubeRepository.isStreamUrlPlayable(it) }
                            ?: YouTubeRepository.resolveAlternateYouTubeStream(videoId, title, artist, expectedDurationMs).getOrNull()
                            ?: YouTubeRepository.getStreamUrlNewPipeFirst(videoId).getOrNull()
                            ?: YouTubeRepository.getStreamUrl(videoId).getOrNull()
                    } else {
                        YouTubeRepository.getStreamUrlNewPipeFirst(videoId).getOrNull()
                            ?: YouTubeRepository.getStreamUrl(videoId).getOrNull()
                            ?: OnlineQualityResolver.resolveAlternativesOnly(this@MusicService, title, artist)
                                ?.streamUrl
                                ?.takeIf { YouTubeRepository.isStreamUrlPlayable(it) }
                            ?: YouTubeRepository.resolveAlternateYouTubeStream(videoId, title, artist, expectedDurationMs).getOrNull()
                    }
                }
            }

            if (isUiControllerAttached && isAppInForeground) return@launch
            val activeItem = player.currentMediaItem ?: return@launch
            if (player.currentMediaItemIndex != currentIndex || activeItem.mediaId != targetMediaId) {
                return@launch
            }

            if (!freshUrl.isNullOrBlank()) {
                val updatedExtras = android.os.Bundle(extras ?: android.os.Bundle()).apply {
                    putString("path", freshUrl)
                    putString("videoId", videoId)
                }
                val updatedMeta = activeItem.mediaMetadata.buildUpon()
                    .setExtras(updatedExtras)
                    .build()
                player.replaceMediaItem(
                    currentIndex,
                    activeItem.buildUpon()
                        .setUri(Uri.parse(freshUrl))
                        .setMediaMetadata(updatedMeta)
                        .setCustomCacheKey(videoId)
                        .build()
                )
                if (resumePosMs > 1_000L) {
                    player.seekTo(currentIndex, resumePosMs)
                }
                player.prepare()
                if (shouldResume) player.play()
                Log.i("MusicService", "Recuperación en segundo plano exitosa para $videoId en ${resumePosMs}ms")
            } else if (attempt >= 2 && player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
                if (shouldResume) player.play()
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onDestroy() {
        activeInstance = null
        serviceRecoveryJob?.cancel()
        preloadMonitorJob?.cancel()
        earlyWarmJob?.cancel()
        nextTrackCacheJob?.cancel()
        autoplayJob?.cancel()
        sleepTimerJob?.cancel()
        crossfadeJob?.cancel()
        activeFadeJob?.cancel()
        serviceScope.cancel()
        fadePlayer?.release()
        fadePlayer = null
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        AudioEffectManagerProvider.getManager(this).release()
        PlayerCacheHolder.cache = null
        cache?.release()
        cache = null
        super.onDestroy()
    }
}
