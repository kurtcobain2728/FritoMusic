package com.frito.music.service

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.frito.music.audio.AudioEffectManagerProvider
import com.frito.music.data.network.yt.PlaybackHttpClient
import com.frito.music.data.network.yt.StreamClientUtils
import com.frito.music.data.network.yt.YouTubeRepository
import com.frito.music.data.preferences.CrossfadePreferences
import com.frito.music.data.preferences.StorageCacheManager
import com.frito.music.downloader.OnlineQualityResolver
import com.frito.music.widget.FritoMusicWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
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
            .setBufferDurationsMs(60_000, 180_000, 500, 1_000)
            .setTargetBufferBytes(12 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        val mediaSourceFactory = DefaultMediaSourceFactory(createDataSourceFactory())
            .setLoadErrorHandlingPolicy(createLoadErrorPolicy())

        val player = ExoPlayer.Builder(this)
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

        val eqManager = AudioEffectManagerProvider.getManager(this)
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                eqManager.attachAudioSession(audioSessionId)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updateWidget()
                if (isPlaying) {
                    startCrossfadeMonitoring(player)
                } else {
                    if (!player.playWhenReady && !isPerformingHandover) {
                        crossfadeJob?.cancel()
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

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                    serviceRecoveryAttempts.clear()
                }
                updateWidget()
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!isUiControllerAttached) {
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

    // ── Motor de Crossfade real con superposición de audio (Dual-Player) ──
    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var crossfadeJob: Job? = null
    private var activeFadeJob: Job? = null
    private var serviceRecoveryJob: Job? = null
    private val serviceRecoveryAttempts = mutableMapOf<String, Int>()
    private var fadePlayer: ExoPlayer? = null
    private var isCrossfading = false
    private var isPerformingHandover = false
    private var preloadedMediaId: String? = null

    private fun getOrCreateFadePlayer(): ExoPlayer {
        fadePlayer?.let { return it }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(10_000, 30_000, 500, 1_000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val mediaSourceFactory = DefaultMediaSourceFactory(createDataSourceFactory())
            .setLoadErrorHandlingPolicy(createLoadErrorPolicy())

        val fp = ExoPlayer.Builder(this)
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
                            ?: YouTubeRepository.getStreamUrlNewPipeFirst(videoId).getOrNull()
                            ?: YouTubeRepository.getStreamUrl(videoId).getOrNull()
                    } else {
                        YouTubeRepository.getStreamUrlNewPipeFirst(videoId).getOrNull()
                            ?: YouTubeRepository.getStreamUrl(videoId).getOrNull()
                            ?: OnlineQualityResolver.resolveAlternativesOnly(this@MusicService, title, artist)
                                ?.streamUrl
                                ?.takeIf { YouTubeRepository.isStreamUrlPlayable(it) }
                    }
                }
            }

            if (isUiControllerAttached) return@launch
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
        serviceRecoveryJob?.cancel()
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
