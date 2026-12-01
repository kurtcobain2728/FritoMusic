package com.frito.music.ui.screens.player

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.frito.music.R
import com.frito.music.data.network.yt.PlaybackHttpClient
import com.frito.music.data.network.yt.StreamClientUtils
import com.frito.music.data.network.yt.YouTubeRepository
import com.frito.music.ui.theme.Glassmorphism
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

/**
 * Reproductor de video nativo Canvas con aceleración por hardware (ExoPlayer).
 * Reproduce streams directos .mp4 silenciados y sincronizados con el audio de MusicService.
 * Observa el ciclo de vida (ON_STOP/ON_START) y sincroniza posición sin recomponer el árbol UI.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun NativeVideoCanvasPlayer(
    videoId: String,
    isPlaying: Boolean,
    positionMsFlow: StateFlow<Long>,
    playbackSpeed: Float,
    playbackPitch: Float,
    albumArtUri: String?,
    maxHeightOverride: Int? = null,
    onFallbackToCover: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentIsPlaying by rememberUpdatedState(isPlaying)
    var videoUrl by remember(videoId, maxHeightOverride) { mutableStateOf<String?>(null) }
    var isLoading by remember(videoId, maxHeightOverride) { mutableStateOf(true) }
    var isFirstFrameRendered by remember(videoId, maxHeightOverride) { mutableStateOf(false) }

    val blurImageRequest = remember(albumArtUri, context) {
        albumArtUri?.let {
            ImageRequest.Builder(context)
                .data(it)
                .crossfade(true)
                .build()
        }
    }

    LaunchedEffect(videoId, maxHeightOverride) {
        isLoading = true
        isFirstFrameRendered = false
        val result = YouTubeRepository.getVideoStreamUrl(videoId, maxHeightOverride = maxHeightOverride)
        val url = result.getOrNull()
        if (!url.isNullOrBlank()) {
            videoUrl = url
            isLoading = false
        } else {
            isLoading = false
            Toast.makeText(
                context,
                "No se pudo cargar el stream de video, mostrando carátula",
                Toast.LENGTH_SHORT
            ).show()
            onFallbackToCover()
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        // 1. Capa ambiental de fondo: Carátula suavemente difuminada mientras conecta
        if (blurImageRequest != null) {
            AsyncImage(
                model = blurImageRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(radius = 35.dp)
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            )
        }

        // 2. Indicador sutil de carga hasta que se renderice el primer fotograma real
        if (isLoading || !isFirstFrameRendered) {
            CircularProgressIndicator(
                color = Glassmorphism.emeraldAccent,
                modifier = Modifier.size(36.dp),
                strokeWidth = 2.5.dp
            )
        }

        // 3. Reproductor ExoPlayer acoplado a TextureView
        val activeVideoUrl = videoUrl
        if (activeVideoUrl != null) {
            val exoPlayer = remember(context, activeVideoUrl) {
                val okHttpFactory = OkHttpDataSource.Factory(PlaybackHttpClient.client)
                val defaultDataSource = DefaultDataSource.Factory(context, okHttpFactory)
                val resolvingDataSource = ResolvingDataSource.Factory(defaultDataSource) { dataSpec ->
                    StreamClientUtils.boundRemoteStreamLength(dataSpec)
                }
                val mediaSourceFactory = DefaultMediaSourceFactory(resolvingDataSource)

                ExoPlayer.Builder(context)
                    .setMediaSourceFactory(mediaSourceFactory)
                    .build().apply {
                        volume = 0f // Silenciado: el audio de alta fidelidad suena desde MusicService
                        repeatMode = Player.REPEAT_MODE_ONE
                        addListener(object : Player.Listener {
                            override fun onRenderedFirstFrame() {
                                android.util.Log.i("NativeVideoCanvas", "onRenderedFirstFrame")
                                isFirstFrameRendered = true
                            }

                            override fun onPlaybackStateChanged(playbackState: Int) {
                                android.util.Log.i("NativeVideoCanvas", "playbackState: $playbackState")
                            }

                            override fun onPlayerError(error: PlaybackException) {
                                android.util.Log.w("NativeVideoCanvas", "ExoPlayer video error: ${error.message}", error)
                                YouTubeRepository.invalidateVideoStreamCache(videoId)
                                onFallbackToCover()
                            }
                        })
                        setMediaItem(MediaItem.fromUri(activeVideoUrl))
                        prepare()
                        val initialPos = positionMsFlow.value
                        if (initialPos > 0) {
                            seekTo(initialPos)
                        }
                        playbackParameters = PlaybackParameters(playbackSpeed, playbackPitch)
                        if (isPlaying) {
                            play()
                        }
                    }
            }

            DisposableEffect(lifecycleOwner, exoPlayer) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_STOP -> exoPlayer.pause()
                        Lifecycle.Event.ON_START -> {
                            if (currentIsPlaying && !exoPlayer.isPlaying) {
                                exoPlayer.play()
                            }
                        }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    exoPlayer.release()
                }
            }

            // Sincronizar play / pause
            LaunchedEffect(exoPlayer, isPlaying) {
                if (isPlaying) {
                    if (!exoPlayer.isPlaying) exoPlayer.play()
                } else {
                    if (exoPlayer.isPlaying) exoPlayer.pause()
                }
            }

            // Sincronizar velocidad y tono con el reproductor de audio principal
            LaunchedEffect(exoPlayer, playbackSpeed, playbackPitch) {
                exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed, playbackPitch)
            }

            // Sincronizar seek manual sin recomponer la jerarquía Compose en cada tick
            LaunchedEffect(exoPlayer, positionMsFlow) {
                positionMsFlow.collect { pos ->
                    if (abs(exoPlayer.currentPosition - pos) > 2000L) {
                        exoPlayer.seekTo(pos)
                    }
                }
            }

            AndroidView(
                factory = { ctx ->
                    val view = LayoutInflater.from(ctx).inflate(
                        R.layout.view_video_canvas,
                        null,
                        false
                    ) as PlayerView
                    view.layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    view.useController = false
                    view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    view.setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    view.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    view.player = exoPlayer
                    view
                },
                update = { playerView ->
                    if (playerView.player != exoPlayer) {
                        playerView.player = exoPlayer
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
