package com.frito.music.ui.viewmodels

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.frito.music.data.models.AudioFile
import com.frito.music.data.models.LyricsUiState
import com.frito.music.data.network.yt.StreamClientUtils
import com.frito.music.data.network.yt.YouTubeRepository
import com.frito.music.data.preferences.AppBehaviorPreferences
import com.frito.music.data.repository.CustomNamesManager
import com.frito.music.data.repository.FavoritesRepository
import com.frito.music.data.repository.LyricsRepository
import com.frito.music.data.repository.PlaylistRepository
import com.frito.music.data.repository.RecapManager
import com.frito.music.data.repository.StreamHistoryManager
import com.frito.music.data.repository.YouTubeLoginManager
import com.frito.music.downloader.OnlineQualityResolver
import com.frito.music.service.MusicService
import com.frito.music.service.PlayerCacheHolder
import com.google.common.util.concurrent.ListenableFuture
import com.music.innertube.models.Album
import com.music.innertube.models.Artist
import com.music.innertube.models.SongItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class PlayerViewModel(application: Application) : AndroidViewModel(application) {
    private var mediaController: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying = _isPlaying.asStateFlow()

    private val _currentAudio = MutableStateFlow<AudioFile?>(null)
    val currentAudio = _currentAudio.asStateFlow()

    private val _currentQueue = MutableStateFlow<List<AudioFile>>(emptyList())
    val currentQueue: StateFlow<List<AudioFile>> = _currentQueue.asStateFlow()

    private val _currentQueueIndex = MutableStateFlow(0)
    val currentQueueIndex: StateFlow<Int> = _currentQueueIndex.asStateFlow()

    private val lyricsRepository = LyricsRepository(application)
    private val _lyricsState = MutableStateFlow<LyricsUiState>(LyricsUiState.Idle)
    val lyricsState: StateFlow<LyricsUiState> = _lyricsState.asStateFlow()
    private var lyricsJob: Job? = null

    private val _bestPartResult = MutableStateFlow<com.frito.music.utils.BestPartResult?>(null)
    val bestPartResult: StateFlow<com.frito.music.utils.BestPartResult?> = _bestPartResult.asStateFlow()
    private var bestPartJob: Job? = null

    fun setPreparingAudio(audio: AudioFile, videoId: String? = null) {
        _currentAudio.value = audio
        _currentVideoId.value = videoId
        loadLyricsForCurrentAudio()
        updateRealAudioFormat()
    }

    /**
     * Limpia el estado "preparando" cuando la resolución de la URL falla,
     * para que no quede un mini-player fantasma colgado. Si había una cola
     * sonando, restaura el track que realmente está sonando.
     */
    fun clearPreparingAudio() {
        val controller = mediaController
        if (controller != null && controller.mediaItemCount > 0 && controller.currentMediaItem != null) {
            _currentAudio.value = audioFilesMap[controller.currentMediaItem!!.mediaId]
                ?: _currentAudio.value
            _currentVideoId.value = videoIdsByMediaId[controller.currentMediaItem!!.mediaId]
                ?: _currentVideoId.value
        } else {
            _currentAudio.value = null
            _currentVideoId.value = null
        }
        loadLyricsForCurrentAudio()
        updateRealAudioFormat()
    }

    private val _progress = MutableStateFlow(0f)
    val progress = _progress.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs = _durationMs.asStateFlow()

    private val _shuffleModeEnabled = MutableStateFlow(false)
    val shuffleModeEnabled = _shuffleModeEnabled.asStateFlow()

    private val _repeatMode = MutableStateFlow(Player.REPEAT_MODE_OFF)
    val repeatMode = _repeatMode.asStateFlow()

    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private val _playbackPitch = MutableStateFlow(1.0f)
    val playbackPitch: StateFlow<Float> = _playbackPitch.asStateFlow()

    private val audioFilesMap = ConcurrentHashMap<String, AudioFile>()
    private val videoIdsByMediaId = ConcurrentHashMap<String, String>()

    private val _currentVideoId = MutableStateFlow<String?>(null)
    val currentVideoId: StateFlow<String?> = _currentVideoId.asStateFlow()

    private val _realAudioFormat = MutableStateFlow<RealAudioFormatInfo?>(null)
    val realAudioFormat: StateFlow<RealAudioFormatInfo?> = _realAudioFormat.asStateFlow()

    private val _autoplayEnabled = MutableStateFlow(AppBehaviorPreferences.isAutoplayEnabled(application))
    val autoplayEnabled: StateFlow<Boolean> = _autoplayEnabled.asStateFlow()

    val sleepTimerRemainingMs: StateFlow<Long> = MusicService.sleepTimerRemainingMs
    val sleepStopAfterCurrent: StateFlow<Boolean> = MusicService.sleepStopAfterCurrent

    private val _reconnectStreamBanner = MutableStateFlow<InterruptedStreamSession?>(null)
    val reconnectStreamBanner: StateFlow<InterruptedStreamSession?> = _reconnectStreamBanner.asStateFlow()
    private var lastInterruptedStreamSession: InterruptedStreamSession? = null
    private var bannerAutoDismissJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val pendingStreamVideoIds = ConcurrentHashMap<String, String>()
    private var streamResolver: (suspend (String) -> String?)? = null
    private var resolvingIndex = -1
    private var recoveryJob: Job? = null
    @Volatile
    private var queueGeneration = 0L
    private var lastRecordedMediaId: String? = null
    private val streamRecoveryAttempts = ConcurrentHashMap<String, Int>()
    private val alternativeOnlyVideoIds: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private var consecutiveStreamFailures = 0
    private val maxConsecutiveStreamFailures = 2

    private val favoritesRepository = FavoritesRepository(application)
    val favorites = favoritesRepository.favorites

    private val playlistRepository = PlaylistRepository(application)
    val playlists = playlistRepository.playlists

    val equalizerManager = com.frito.music.audio.AudioEffectManagerProvider.getManager(application)

    val isCurrentFavorite = combine(currentAudio, favoritesRepository.favorites) { audio, favs ->
        audio?.path?.takeIf { isLocalPath(it) }?.let { favs.contains(it) } ?: false
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    init {
        initializeController()
        startProgressUpdater()
        registerNetworkMonitor()
    }

    private fun registerNetworkMonitor() {
        val app = getApplication<Application>()
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val saved = lastInterruptedStreamSession ?: return
                viewModelScope.launch(Dispatchers.Main) {
                    delay(1_200L) // Esperar estabilidad real de red tras reconexión
                    val session = lastInterruptedStreamSession ?: return@launch
                    val currentlyPlayingOnline = _currentVideoId.value != null && _isPlaying.value
                    if (currentlyPlayingOnline) {
                        lastInterruptedStreamSession = null
                        return@launch
                    }
                    if (AppBehaviorPreferences.isAutoResumeStreamOnReconnect(app)) {
                        resumeInterruptedStreamSession()
                    } else {
                        _reconnectStreamBanner.value = session
                        bannerAutoDismissJob?.cancel()
                        bannerAutoDismissJob = viewModelScope.launch {
                            delay(8_500L)
                            if (_reconnectStreamBanner.value == session) {
                                _reconnectStreamBanner.value = null
                            }
                        }
                    }
                }
            }
        }
        networkCallback = callback
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, callback)
        }
    }

    fun dismissReconnectStreamBanner() {
        bannerAutoDismissJob?.cancel()
        _reconnectStreamBanner.value = null
        lastInterruptedStreamSession = null
    }

    fun resumeInterruptedStreamSession() {
        val session = lastInterruptedStreamSession ?: _reconnectStreamBanner.value ?: return
        bannerAutoDismissJob?.cancel()
        _reconnectStreamBanner.value = null
        lastInterruptedStreamSession = null

        val targetIndex = session.index.coerceIn(0, session.audios.lastIndex)
        val targetTrack = session.audios[targetIndex]
        val targetVideoId = session.videoIds.getOrNull(targetIndex) ?: return

        viewModelScope.launch {
            val resolvedUrl = withContext(Dispatchers.IO) {
                resolveStreamWithFallback(
                    videoId = targetVideoId,
                    title = targetTrack.title,
                    artist = targetTrack.artist
                )
            }
            if (resolvedUrl.isNullOrBlank()) return@launch
            val rebuiltAudios = session.audios.mapIndexed { idx, a ->
                if (idx == targetIndex) a.copy(path = resolvedUrl) else a.copy(path = "")
            }
            playStreamQueue(
                audios = rebuiltAudios,
                startIndex = targetIndex,
                videoIds = session.videoIds
            ) { vid ->
                val found = session.audios.getOrNull(session.videoIds.indexOf(vid))
                resolveStreamWithFallback(
                    videoId = vid,
                    title = found?.title ?: "",
                    artist = found?.artist ?: ""
                )
            }
            if (session.positionMs > 1_500L) {
                delay(400L)
                seekToMs(session.positionMs)
            }
        }
    }

    private fun isLocalPath(path: String): Boolean {
        return path.isNotBlank() &&
            !path.startsWith("http://") &&
            !path.startsWith("https://") &&
            !path.startsWith("${MusicService.LAZY_STREAM_SCHEME}://")
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun initializeController() {
        val sessionToken = SessionToken(
            getApplication(),
            ComponentName(getApplication(), MusicService::class.java)
        )
        val future = MediaController.Builder(getApplication(), sessionToken).buildAsync()
        controllerFuture = future

        future.addListener({
            val controller = runCatching { future.get() }.getOrNull() ?: return@addListener
            mediaController = controller
            MusicService.isUiControllerAttached = true

            _isPlaying.value = controller.isPlaying
            _shuffleModeEnabled.value = controller.shuffleModeEnabled

            val savedRepeat = getApplication<Application>()
                .getSharedPreferences("frito_player_prefs", Context.MODE_PRIVATE)
                .getInt("saved_repeat_mode", Player.REPEAT_MODE_OFF)
            if (savedRepeat != Player.REPEAT_MODE_OFF && controller.repeatMode == Player.REPEAT_MODE_OFF) {
                controller.repeatMode = savedRepeat
                _repeatMode.value = savedRepeat
            } else {
                _repeatMode.value = controller.repeatMode
            }

            _durationMs.value = controller.duration.coerceAtLeast(0L)
            _positionMs.value = controller.currentPosition.coerceAtLeast(0L)
            _playbackSpeed.value = controller.playbackParameters.speed
            _playbackPitch.value = controller.playbackParameters.pitch

            val initialItem = controller.currentMediaItem
            if (initialItem != null) {
                val id = initialItem.mediaId
                val meta = initialItem.mediaMetadata
                val metaExtras = meta.extras
                val videoId = metaExtras?.getString("videoId")
                    ?: initialItem.localConfiguration?.customCacheKey
                    ?: videoIdsByMediaId[id]

                val recoveredAudio = audioFilesMap[id] ?: AudioFile(
                    id = id.hashCode().toLong(),
                    title = meta.title?.toString() ?: "Desconocido",
                    artist = meta.artist?.toString() ?: "Artista Desconocido",
                    path = metaExtras?.getString("path") ?: initialItem.localConfiguration?.uri?.toString() ?: "",
                    durationMs = metaExtras?.getLong("durationMs", 0L)?.takeIf { it > 0 } ?: controller.duration.coerceAtLeast(0L),
                    sizeBytes = 0L,
                    albumUri = meta.artworkUri?.toString(),
                    album = meta.albumTitle?.toString() ?: metaExtras?.getString("album") ?: "Álbum Desconocido",
                    dateAdded = 0L
                )
                audioFilesMap[id] = recoveredAudio
                _currentAudio.value = recoveredAudio
                if (!videoId.isNullOrBlank()) {
                    videoIdsByMediaId[id] = videoId
                    _currentVideoId.value = videoId
                } else {
                    _currentVideoId.value = null
                }
                loadLyricsForCurrentAudio()
            }

            _currentQueueIndex.value = controller.currentMediaItemIndex
            updateRealAudioFormat()
            if (_currentQueue.value.isEmpty() && controller.mediaItemCount > 0) {
                val list = mutableListOf<AudioFile>()
                for (i in 0 until controller.mediaItemCount) {
                    val item = controller.getMediaItemAt(i)
                    val id = item.mediaId
                    val meta = item.mediaMetadata
                    val metaExtras = meta.extras
                    val itemVideoId = metaExtras?.getString("videoId")
                        ?: item.localConfiguration?.customCacheKey
                    if (!itemVideoId.isNullOrBlank()) {
                        videoIdsByMediaId[id] = itemVideoId
                    }
                    val recovered = audioFilesMap[id] ?: AudioFile(
                        id = id.hashCode().toLong(),
                        title = meta.title?.toString() ?: "Desconocido",
                        artist = meta.artist?.toString() ?: "Artista Desconocido",
                        path = metaExtras?.getString("path") ?: item.localConfiguration?.uri?.toString() ?: "",
                        durationMs = metaExtras?.getLong("durationMs", 0L)?.takeIf { it > 0 } ?: 0L,
                        sizeBytes = 0L,
                        albumUri = meta.artworkUri?.toString(),
                        album = meta.albumTitle?.toString() ?: metaExtras?.getString("album") ?: "Álbum Desconocido",
                        dateAdded = 0L
                    )
                    list.add(recovered)
                }
                _currentQueue.value = list
            }

            controller.addListener(object : Player.Listener {
                override fun onTracksChanged(tracks: Tracks) {
                    updateRealAudioFormat()
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _isPlaying.value = isPlaying
                    if (isPlaying) {
                        consecutiveStreamFailures = 0
                        if (controller.currentPosition >= 3_000L) {
                            controller.currentMediaItem?.mediaId?.let { mediaId ->
                                videoIdsByMediaId[mediaId]?.let { videoId ->
                                    streamRecoveryAttempts.remove(videoId)
                                }
                            }
                        }
                    }
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    if (mediaItem == null) {
                        _currentAudio.value = null
                        _currentVideoId.value = null
                        updateRealAudioFormat()
                        return
                    }
                    val id = mediaItem.mediaId
                    val meta = mediaItem.mediaMetadata
                    val metaExtras = meta.extras
                    val videoId = metaExtras?.getString("videoId")
                        ?: mediaItem.localConfiguration?.customCacheKey
                        ?: videoIdsByMediaId[id]

                    val audio = audioFilesMap[id] ?: AudioFile(
                        id = id.hashCode().toLong(),
                        title = meta.title?.toString() ?: "Desconocido",
                        artist = meta.artist?.toString() ?: "Artista Desconocido",
                        path = metaExtras?.getString("path") ?: mediaItem.localConfiguration?.uri?.toString() ?: "",
                        durationMs = metaExtras?.getLong("durationMs", 0L)?.takeIf { it > 0 } ?: controller.duration.coerceAtLeast(0L),
                        sizeBytes = 0L,
                        albumUri = meta.artworkUri?.toString(),
                        album = meta.albumTitle?.toString() ?: metaExtras?.getString("album") ?: "Álbum Desconocido",
                        dateAdded = 0L
                    )
                    audioFilesMap[id] = audio
                    _currentAudio.value = audio

                    if (!videoId.isNullOrBlank()) {
                        videoIdsByMediaId[id] = videoId
                        _currentVideoId.value = videoId
                    } else {
                        _currentVideoId.value = null
                    }

                    val isReplacedSameItem = reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED &&
                        id == lastRecordedMediaId
                    if (!isReplacedSameItem) {
                        lastRecordedMediaId = id
                        RecapManager.recordPlayback(
                            title = audio.title,
                            artist = audio.artist,
                            album = audio.album,
                            albumUri = audio.albumUri,
                            durationMs = audio.durationMs
                        )
                        if (!videoId.isNullOrBlank()) {
                            val durationSec = (audio.durationMs / 1000L).toInt().coerceAtLeast(0)
                            StreamHistoryManager.recordSong(
                                SongItem(
                                    id = videoId,
                                    title = audio.title.ifBlank { "Canción" },
                                    artists = listOf(Artist(name = audio.artist.ifBlank { "Stream" }, id = null)),
                                    album = audio.album.takeIf { it.isNotBlank() && it != "Álbum Desconocido" }
                                        ?.let { Album(name = it, id = "") },
                                    duration = durationSec,
                                    thumbnail = audio.albumUri.orEmpty(),
                                    endpoint = null
                                )
                            )
                            notifyPlaybackRegistered(videoId)
                        }
                    }

                    _currentQueueIndex.value = controller.currentMediaItemIndex
                    _durationMs.value = controller.duration.coerceAtLeast(0L)
                    resolveCurrentIfPending()
                    if (!isReplacedSameItem) {
                        loadLyricsForCurrentAudio()
                    }
                    updateRealAudioFormat()
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    _durationMs.value = controller.duration.coerceAtLeast(0L)
                    if (playbackState == Player.STATE_READY) {
                        updateRealAudioFormat()
                    }
                }

                override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                    if (controller.mediaItemCount != _currentQueue.value.size) {
                        syncQueueFromController(controller)
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    android.util.Log.e(
                        "PlayerViewModel",
                        "playerError code=${error.errorCode} name=${error.errorCodeName} http=${findHttpStatusCode(error)} msg=${error.message} causas=[${describeError(error)}]"
                    )
                    handleStreamPlaybackFailure(error)
                }

                override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                    _shuffleModeEnabled.value = shuffleModeEnabled
                }

                override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                    _playbackSpeed.value = playbackParameters.speed
                    _playbackPitch.value = playbackParameters.pitch
                }

                override fun onRepeatModeChanged(repeatMode: Int) {
                    _repeatMode.value = repeatMode
                    getApplication<Application>()
                        .getSharedPreferences("frito_player_prefs", Context.MODE_PRIVATE)
                        .edit()
                        .putInt("saved_repeat_mode", repeatMode)
                        .apply()
                }
            })
        }, ContextCompat.getMainExecutor(getApplication()))
    }

    fun setPlaybackParameters(speed: Float, pitch: Float) {
        val s = speed.coerceIn(0.25f, 2.5f)
        val p = pitch.coerceIn(0.25f, 2.0f)
        _playbackSpeed.value = s
        _playbackPitch.value = p
        mediaController?.playbackParameters = PlaybackParameters(s, p)
    }

    fun applySpeedPitchPreset(preset: String) {
        when (preset.lowercase()) {
            "slowed" -> setPlaybackParameters(0.97f, 0.85f)
            "normal" -> setPlaybackParameters(1.00f, 1.00f)
            "nightcore" -> setPlaybackParameters(1.05f, 1.30f)
        }
    }

    fun updateRealAudioFormat() {
        val controller = mediaController
        val current = _currentAudio.value
        val videoId = _currentVideoId.value

        val isLocal = videoId.isNullOrBlank() && current?.path?.let { isLocalPath(it) } == true
        val resolved = videoId?.let { YouTubeRepository.getResolvedFormatDetails(it) }

        val audioTrack = controller?.currentTracks?.groups
            ?.firstOrNull { it.isSelected && it.type == C.TRACK_TYPE_AUDIO }
            ?.let { group ->
                (0 until group.length).firstOrNull { group.isTrackSelected(it) }?.let { group.getTrackFormat(it) }
                    ?: if (group.length > 0) group.getTrackFormat(0) else null
            }

        if (resolved != null) {
            val trackBitrate = (audioTrack?.bitrate ?: 0).takeIf { it > 0 } ?: resolved.bitrate
            val trackSampleRate = (audioTrack?.sampleRate ?: 0).takeIf { it > 0 } ?: resolved.sampleRate
            val channels = (audioTrack?.channelCount ?: 2).coerceAtLeast(1)
            _realAudioFormat.value = RealAudioFormatInfo(
                codec = resolved.codec,
                container = resolved.container,
                bitrateKbps = (trackBitrate / 1000).coerceAtLeast(1),
                sampleRateHz = trackSampleRate,
                channelCount = channels,
                itag = resolved.itag,
                isLocal = false,
                sourceDescription = "Audio en Streaming (itag ${resolved.itag})"
            )
        } else if (audioTrack != null) {
            val mime = audioTrack.sampleMimeType.orEmpty().lowercase()
            val codecs = audioTrack.codecs.orEmpty().lowercase()
            val cleanCodec = when {
                mime.contains("opus") || codecs.contains("opus") -> "OPUS"
                mime.contains("mp4a") || mime.contains("aac") || codecs.contains("mp4a") || codecs.contains("aac") -> "AAC"
                mime.contains("flac") -> "FLAC"
                mime.contains("mpeg") || mime.contains("mp3") -> "MP3"
                mime.contains("vorbis") -> "VORBIS"
                else -> if (isLocal) "LOCAL" else "STREAM"
            }
            val container = when {
                mime.contains("webm") -> "WebM"
                mime.contains("mp4") -> "M4A"
                mime.contains("ogg") -> "OGG"
                isLocal -> "Local"
                else -> "Audio"
            }
            val bitrateKbps = when {
                audioTrack.bitrate > 0 -> audioTrack.bitrate / 1000
                audioTrack.averageBitrate > 0 -> audioTrack.averageBitrate / 1000
                else -> 0
            }
            _realAudioFormat.value = RealAudioFormatInfo(
                codec = cleanCodec,
                container = container,
                bitrateKbps = bitrateKbps,
                sampleRateHz = audioTrack.sampleRate.coerceAtLeast(0),
                channelCount = audioTrack.channelCount.coerceAtLeast(1),
                itag = null,
                isLocal = isLocal,
                sourceDescription = if (isLocal) "Archivo Local" else "Stream de Audio"
            )
        } else if (current != null) {
            if (isLocal) {
                val ext = current.path.substringAfterLast(".", "AUDIO").uppercase()
                _realAudioFormat.value = RealAudioFormatInfo(
                    codec = ext,
                    container = "Local",
                    bitrateKbps = 0,
                    sampleRateHz = 44100,
                    channelCount = 2,
                    itag = null,
                    isLocal = true,
                    sourceDescription = "Archivo en el dispositivo"
                )
            } else {
                val prefQuality = com.frito.music.data.preferences.StreamQualityPreferences.getQuality(getApplication())
                val prefCodec = com.frito.music.data.preferences.StreamQualityPreferences.getCodecPreference(getApplication())
                val estimatedBitrate = when (prefQuality) {
                    com.frito.music.data.preferences.StreamQuality.HIGH -> if (prefCodec == com.frito.music.data.preferences.AudioCodecPreference.AAC) 256 else 160
                    com.frito.music.data.preferences.StreamQuality.NORMAL -> 128
                    com.frito.music.data.preferences.StreamQuality.LOW -> if (prefCodec == com.frito.music.data.preferences.AudioCodecPreference.AAC) 48 else 64
                }
                val codecName = when (prefCodec) {
                    com.frito.music.data.preferences.AudioCodecPreference.AAC -> "AAC"
                    com.frito.music.data.preferences.AudioCodecPreference.OPUS -> "OPUS"
                    com.frito.music.data.preferences.AudioCodecPreference.AUTO -> "AUTO"
                }
                val container = if (prefCodec == com.frito.music.data.preferences.AudioCodecPreference.AAC) "M4A" else "WebM"
                _realAudioFormat.value = RealAudioFormatInfo(
                    codec = codecName,
                    container = container,
                    bitrateKbps = estimatedBitrate,
                    sampleRateHz = 48000,
                    channelCount = 2,
                    itag = null,
                    isLocal = false,
                    sourceDescription = "Conectando stream..."
                )
            }
        } else {
            _realAudioFormat.value = null
        }
    }

    fun reloadCurrentStreamQuality() {
        val controller = mediaController ?: return
        val current = _currentAudio.value ?: return
        val videoId = _currentVideoId.value ?: return
        val targetMediaId = controller.currentMediaItem?.mediaId ?: return
        val targetGeneration = queueGeneration

        viewModelScope.launch {
            YouTubeRepository.invalidateStreamUrl(videoId)
            YouTubeRepository.clearStreamUrlCache()
            PlayerCacheHolder.removeForVideoSync(videoId)

            val newUrl = resolveStreamWithFallback(videoId, current.title, current.artist, preferNewPipe = false)
            if (!newUrl.isNullOrBlank()) {
                val c = mediaController ?: return@launch
                if (targetGeneration != queueGeneration) return@launch
                val currentIdx = c.currentMediaItemIndex
                val currentItem = c.currentMediaItem ?: return@launch
                if (currentIdx !in 0 until c.mediaItemCount || currentItem.mediaId != targetMediaId) return@launch

                val resumePos = c.currentPosition.coerceAtLeast(0L)
                val wasPlaying = c.isPlaying || c.playWhenReady

                updateResolvedStreamItem(
                    controller = c,
                    index = currentIdx,
                    mediaId = targetMediaId,
                    videoId = videoId,
                    resolvedUrl = newUrl,
                    forceReplaceActive = true
                )
                c.seekTo(resumePos)
                c.prepare()
                if (wasPlaying) c.play()
                updateRealAudioFormat()
            }
        }
    }

    fun updateCurrentAudioMetadata(newTitle: String, newArtist: String, newAlbum: String) {
        val current = _currentAudio.value ?: return
        val finalTitle = newTitle.trim().ifEmpty { current.title }
        val finalArtist = newArtist.trim().ifEmpty { current.artist }
        val finalAlbum = newAlbum.trim().ifEmpty { current.album }

        val updated = current.copy(
            title = finalTitle,
            artist = finalArtist,
            album = finalAlbum
        )
        _currentAudio.value = updated
        val key = mediaController?.currentMediaItem?.mediaId
        if (!key.isNullOrBlank()) {
            audioFilesMap[key] = updated
        }
        val idx = _currentQueueIndex.value
        val q = _currentQueue.value
        if (idx in q.indices) {
            _currentQueue.value = q.toMutableList().apply { set(idx, updated) }
        }

        if (isLocalPath(current.path)) {
            CustomNamesManager.setCustomAudioMetadata(
                path = current.path,
                title = finalTitle,
                artist = finalArtist,
                album = finalAlbum
            )
        }
    }

    private fun startProgressUpdater() {
        viewModelScope.launch {
            _isPlaying.collectLatest { playing ->
                if (playing) {
                    while (isActive) {
                        mediaController?.let { controller ->
                            val pos = controller.currentPosition.coerceAtLeast(0L)
                            val dur = controller.duration.coerceAtLeast(1L)
                            _positionMs.value = pos
                            _progress.value = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                            if (pos >= 5_000L) {
                                controller.currentMediaItem?.mediaId?.let { mediaId ->
                                    videoIdsByMediaId[mediaId]?.let { vid ->
                                        streamRecoveryAttempts.remove(vid)
                                    }
                                }
                            }
                        }
                        delay(250L)
                    }
                } else {
                    mediaController?.let { controller ->
                        val pos = controller.currentPosition.coerceAtLeast(0L)
                        val dur = controller.duration.coerceAtLeast(1L)
                        _positionMs.value = pos
                        _progress.value = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    }
                }
            }
        }
    }

    private fun buildLazyStreamUri(videoId: String, title: String, artist: String): Uri {
        return Uri.Builder()
            .scheme(MusicService.LAZY_STREAM_SCHEME)
            .authority(videoId)
            .appendQueryParameter("t", title)
            .appendQueryParameter("a", artist)
            .build()
    }

    private fun buildAndSetQueue(
        audios: List<AudioFile>,
        startIndex: Int,
        videoIds: List<String>? = null
    ): List<String> {
        val controller = mediaController ?: return emptyList()
        if (audios.isEmpty()) return emptyList()
        val safeStart = startIndex.coerceIn(0, audios.lastIndex)

        queueGeneration++
        lastRecordedMediaId = null
        recoveryJob?.cancel()
        recoveryJob = null
        lyricsJob?.cancel()
        lyricsJob = null
        bestPartJob?.cancel()
        bestPartJob = null

        audioFilesMap.clear()
        pendingStreamVideoIds.clear()
        videoIdsByMediaId.clear()
        streamRecoveryAttempts.clear()
        alternativeOnlyVideoIds.clear()
        consecutiveStreamFailures = 0
        _currentVideoId.value = null
        _currentQueue.value = audios
        _currentQueueIndex.value = safeStart

        val keys = mutableListOf<String>()
        val mediaItems = audios.mapIndexed { index, audio ->
            val key = "q${queueGeneration}-i$index"
            keys.add(key)
            audioFilesMap[key] = audio

            val vid = videoIds?.getOrNull(index)
            val extras = android.os.Bundle().apply {
                putString("path", audio.path)
                putString("album", audio.album)
                if (!vid.isNullOrEmpty()) {
                    putString("videoId", vid)
                }
                putLong("durationMs", audio.durationMs)
            }

            val metadataBuilder = MediaMetadata.Builder()
                .setTitle(audio.title)
                .setArtist(audio.artist)
                .setAlbumTitle(audio.album)
                .setExtras(extras)

            if (!audio.albumUri.isNullOrEmpty()) {
                metadataBuilder.setArtworkUri(Uri.parse(audio.albumUri))
            }

            val uri = when {
                audio.path.startsWith("http://") || audio.path.startsWith("https://") ->
                    Uri.parse(audio.path)
                audio.path.isEmpty() && !vid.isNullOrBlank() ->
                    buildLazyStreamUri(vid, audio.title, audio.artist)
                audio.path.isEmpty() -> Uri.EMPTY
                else -> Uri.fromFile(File(audio.path))
            }

            val builder = MediaItem.Builder()
                .setMediaId(key)
                .setUri(uri)
                .setMediaMetadata(metadataBuilder.build())

            if (!vid.isNullOrEmpty()) {
                builder.setCustomCacheKey(vid)
            }

            builder.build()
        }

        controller.setMediaItems(mediaItems, safeStart, C.TIME_UNSET)
        controller.prepare()
        controller.play()
        return keys
    }

    fun playAudios(audios: List<AudioFile>, startIndex: Int) {
        streamResolver = null
        buildAndSetQueue(audios, startIndex)
    }

    /**
     * Cola de streaming: el ítem [startIndex] ya trae URL resuelta (arranque rápido);
     * el resto usa URI perezosa `fritostream://` y también se pre-resuelve en background.
     */
    fun playStreamQueue(
        audios: List<AudioFile>,
        startIndex: Int,
        videoIds: List<String>,
        resolver: suspend (videoId: String) -> String?
    ) {
        val keys = buildAndSetQueue(audios, startIndex, videoIds)
        if (keys.size != videoIds.size || keys.isEmpty()) return
        val safeStart = startIndex.coerceIn(0, keys.lastIndex)
        streamResolver = resolver
        keys.forEachIndexed { index, key ->
            videoIdsByMediaId[key] = videoIds[index]
            if (index != safeStart) {
                pendingStreamVideoIds[key] = videoIds[index]
            }
        }
        _currentVideoId.value = videoIds[safeStart]

        viewModelScope.launch(Dispatchers.IO) {
            val generation = queueGeneration
            val endPreResolve = (safeStart + 2).coerceAtMost(keys.size - 1)
            for (idx in (safeStart + 1)..endPreResolve) {
                if (generation != queueGeneration) return@launch
                val key = keys.getOrNull(idx) ?: continue
                if (!pendingStreamVideoIds.containsKey(key)) continue
                val url = runCatching { resolver(videoIds[idx]) }.getOrNull()
                if (url.isNullOrEmpty()) continue
                withContext(Dispatchers.Main) {
                    if (generation != queueGeneration) return@withContext
                    if (pendingStreamVideoIds.remove(key) != null) {
                        val c = mediaController ?: return@withContext
                        updateResolvedStreamItem(c, idx, key, videoIds[idx], url)
                    }
                }
            }
        }
    }

    private fun updateResolvedStreamItem(
        controller: MediaController,
        index: Int,
        mediaId: String,
        videoId: String,
        resolvedUrl: String,
        forceReplaceActive: Boolean = false
    ) {
        if (index !in 0 until controller.mediaItemCount) return
        val existingItem = controller.getMediaItemAt(index)
        if (existingItem.mediaId != mediaId) return

        val currentAudioObj = audioFilesMap[mediaId]
        val updatedAudio = currentAudioObj?.copy(path = resolvedUrl)
        if (updatedAudio != null) {
            audioFilesMap[mediaId] = updatedAudio
            val q = _currentQueue.value
            if (index in q.indices) {
                _currentQueue.value = q.toMutableList().apply { set(index, updatedAudio) }
            }
            if (controller.currentMediaItemIndex == index) {
                _currentAudio.value = updatedAudio
            }
        }

        // Si esta pista ya está activa y sonando/lista desde fritostream://, no reemplazarla
        // salvo en recuperación explícita o cambio manual de calidad: reemplazarla a mitad
        // de canción cortaría la reproducción activa y perdería la posición.
        val isTargetCurrentlyActive = controller.currentMediaItemIndex == index
        if (isTargetCurrentlyActive && !forceReplaceActive) {
            val alreadyPlayingOrReady = controller.isPlaying ||
                controller.playbackState == Player.STATE_READY ||
                controller.currentPosition > 0L
            if (alreadyPlayingOrReady) {
                return
            }
        }

        val updatedExtras = android.os.Bundle(existingItem.mediaMetadata.extras ?: android.os.Bundle()).apply {
            putString("path", resolvedUrl)
            putString("videoId", videoId)
        }
        val updatedMeta = existingItem.mediaMetadata.buildUpon()
            .setExtras(updatedExtras)
            .build()

        controller.replaceMediaItem(
            index,
            existingItem.buildUpon()
                .setUri(Uri.parse(resolvedUrl))
                .setMediaMetadata(updatedMeta)
                .setCustomCacheKey(videoId)
                .build()
        )
    }

    /** Resuelve la URL del ítem actual si aún está pendiente y pre-resuelve el siguiente real (soporta Shuffle). */
    private fun resolveCurrentIfPending() {
        val controller = mediaController ?: return
        val resolver = streamResolver ?: return
        val index = controller.currentMediaItemIndex
        val currentItem = controller.currentMediaItem ?: return
        val currentMediaId = currentItem.mediaId
        val nextIdx = controller.nextMediaItemIndex
        val videoId = pendingStreamVideoIds[currentMediaId]
        val generationAtStart = queueGeneration

        if (videoId == null) {
            preResolveIndexIfPending(controller, resolver, nextIdx, generationAtStart)
            return
        }

        if (resolvingIndex == index) return
        resolvingIndex = index

        viewModelScope.launch(Dispatchers.IO) {
            val url = runCatching { resolver(videoId) }.getOrNull()
            withContext(Dispatchers.Main) {
                resolvingIndex = -1
                val c = mediaController ?: return@withContext
                if (generationAtStart != queueGeneration) return@withContext
                val currentIdx = c.currentMediaItemIndex
                if (currentIdx != index) return@withContext
                val current = c.currentMediaItem ?: return@withContext
                if (current.mediaId != currentMediaId) return@withContext
                if (!url.isNullOrEmpty()) {
                    pendingStreamVideoIds.remove(currentMediaId)
                    val curUri = current.localConfiguration?.uri?.toString().orEmpty()
                    if (curUri.startsWith("${MusicService.LAZY_STREAM_SCHEME}://") || curUri.isEmpty()) {
                        updateResolvedStreamItem(c, index, currentMediaId, videoId, url)
                        if (c.playbackState == Player.STATE_IDLE || c.playbackState == Player.STATE_ENDED) {
                            c.prepare()
                            c.play()
                        }
                    }
                }
                preResolveIndexIfPending(c, resolver, c.nextMediaItemIndex, generationAtStart)
            }
        }
    }

    private fun preResolveIndexIfPending(
        controller: MediaController,
        resolver: suspend (String) -> String?,
        targetIdx: Int,
        generationAtStart: Long
    ) {
        if (targetIdx !in 0 until controller.mediaItemCount) return
        val targetItem = controller.getMediaItemAt(targetIdx)
        val targetMediaId = targetItem.mediaId
        val targetVideoId = pendingStreamVideoIds[targetMediaId] ?: return

        viewModelScope.launch(Dispatchers.IO) {
            val nextUrl = runCatching { resolver(targetVideoId) }.getOrNull()
            if (!nextUrl.isNullOrEmpty()) {
                withContext(Dispatchers.Main) {
                    val c = mediaController ?: return@withContext
                    if (generationAtStart == queueGeneration &&
                        pendingStreamVideoIds.remove(targetMediaId) != null
                    ) {
                        updateResolvedStreamItem(c, targetIdx, targetMediaId, targetVideoId, nextUrl)
                    }
                }
            }
        }
    }

    private fun notifyPlaybackRegistered(videoId: String) {
        if (!YouTubeLoginManager.isLoggedIn.value || videoId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                YouTubeRepository.registerPlayback(videoId)
                android.util.Log.d("PlayerViewModel", "Playback registrado en YouTube: $videoId")
            } catch (e: Exception) {
                android.util.Log.w("PlayerViewModel", "Aviso registrando playback en YouTube: ${e.message}")
            }
        }
    }

    suspend fun resolveStreamWithFallback(
        videoId: String,
        title: String,
        artist: String,
        preferNewPipe: Boolean = false,
        skipYouTube: Boolean = false,
        expectedDurationMs: Long = 0L
    ): String? {
        val youtubeBlocked = skipYouTube || videoId in alternativeOnlyVideoIds
        android.util.Log.i(
            "FritoFallback",
            "resolve videoId=$videoId preferNewPipe=$preferNewPipe skipYouTube=$youtubeBlocked titulo='$title' artista='$artist'"
        )

        suspend fun tryYouTube(viaNewPipe: Boolean): String? {
            val url = runCatching {
                if (viaNewPipe) YouTubeRepository.getStreamUrlNewPipeFirst(videoId).getOrNull()
                else YouTubeRepository.getStreamUrl(videoId).getOrNull()
            }.getOrNull()
            if (url == null) {
                android.util.Log.d("FritoFallback", "  YouTube(${if (viaNewPipe) "NewPipe" else "clientes"}) -> sin URL")
                return null
            }
            android.util.Log.i("FritoFallback", "  YouTube(${if (viaNewPipe) "NewPipe" else "clientes"}) -> OK (validada)")
            return url
        }

        suspend fun tryAlternatives(): String? {
            android.util.Log.i("FritoFallback", "  probando fuentes alternativas (Qobuz/JioSaavn)")
            val altUrl = runCatching {
                OnlineQualityResolver.resolveAlternativesOnly(
                    getApplication(),
                    title,
                    artist
                )?.streamUrl
            }.getOrNull()
            if (!altUrl.isNullOrEmpty()) {
                val playable = YouTubeRepository.isStreamUrlPlayable(altUrl)
                android.util.Log.i("FritoFallback", "  Alternativa -> playable=$playable")
                if (playable) {
                    alternativeOnlyVideoIds.add(videoId)
                    return altUrl
                }
                return null
            }
            android.util.Log.w("FritoFallback", "  Alternativa -> ninguna fuente encontró la canción")
            return null
        }

        suspend fun tryYouTubeMirror(): String? {
            if (title.isBlank()) return null
            android.util.Log.i("FritoFallback", "  buscando espejo YouTube para $videoId ('$title' - '$artist')")
            return runCatching {
                YouTubeRepository.resolveAlternateYouTubeStream(
                    originalVideoId = videoId,
                    title = title,
                    artist = artist,
                    expectedDurationMs = expectedDurationMs
                ).getOrNull()
            }.getOrNull()
        }

        if (!youtubeBlocked) {
            tryYouTube(preferNewPipe)?.let { return it }
            tryYouTube(!preferNewPipe)?.let { return it }
            tryAlternatives()?.let { return it }
            tryYouTubeMirror()?.let { return it }
            return null
        }

        tryAlternatives()?.let { return it }
        tryYouTubeMirror()?.let { return it }
        tryYouTube(true)?.let { return it }
        tryYouTube(false)?.let { return it }
        return null
    }

    private suspend fun resolveStreamInParallel(
        videoId: String,
        title: String,
        artist: String,
        preferAlternatives: Boolean,
    ): String? = coroutineScope {
        val ytJob = async(Dispatchers.IO) {
            withTimeoutOrNull(12_000) {
                runCatching {
                    YouTubeRepository.getStreamUrlNewPipeFirst(videoId).getOrNull()
                        ?: YouTubeRepository.getStreamUrl(videoId).getOrNull()
                }.getOrNull()
            }
        }
        val altJob = async(Dispatchers.IO) {
            withTimeoutOrNull(4_000) {
                runCatching {
                    OnlineQualityResolver.resolveAlternativesOnly(
                        getApplication(),
                        title,
                        artist
                    )?.streamUrl
                }.getOrNull()
                    ?.takeIf { YouTubeRepository.isStreamUrlPlayable(it) }
            }
        }

        if (preferAlternatives) {
            val altUrl = altJob.await()
            if (!altUrl.isNullOrEmpty()) {
                ytJob.cancel()
                alternativeOnlyVideoIds.add(videoId)
                android.util.Log.i("FritoFallback", "  Paralelo -> ganó alternativa (Saavn/Qobuz) para $videoId")
                return@coroutineScope altUrl
            }
            val ytUrl = ytJob.await()
            if (!ytUrl.isNullOrEmpty()) {
                android.util.Log.i("FritoFallback", "  Paralelo -> ganó YouTube (respaldo) para $videoId")
                return@coroutineScope ytUrl
            }
            android.util.Log.w("FritoFallback", "  Paralelo -> sin URL para $videoId")
            return@coroutineScope null
        }

        val ytUrl = ytJob.await()
        if (!ytUrl.isNullOrEmpty()) {
            altJob.cancel()
            return@coroutineScope ytUrl
        }
        val altUrl = altJob.await()
        if (!altUrl.isNullOrEmpty()) {
            alternativeOnlyVideoIds.add(videoId)
            android.util.Log.i("FritoFallback", "  Paralelo -> ganó alternativa para $videoId")
            return@coroutineScope altUrl
        }
        android.util.Log.w("FritoFallback", "  Paralelo -> sin URL para $videoId")
        null
    }

    private fun handleStreamPlaybackFailure(error: PlaybackException) {
        val controller = mediaController ?: return
        val index = controller.currentMediaItemIndex
        val currentItem = controller.currentMediaItem ?: return
        val videoId = videoIdsByMediaId[currentItem.mediaId]
            ?: currentItem.mediaMetadata.extras?.getString("videoId")
            ?: currentItem.localConfiguration?.customCacheKey
            ?: return
        if (videoId.isBlank()) return

        val resumePosMs = controller.currentPosition.coerceAtLeast(0L)
        val shouldResumePlaying = controller.playWhenReady || controller.isPlaying

        // Si el error ocurrió por pérdida real de internet, guardar sesión de Stream para ofrecer "Retomar" al volver la red
        if (!AppBehaviorPreferences.hasInternetConnection(getApplication())) {
            val queueSnapshot = _currentQueue.value
            val idsSnapshot = (0 until controller.mediaItemCount).map { i ->
                val item = controller.getMediaItemAt(i)
                videoIdsByMediaId[item.mediaId]
                    ?: item.mediaMetadata.extras?.getString("videoId")
                    ?: item.localConfiguration?.customCacheKey
                    ?: ""
            }
            if (queueSnapshot.isNotEmpty() && idsSnapshot.size == queueSnapshot.size && idsSnapshot.all { it.isNotBlank() }) {
                val track = queueSnapshot.getOrNull(index) ?: _currentAudio.value
                lastInterruptedStreamSession = InterruptedStreamSession(
                    audios = queueSnapshot.toList(),
                    videoIds = idsSnapshot,
                    index = index.coerceIn(0, queueSnapshot.lastIndex),
                    positionMs = resumePosMs,
                    title = track?.title ?: currentItem.mediaMetadata.title?.toString() ?: "Stream",
                    artist = track?.artist ?: currentItem.mediaMetadata.artist?.toString() ?: ""
                )
            }
            runCatching { controller.pause() }
            android.widget.Toast.makeText(
                getApplication(),
                "Sin conexión a internet. Puedes reproducir tu música offline.",
                android.widget.Toast.LENGTH_SHORT
            ).show()
            return
        }

        // Si la app está en segundo plano / pantalla bloqueada, dejar que MusicService recupere autónomamente
        if (!MusicService.isAppInForeground) {
            return
        }

        val httpCode = findHttpStatusCode(error)
        val itemUri = currentItem.localConfiguration?.uri?.toString()
        val effectiveUrl = itemUri?.takeIf { it.startsWith("http") }
            ?: YouTubeRepository.getLastResolvedUrl(videoId)
        val failingClientKey = effectiveUrl
            ?.let { StreamClientUtils.resolveRequestProfile(it).clientKey }
        if (httpCode == 403) {
            android.util.Log.w(
                "PlayerViewModel",
                "403 del cliente=$failingClientKey para $videoId; backoff + re-resolución"
            )
        }
        YouTubeRepository.markStreamClientFailed(videoId, failingClientKey, httpCode)
        YouTubeRepository.invalidateStreamUrl(videoId)

        if (consecutiveStreamFailures >= maxConsecutiveStreamFailures) {
            runCatching { controller.stop() }
            android.widget.Toast.makeText(
                getApplication(),
                "Varias canciones no se pudieron reproducir. Prueba de nuevo o inicia sesión.",
                android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }

        val attempt = (streamRecoveryAttempts[videoId] ?: 0) + 1
        streamRecoveryAttempts[videoId] = attempt
        if (attempt > 2) {
            consecutiveStreamFailures++
            if (consecutiveStreamFailures >= maxConsecutiveStreamFailures) {
                runCatching { controller.stop() }
                android.widget.Toast.makeText(
                    getApplication(),
                    "Varias canciones no se pudieron reproducir. Prueba de nuevo o inicia sesión.",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            } else {
                skipPending(controller, index)
            }
            return
        }
        val useAlternatives = attempt >= 2

        val generation = queueGeneration
        val audio = audioFilesMap[currentItem.mediaId]
        val expectedDurationMs = audio?.durationMs
            ?: currentItem.mediaMetadata.extras?.getLong("durationMs")
            ?: 0L
        recoveryJob?.cancel()
        recoveryJob = viewModelScope.launch(Dispatchers.IO) {
            PlayerCacheHolder.removeForVideoSync(videoId)
            val url = if (useAlternatives) {
                resolveStreamWithFallback(
                    videoId = videoId,
                    title = audio?.title ?: currentItem.mediaMetadata.title?.toString() ?: "",
                    artist = audio?.artist ?: currentItem.mediaMetadata.artist?.toString() ?: "",
                    preferNewPipe = false,
                    skipYouTube = true,
                    expectedDurationMs = expectedDurationMs
                )
            } else {
                resolveStreamInParallel(
                    videoId = videoId,
                    title = audio?.title ?: "",
                    artist = audio?.artist ?: "",
                    preferAlternatives = httpCode == 403 || httpCode == 416
                ) ?: resolveStreamWithFallback(
                    videoId = videoId,
                    title = audio?.title ?: currentItem.mediaMetadata.title?.toString() ?: "",
                    artist = audio?.artist ?: currentItem.mediaMetadata.artist?.toString() ?: "",
                    preferNewPipe = false,
                    skipYouTube = false,
                    expectedDurationMs = expectedDurationMs
                )
            }
            withContext(Dispatchers.Main) {
                val c = mediaController ?: return@withContext
                if (generation != queueGeneration) return@withContext
                val idx = c.currentMediaItemIndex
                val stillCurrent = idx == index && c.currentMediaItem?.mediaId == currentItem.mediaId
                if (!stillCurrent) return@withContext
                if (!url.isNullOrEmpty()) {
                    pendingStreamVideoIds.remove(currentItem.mediaId)
                    updateResolvedStreamItem(
                        controller = c,
                        index = index,
                        mediaId = currentItem.mediaId,
                        videoId = videoId,
                        resolvedUrl = url,
                        forceReplaceActive = true
                    )
                    if (resumePosMs > 1_000L) {
                        c.seekTo(index, resumePosMs)
                    }
                    c.prepare()
                    if (shouldResumePlaying) c.play()
                } else {
                    consecutiveStreamFailures++
                    if (consecutiveStreamFailures >= maxConsecutiveStreamFailures) {
                        runCatching { c.stop() }
                        android.widget.Toast.makeText(
                            getApplication(),
                            "Varias canciones no se pudieron reproducir. Prueba de nuevo o inicia sesión.",
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    } else {
                        skipPending(c, index)
                    }
                }
            }
        }
    }

    private fun findHttpStatusCode(error: PlaybackException): Int? {
        var cause: Throwable? = error
        var depth = 0
        while (cause != null && depth < 6) {
            if (cause is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                return cause.responseCode
            }
            cause = cause.cause
            depth++
        }
        return null
    }

    private fun describeError(error: Throwable): String {
        val sb = StringBuilder()
        var cause: Throwable? = error
        var depth = 0
        while (cause != null && depth < 8) {
            if (depth > 0) sb.append(" <- ")
            sb.append("${cause.javaClass.simpleName}: ${cause.message}")
            cause = cause.cause
            depth++
        }
        return sb.toString()
    }

    private fun skipPending(controller: Player, index: Int) {
        if (index < controller.mediaItemCount - 1) {
            controller.seekToDefaultPosition(index + 1)
            controller.prepare()
            controller.play()
        } else {
            runCatching { controller.stop() }
        }
    }

    fun playPause() {
        mediaController?.let {
            if (it.mediaItemCount == 0) return
            if (it.isPlaying) it.pause() else it.play()
        }
    }

    fun stopAndClear() {
        queueGeneration++
        lastRecordedMediaId = null
        recoveryJob?.cancel()
        recoveryJob = null
        lyricsJob?.cancel()
        lyricsJob = null
        bestPartJob?.cancel()
        bestPartJob = null
        mediaController?.let {
            runCatching { it.pause() }
            runCatching { it.stop() }
            runCatching { it.clearMediaItems() }
        }
        streamResolver = null
        pendingStreamVideoIds.clear()
        videoIdsByMediaId.clear()
        streamRecoveryAttempts.clear()
        alternativeOnlyVideoIds.clear()
        consecutiveStreamFailures = 0
        resolvingIndex = -1
        audioFilesMap.clear()
        _currentAudio.value = null
        _currentVideoId.value = null
        _realAudioFormat.value = null
        _currentQueue.value = emptyList()
        _currentQueueIndex.value = 0
        _isPlaying.value = false
        _progress.value = 0f
        _positionMs.value = 0L
        _durationMs.value = 0L
        lyricsJob?.cancel()
        _lyricsState.value = LyricsUiState.Idle
        bestPartJob?.cancel()
        _bestPartResult.value = null
    }

    private fun bestPartCacheKey(audio: AudioFile, videoId: String?): String {
        return videoId?.takeIf { it.isNotBlank() }
            ?: audio.path.takeIf { it.isNotBlank() }
            ?: "${audio.artist}|${audio.title}"
    }

    fun loadLyricsForCurrentAudio(forceRefresh: Boolean = false) {
        val audio = _currentAudio.value
        if (audio == null) {
            _lyricsState.value = LyricsUiState.Idle
            bestPartJob?.cancel()
            _bestPartResult.value = null
            return
        }
        val videoId = _currentVideoId.value
        val localPath = if (isLocalPath(audio.path)) audio.path else null
        val cacheKey = bestPartCacheKey(audio, videoId)
        val initialDurationMs = mediaController?.duration?.takeIf { it > 0L }
            ?: audio.durationMs.takeIf { it > 0L }
            ?: _durationMs.value

        // Pre-cargar resultado en caché o heurística inmediata para "Mejor Parte"
        _bestPartResult.value = com.frito.music.utils.BestPartDetector.getCached(cacheKey)
            ?: if (initialDurationMs > 0L) com.frito.music.utils.BestPartDetector.musicalHeuristic(initialDurationMs) else null

        bestPartJob?.cancel()
        if (localPath != null && _bestPartResult.value?.source != com.frito.music.utils.BestPartSource.LYRICS_CHORUS) {
            val safeDurationMs = initialDurationMs
            // Analizar energía acústica local en segundo plano (sin tocar MediaController fuera del Main thread)
            bestPartJob = viewModelScope.launch(Dispatchers.IO) {
                try {
                    delay(400L)
                    val dur = safeDurationMs.takeIf { it > 0L }
                        ?: audio.durationMs.takeIf { it > 0L }
                        ?: _durationMs.value
                    val detected = com.frito.music.utils.BestPartDetector.detect(
                        cacheKey = cacheKey,
                        songTitle = audio.title,
                        durationMs = dur,
                        syncedLines = emptyList(),
                        localFilePath = localPath
                    )
                    if (_currentAudio.value?.path == audio.path) {
                        val current = _bestPartResult.value
                        if (current == null || current.source == com.frito.music.utils.BestPartSource.MUSICAL_HEURISTIC) {
                            _bestPartResult.value = detected
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Nunca interrumpir la reproducción offline por un archivo con metadatos dañados
                }
            }
        }

        lyricsJob?.cancel()
        lyricsJob = viewModelScope.launch {
            try {
                _lyricsState.value = LyricsUiState.Loading
                val durationSec = (mediaController?.duration?.takeIf { it > 0 } ?: audio.durationMs.takeIf { it > 0 })?.let { it / 1000 }
                val lyrics = lyricsRepository.getLyrics(
                    title = audio.title,
                    artist = audio.artist,
                    durationSeconds = durationSec,
                    localFilePath = localPath,
                    videoId = videoId,
                    forceRefresh = forceRefresh
                )
                if (lyrics != null && (lyrics.lines.isNotEmpty() || !lyrics.plainLyrics.isNullOrBlank())) {
                    _lyricsState.value = LyricsUiState.Success(lyrics)
                    if (lyrics.isSynced && lyrics.lines.size >= 6) {
                        val durMs = mediaController?.duration?.takeIf { it > 0L }
                            ?: audio.durationMs.takeIf { it > 0L }
                            ?: _durationMs.value
                        val refined = withContext(Dispatchers.Default) {
                            com.frito.music.utils.BestPartDetector.detect(
                                cacheKey = cacheKey,
                                songTitle = audio.title,
                                durationMs = durMs,
                                syncedLines = lyrics.lines,
                                localFilePath = localPath
                            )
                        }
                        if (_currentAudio.value?.path == audio.path) {
                            _bestPartResult.value = refined
                        }
                    }
                } else {
                    _lyricsState.value = LyricsUiState.Empty
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _lyricsState.value = LyricsUiState.Empty
            }
        }
    }

    /**
     * Adelanta la canción actual (offline u online) directamente a su "Mejor Parte"
     * (estribillo detectado, pico acústico real o punto musical óptimo) y reanuda reproducción.
     */
    fun jumpToBestPart(): Long? {
        val controller = mediaController ?: return null
        val audio = _currentAudio.value ?: return null
        val dur = controller.duration.takeIf { it > 0L }
            ?: _durationMs.value.takeIf { it > 0L }
            ?: audio.durationMs.takeIf { it > 0L }
            ?: return null

        val cachedOrDetected = _bestPartResult.value
            ?: com.frito.music.utils.BestPartDetector.getCached(bestPartCacheKey(audio, _currentVideoId.value))
            ?: com.frito.music.utils.BestPartDetector.musicalHeuristic(dur)

        val maxSafe = (dur - 2_000L).coerceAtLeast(0L)
        val targetMs = cachedOrDetected.timestampMs.coerceIn(0L, maxSafe)
        seekToMs(targetMs)
        if (!controller.isPlaying) {
            controller.play()
        }
        return targetMs
    }

    fun skipNext() {
        mediaController?.seekToNextMediaItem()
    }

    fun skipPrevious() {
        mediaController?.seekToPreviousMediaItem()
    }

    fun playQueueIndex(index: Int) {
        val controller = mediaController ?: return
        if (index in 0 until controller.mediaItemCount) {
            controller.seekToDefaultPosition(index)
            controller.prepare()
            controller.play()
        }
    }

    fun seekTo(progress: Float) {
        mediaController?.let {
            val dur = it.duration.coerceAtLeast(1L)
            val pos = (dur * progress).toLong()
            it.seekTo(pos)
            _positionMs.value = pos
            _progress.value = progress
        }
    }

    fun seekToMs(positionMs: Long) {
        mediaController?.let {
            val dur = it.duration.coerceAtLeast(1L)
            val clampedPos = positionMs.coerceIn(0L, dur)
            it.seekTo(clampedPos)
            _positionMs.value = clampedPos
            _progress.value = (clampedPos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
        }
    }

    fun seekTo(positionMs: Long) = seekToMs(positionMs)

    fun refreshLyrics() = loadLyricsForCurrentAudio(forceRefresh = true)

    fun toggleShuffle() {
        mediaController?.let {
            it.shuffleModeEnabled = !it.shuffleModeEnabled
        }
    }

    fun toggleRepeat() {
        mediaController?.let {
            val nextMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            it.repeatMode = nextMode
            _repeatMode.value = nextMode
        }
    }

    fun toggleFavorite() {
        val path = _currentAudio.value?.path ?: return
        toggleFavorite(path)
    }

    fun toggleFavorite(songPath: String) {
        if (songPath.isNotBlank() && isLocalPath(songPath)) {
            favoritesRepository.toggleFavorite(songPath)
        }
    }

    fun createPlaylist(name: String): com.frito.music.data.models.Playlist {
        return playlistRepository.createPlaylist(name)
    }

    fun deletePlaylist(playlistId: String) {
        playlistRepository.deletePlaylist(playlistId)
    }

    private fun syncQueueFromController(controller: MediaController) {
        val list = mutableListOf<AudioFile>()
        for (i in 0 until controller.mediaItemCount) {
            val item = controller.getMediaItemAt(i)
            val id = item.mediaId
            val meta = item.mediaMetadata
            val metaExtras = meta.extras
            val itemVideoId = metaExtras?.getString("videoId")
                ?: item.localConfiguration?.customCacheKey
            if (!itemVideoId.isNullOrBlank()) {
                videoIdsByMediaId[id] = itemVideoId
            }
            val audio = audioFilesMap[id] ?: AudioFile(
                id = id.hashCode().toLong(),
                title = meta.title?.toString() ?: "Desconocido",
                artist = meta.artist?.toString() ?: "Artista Desconocido",
                path = metaExtras?.getString("path") ?: item.localConfiguration?.uri?.toString() ?: "",
                durationMs = metaExtras?.getLong("durationMs", 0L)?.takeIf { it > 0 } ?: 0L,
                sizeBytes = 0L,
                albumUri = meta.artworkUri?.toString(),
                album = meta.albumTitle?.toString() ?: metaExtras?.getString("album") ?: "Álbum Desconocido",
                dateAdded = 0L
            ).also { audioFilesMap[id] = it }
            list.add(audio)
        }
        _currentQueue.value = list
        _currentQueueIndex.value = controller.currentMediaItemIndex.coerceAtLeast(0)
    }

    private fun buildSingleMediaItem(audio: AudioFile, videoId: String?): MediaItem {
        val key = "q${queueGeneration}-add-${System.nanoTime()}"
        audioFilesMap[key] = audio
        if (!videoId.isNullOrBlank()) {
            videoIdsByMediaId[key] = videoId
            pendingStreamVideoIds[key] = videoId
        }
        val uri = when {
            audio.path.startsWith("http://") || audio.path.startsWith("https://") -> Uri.parse(audio.path)
            !videoId.isNullOrBlank() -> buildLazyStreamUri(videoId, audio.title, audio.artist)
            audio.path.isNotBlank() -> Uri.fromFile(File(audio.path))
            else -> Uri.EMPTY
        }
        val extras = android.os.Bundle().apply {
            putString("path", if (!videoId.isNullOrBlank() && audio.path.isBlank()) uri.toString() else audio.path)
            putString("album", audio.album)
            if (!videoId.isNullOrBlank()) putString("videoId", videoId)
            putLong("durationMs", audio.durationMs)
        }
        val meta = MediaMetadata.Builder()
            .setTitle(audio.title)
            .setArtist(audio.artist)
            .setAlbumTitle(audio.album)
            .setExtras(extras)
            .apply { if (!audio.albumUri.isNullOrBlank()) setArtworkUri(Uri.parse(audio.albumUri)) }
            .build()
        return MediaItem.Builder()
            .setMediaId(key)
            .setUri(uri)
            .setMediaMetadata(meta)
            .apply { if (!videoId.isNullOrBlank()) setCustomCacheKey(videoId) }
            .build()
    }

    fun playNext(audio: AudioFile, videoId: String? = null) {
        val controller = mediaController ?: return
        if (controller.mediaItemCount == 0) {
            if (!videoId.isNullOrBlank()) {
                viewModelScope.launch {
                    val url = withContext(Dispatchers.IO) {
                        resolveStreamWithFallback(videoId, audio.title, audio.artist)
                    } ?: return@launch
                    playStreamQueue(listOf(audio.copy(path = url)), 0, listOf(videoId)) { vid ->
                        resolveStreamWithFallback(vid, audio.title, audio.artist)
                    }
                }
            } else {
                playAudios(listOf(audio), 0)
            }
            return
        }
        val insertIdx = (controller.currentMediaItemIndex + 1).coerceIn(0, controller.mediaItemCount)
        controller.addMediaItem(insertIdx, buildSingleMediaItem(audio, videoId))
        syncQueueFromController(controller)
    }

    fun addToQueue(audio: AudioFile, videoId: String? = null) {
        val controller = mediaController ?: return
        if (controller.mediaItemCount == 0) {
            playNext(audio, videoId)
            return
        }
        controller.addMediaItem(buildSingleMediaItem(audio, videoId))
        syncQueueFromController(controller)
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val controller = mediaController ?: return
        if (fromIndex !in 0 until controller.mediaItemCount || toIndex !in 0 until controller.mediaItemCount) return
        if (fromIndex == toIndex) return
        controller.moveMediaItem(fromIndex, toIndex)
        syncQueueFromController(controller)
    }

    fun removeQueueItem(index: Int) {
        val controller = mediaController ?: return
        if (index !in 0 until controller.mediaItemCount) return
        if (controller.mediaItemCount == 1) {
            stopAndClear()
            return
        }
        controller.removeMediaItem(index)
        syncQueueFromController(controller)
    }

    fun toggleAutoplay() {
        val next = !_autoplayEnabled.value
        _autoplayEnabled.value = next
        AppBehaviorPreferences.setAutoplayEnabled(getApplication(), next)
    }

    fun startSleepTimer(minutes: Int) = MusicService.startSleepTimer(minutes)
    fun setSleepStopAfterCurrent() = MusicService.setSleepStopAfterCurrent()
    fun cancelSleepTimer() = MusicService.cancelSleepTimer()

    fun addAudioToPlaylist(playlistId: String, audioPath: String) {
        if (isLocalPath(audioPath)) {
            playlistRepository.addToPlaylist(playlistId, audioPath)
        }
    }

    fun addCurrentAudioToPlaylist(playlistId: String) {
        val path = _currentAudio.value?.path ?: return
        if (isLocalPath(path)) {
            playlistRepository.addToPlaylist(playlistId, path)
        }
    }

    override fun onCleared() {
        MusicService.isUiControllerAttached = false
        bannerAutoDismissJob?.cancel()
        networkCallback?.let { cb ->
            runCatching {
                val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(cb)
            }
        }
        networkCallback = null
        recoveryJob?.cancel()
        recoveryJob = null
        lyricsJob?.cancel()
        lyricsJob = null
        bestPartJob?.cancel()
        bestPartJob = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController?.release()
        mediaController = null
        super.onCleared()
    }
}

data class InterruptedStreamSession(
    val audios: List<AudioFile>,
    val videoIds: List<String>,
    val index: Int,
    val positionMs: Long,
    val title: String,
    val artist: String
)

data class RealAudioFormatInfo(
    val codec: String,
    val container: String,
    val bitrateKbps: Int,
    val sampleRateHz: Int,
    val channelCount: Int = 2,
    val itag: Int? = null,
    val isLocal: Boolean = false,
    val sourceDescription: String = "Audio en Streaming"
)
