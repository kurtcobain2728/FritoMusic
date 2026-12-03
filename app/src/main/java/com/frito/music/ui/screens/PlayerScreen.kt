package com.frito.music.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.frito.music.data.models.AudioFile
import com.frito.music.data.models.LyricsUiState
import com.frito.music.ui.components.AddToYouTubePlaylistModal
import com.frito.music.ui.components.DownloadQualityBottomSheet
import com.frito.music.ui.components.SyncedLyricsView
import com.frito.music.ui.screens.player.NativeVideoCanvasPlayer
import com.frito.music.ui.screens.player.PlayerCreatePlaylistDialog
import com.frito.music.ui.screens.player.PlayerLocalPlaylistSheet
import com.frito.music.ui.screens.player.PlayerNerdStatsSheet
import com.frito.music.ui.screens.player.PlayerProgressSection
import com.frito.music.ui.screens.player.PlayerQueueSheet
import com.frito.music.ui.screens.player.PlayerSleepTimerAndBoostSheet
import com.frito.music.ui.screens.player.PlayerSpeedPitchSheet
import com.frito.music.ui.screens.player.formatDuration
import com.frito.music.ui.theme.AppAnimations
import com.frito.music.ui.theme.Glassmorphism
import com.frito.music.ui.theme.LocalAppColors
import com.frito.music.ui.theme.glowShadow
import com.frito.music.ui.theme.rememberAppHaptics
import com.frito.music.ui.viewmodels.OnlineLibraryViewModel
import com.frito.music.ui.viewmodels.PlayerViewModel
import com.frito.music.ui.viewmodels.StreamViewModel
import com.frito.music.utils.ImageUtils
import kotlinx.coroutines.launch

/**
 * Pantalla completa de reproducción con estética Glassmorphism idéntica a Flutter:
 * - Carátula 3D con scale punch y resplandor esmeralda dinámico.
 * - Botón Play central con gradiente verde y resplandor difuso.
 * - Barra Waveform acústica de 62 bandas con oscilador analógico continuo.
 * - Chip de artista interactivo y controles en cristal translúcido.
 */
@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel,
    streamViewModel: StreamViewModel,
    onlineLibraryViewModel: OnlineLibraryViewModel,
    onNavigateToArtist: (String) -> Unit = {},
    onClose: () -> Unit
) {
    val isPlaying by viewModel.isPlaying.collectAsState()
    val currentAudio by viewModel.currentAudio.collectAsState()
    val shuffleModeEnabled by viewModel.shuffleModeEnabled.collectAsState()
    val repeatMode by viewModel.repeatMode.collectAsState()
    val isCurrentFavorite by viewModel.isCurrentFavorite.collectAsState()
    val likedSongIds by onlineLibraryViewModel.likedSongIds.collectAsState()

    val currentPath = currentAudio?.path.orEmpty()
    val isOnline = currentPath.startsWith("http")
    val currentVideoId by viewModel.currentVideoId.collectAsState()
    val isOnlineLiked = currentVideoId != null && likedSongIds.contains(currentVideoId)
    val playlists by viewModel.playlists.collectAsState()
    val lyricsState by viewModel.lyricsState.collectAsState()
    val positionMs by viewModel.positionMs.collectAsState()
    val bestPartResult by viewModel.bestPartResult.collectAsState()
    val playbackSpeed by viewModel.playbackSpeed.collectAsState()
    val playbackPitch by viewModel.playbackPitch.collectAsState()
    val currentQueue by viewModel.currentQueue.collectAsState()
    val currentQueueIndex by viewModel.currentQueueIndex.collectAsState()
    val autoplayEnabled by viewModel.autoplayEnabled.collectAsState()
    val sleepRemainingMs by viewModel.sleepTimerRemainingMs.collectAsState()
    val sleepStopAfterCurrent by viewModel.sleepStopAfterCurrent.collectAsState()
    val boostPercent by viewModel.equalizerManager.boostPercent.collectAsState()
    val extendedBoostUnlocked by viewModel.equalizerManager.extendedBoostUnlocked.collectAsState()

    var showLyrics by remember { mutableStateOf(false) }
    var showPlaylistSheet by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var showAddToYouTubePlaylist by remember { mutableStateOf(false) }
    var showDownloadQualitySheet by remember { mutableStateOf(false) }
    var showNerdStatsSheet by remember { mutableStateOf(false) }
    var showSpeedPitchSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showSleepBoostSheet by remember { mutableStateOf(false) }
    var isVideoMode by remember(currentVideoId) { mutableStateOf(false) }
    var isVideoAvailable by remember(currentVideoId) { mutableStateOf(false) }
    var videoQualityOverride by remember(currentVideoId) { mutableStateOf<Int?>(null) }
    var showDoubleTapHeart by remember { mutableStateOf(false) }

    val contextForEffects = LocalContext.current

    BackHandler(enabled = showLyrics) {
        showLyrics = false
    }

    LaunchedEffect(currentVideoId, isOnline) {
        isVideoMode = false
        isVideoAvailable = false
        videoQualityOverride = null
        val videoId = currentVideoId
        if (isOnline && !videoId.isNullOrBlank()) {
            val isRealVideo = com.frito.music.data.network.yt.YouTubeRepository.isRealMusicVideo(videoId)
            val available = com.frito.music.data.network.yt.YouTubeRepository.hasVideoTrack(videoId)
            isVideoAvailable = available
            val shouldAutoStart = com.frito.music.data.preferences.AppBehaviorPreferences.shouldAutoStartVideoCanvas(contextForEffects)
            if (available && isRealVideo && shouldAutoStart) {
                isVideoMode = true
            }
        }
    }

    val appColors = LocalAppColors.current
    val playerCustomSpec = com.frito.music.ui.theme.LocalCustomThemeSpec.current
    val haptics = rememberAppHaptics()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val isDark = appColors.isDark
    val effectivePrimary = when {
        isVideoMode -> Color.White
        playerCustomSpec.isFrutigerAero -> Color.White
        else -> appColors.textPrimary
    }
    val effectiveSecondary = when {
        isVideoMode -> Color.White.copy(alpha = 0.78f)
        playerCustomSpec.isFrutigerAero -> Color.White.copy(alpha = 0.88f)
        else -> appColors.textSecondary
    }
    val overlayPillBg = when {
        playerCustomSpec.isLiquidGlass -> Color.White.copy(alpha = 0.17f)
        playerCustomSpec.isWalkman -> Color(0xCC2C2722)
        playerCustomSpec.isVaporSunset -> Color(0xBB251044)
        playerCustomSpec.isFrutigerAero -> Color.White.copy(alpha = 0.34f)
        isDark || isVideoMode -> Color.White.copy(alpha = 0.08f)
        else -> Color.Black.copy(alpha = 0.05f)
    }
    val overlayPillBorder = when {
        playerCustomSpec.isLiquidGlass -> Color.White.copy(alpha = 0.52f)
        playerCustomSpec.isWalkman -> appColors.accent.copy(alpha = 0.45f)
        playerCustomSpec.isVaporSunset -> appColors.accent.copy(alpha = 0.65f)
        playerCustomSpec.isFrutigerAero -> Color.White.copy(alpha = 0.88f)
        isDark || isVideoMode -> Color.White.copy(alpha = 0.14f)
        else -> Color.Black.copy(alpha = 0.06f)
    }

    val audio = currentAudio ?: return

    val favIsActive = if (isOnline) isOnlineLiked else isCurrentFavorite

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                var dragY = 0f
                detectVerticalDragGestures(
                    onDragStart = { dragY = 0f },
                    onDragEnd = {
                        if (dragY > 60 && !showLyrics) {
                            haptics.light()
                            onClose()
                        } else if (dragY > 60 && showLyrics) {
                            haptics.light()
                            showLyrics = false
                        } else if (dragY < -60 && !showLyrics) {
                            haptics.light()
                            showLyrics = true
                        }
                    },
                    onVerticalDrag = { _, dragAmount ->
                        dragY += dragAmount
                    }
                )
            }
    ) {
        // Fondo del reproductor: Video Canvas full-bleed (estilo Spotify Canvas) o ambiental
        if (isVideoMode && !currentVideoId.isNullOrBlank()) {
            NativeVideoCanvasPlayer(
                videoId = currentVideoId!!,
                isPlaying = isPlaying,
                positionMsFlow = viewModel.positionMs,
                playbackSpeed = playbackSpeed,
                playbackPitch = playbackPitch,
                albumArtUri = audio.albumUri?.let { ImageUtils.highRes(it) } ?: audio.albumUri,
                maxHeightOverride = videoQualityOverride,
                onFallbackToCover = { isVideoMode = false },
                modifier = Modifier.fillMaxSize()
            )
            // Gradiente oscuro para máxima legibilidad de títulos y controles
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.65f),
                                Color.Black.copy(alpha = 0.20f),
                                Color.Black.copy(alpha = 0.90f)
                            )
                        )
                    )
            )
        } else if (appColors.backgroundImageUri != null) {
            AsyncImage(
                model = appColors.backgroundImageUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(radius = 50.dp)
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(appColors.background)
            )
            com.frito.music.ui.theme.FritoBackgroundOverlay(
                spec = com.frito.music.ui.theme.LocalCustomThemeSpec.current
            )
        }

        // Contenido del reproductor
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Tirador superior de arrastre (Dismiss handle)
            Box(
                modifier = Modifier
                    .padding(top = 6.dp, bottom = 8.dp)
                    .width(44.dp)
                    .height(4.5.dp)
                    .clip(RoundedCornerShape(2.5.dp))
                    .background(
                        if (isDark) Color.White.copy(alpha = 0.25f)
                        else Color.Black.copy(alpha = 0.20f)
                    )
                    .clickable {
                        haptics.light()
                        onClose()
                    }
            )

            // Fila de acciones superior
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Botón circular de cerrar
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(overlayPillBg)
                        .border(
                            width = 1.dp,
                            color = overlayPillBorder,
                            shape = CircleShape
                        )
                        .clickable {
                            haptics.light()
                            onClose()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Cerrar",
                        tint = effectivePrimary,
                        modifier = Modifier.size(28.dp)
                    )
                }

                // Insignia central: REPRODUCIENDO + Álbum
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                when {
                                    playerCustomSpec.isFrutigerAero -> Color.White.copy(alpha = 0.28f)
                                    playerCustomSpec.isVaporSunset -> appColors.accent.copy(alpha = 0.22f)
                                    else -> (if (isPlaying) Glassmorphism.emeraldAccent else appColors.accent).copy(alpha = 0.12f)
                                }
                            )
                            .then(
                                if (playerCustomSpec.isFrutigerAero) Modifier.border(1.dp, Color.White.copy(alpha = 0.72f), RoundedCornerShape(12.dp))
                                else Modifier
                            )
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (isPlaying) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                playerCustomSpec.isFrutigerAero -> Color(0xFF74FF9E)
                                                playerCustomSpec.isVaporSunset -> Color(0xFF00F0FF)
                                                else -> Glassmorphism.emeraldAccent
                                            }
                                        )
                                )
                            }
                            Text(
                                text = "REPRODUCIENDO",
                                color = when {
                                    playerCustomSpec.isFrutigerAero -> Color.White
                                    playerCustomSpec.isVaporSunset -> Color(0xFFFFD6EE)
                                    isPlaying -> Glassmorphism.emeraldAccent
                                    else -> appColors.accent
                                },
                                fontSize = 10.sp,
                                letterSpacing = 1.2.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = audio.album.ifBlank { if (isOnline) "Streaming" else "Colección local" },
                            color = effectivePrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                }

                // Acciones a la derecha: Botón "!" (Información y Metadatos) y Añadir a lista
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Botón "!" para ver estadísticas nerd y editar metadatos
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(overlayPillBg)
                            .border(
                                width = 1.dp,
                                color = overlayPillBorder,
                                shape = CircleShape
                            )
                            .clickable {
                                haptics.light()
                                showNerdStatsSheet = true
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "Información y Metadatos",
                            tint = effectivePrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    // Botón circular de añadir a lista
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(overlayPillBg)
                            .border(
                                width = 1.dp,
                                color = overlayPillBorder,
                                shape = CircleShape
                            )
                            .clickable {
                                haptics.light()
                                if (isOnline && currentVideoId != null) {
                                    showAddToYouTubePlaylist = true
                                } else {
                                    showPlaylistSheet = true
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isOnline) Icons.AutoMirrored.Rounded.PlaylistAdd else Icons.Rounded.BookmarkBorder,
                            contentDescription = "Añadir a lista",
                            tint = effectivePrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            // Toggle [ Carátula | Video ] visible únicamente si la pista es online y tiene video disponible
            if (isOnline && !currentVideoId.isNullOrBlank() && isVideoAvailable) {
                Row(
                    modifier = Modifier
                        .padding(bottom = 6.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (isDark || isVideoMode) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f))
                        .border(
                            width = 1.dp,
                            color = if (isDark || isVideoMode) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(20.dp)
                        )
                        .padding(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (!isVideoMode) (if (isDark) Color.White.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.16f))
                                else Color.Transparent
                            )
                            .clickable {
                                haptics.light()
                                isVideoMode = false
                            }
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "Carátula",
                            color = if (!isVideoMode) effectivePrimary else effectiveSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (isVideoMode) Glassmorphism.emeraldAccent.copy(alpha = 0.35f)
                                else Color.Transparent
                            )
                            .clickable {
                                haptics.light()
                                isVideoMode = true
                            }
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "Video",
                            color = if (isVideoMode) Color.White else effectiveSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                if (isVideoMode) {
                    val qualityPillText = when (videoQualityOverride) {
                        1080 -> "1080p"
                        720 -> "720p"
                        480 -> "480p"
                        else -> {
                            val pref = com.frito.music.data.preferences.AppBehaviorPreferences.getVideoCanvasQuality(context)
                            if (pref == com.frito.music.data.preferences.VideoCanvasQuality.AUTO) "AUTO" else "${pref.maxHeight}p"
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.55f))
                            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                            .clickable {
                                haptics.light()
                                videoQualityOverride = when (videoQualityOverride) {
                                    null -> 720
                                    720 -> 480
                                    480 -> 1080
                                    else -> null
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = qualityPillText,
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                if (!isVideoMode) {
                    val targetArtSize = minOf(maxWidth - 16.dp, maxHeight - 8.dp).coerceAtLeast(120.dp)
                    val animatedArtSize by animateDpAsState(
                        targetValue = targetArtSize,
                        animationSpec = tween(220),
                        label = "responsiveArtSize"
                    )
                    val customThemeSpec = com.frito.music.ui.theme.LocalCustomThemeSpec.current
                val secondaryThemeAccent = remember(customThemeSpec.accentSecondaryHex) {
                    com.frito.music.ui.theme.FritoThemeEngine.parseHexColor(customThemeSpec.accentSecondaryHex, Color(0xFFFFD166))
                }
                val isCrtFrame = customThemeSpec.enabled && customThemeSpec.artworkShape == "CRT_MONITOR"
                val isCyberHexFrame = customThemeSpec.enabled && customThemeSpec.artworkShape == "HEX_TARGET_BRACKETS"
                val isCassetteFrame = customThemeSpec.enabled && customThemeSpec.artworkShape == "CASSETTE_DECK"
                val isWin95Frame = customThemeSpec.enabled && customThemeSpec.artworkShape == "WIN95_WINDOW"
                val isVinylTurntableFrame = customThemeSpec.enabled && customThemeSpec.artworkShape == "VINYL_TURNTABLE"
                val isVhsChromeSunsetFrame = customThemeSpec.enabled && customThemeSpec.artworkShape == "VHS_CHROME_SUNSET"
                val isCdJewelCaseFrame = customThemeSpec.enabled && customThemeSpec.artworkShape == "CD_JEWEL_CASE"
                val artShape: androidx.compose.ui.graphics.Shape = remember(customThemeSpec.enabled, customThemeSpec.artworkShape, customThemeSpec.cardCornerRadiusDp) {
                    if (!customThemeSpec.enabled) {
                        RoundedCornerShape(28.dp)
                    } else {
                        when (customThemeSpec.artworkShape) {
                            "CIRCLE_VINYL" -> CircleShape
                            "SQUARE" -> RoundedCornerShape(6.dp)
                            "CRT_MONITOR" -> RoundedCornerShape(0.dp)
                            "HEX_TARGET_BRACKETS" -> com.frito.music.ui.theme.ChamferCutShape(cutPx = 48f)
                            else -> RoundedCornerShape(customThemeSpec.cardCornerRadiusDp.coerceIn(12, 32).dp)
                        }
                    }
                }
                val isVinylMode = customThemeSpec.enabled && customThemeSpec.artworkShape == "CIRCLE_VINYL"

                // Carátula 3D con Scale Punch, Gestos (Swipe izq/der + Doble toque Favorito) y Marcos Temáticos
                val albumArtScale by animateFloatAsState(
                    targetValue = if (isPlaying) 1.0f else 0.92f,
                    animationSpec = AppAnimations.fluidPlayerTween,
                    label = "albumArtScale"
                )
                var artDragOffsetX by remember(audio.path) { mutableFloatStateOf(0f) }
                val animatedDragX by animateFloatAsState(
                    targetValue = artDragOffsetX,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
                    label = "artSwipeX"
                )

                LaunchedEffect(showDoubleTapHeart) {
                    if (showDoubleTapHeart) {
                        kotlinx.coroutines.delay(650L)
                        showDoubleTapHeart = false
                    }
                }

                val gestureModifier = Modifier
                    .size(animatedArtSize)
                    .graphicsLayer {
                        translationX = animatedDragX
                        rotationZ = (animatedDragX / 35f).coerceIn(-8f, 8f)
                    }
                    .scale(albumArtScale)
                    .pointerInput(audio.path, isOnline, currentVideoId, isOnlineLiked) {
                        detectTapGestures(
                            onDoubleTap = {
                                haptics.medium()
                                val videoId = currentVideoId
                                if (isOnline && videoId != null) {
                                    onlineLibraryViewModel.likeSong(videoId, !isOnlineLiked)
                                } else {
                                    viewModel.toggleFavorite()
                                }
                                showDoubleTapHeart = true
                            }
                        )
                    }
                    .pointerInput(audio.path) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                val finalOffset = artDragOffsetX
                                artDragOffsetX = 0f
                                if (finalOffset < -110f) {
                                    haptics.medium()
                                    viewModel.skipNext()
                                } else if (finalOffset > 110f) {
                                    haptics.medium()
                                    viewModel.skipPrevious()
                                }
                            },
                            onDragCancel = { artDragOffsetX = 0f },
                            onHorizontalDrag = { _, dragAmount ->
                                artDragOffsetX = (artDragOffsetX + dragAmount).coerceIn(-220f, 220f)
                            }
                        )
                    }

                val artworkInnerContent: @Composable BoxScope.() -> Unit = {
                    val cover = audio.albumUri?.let { ImageUtils.highRes(it) } ?: audio.albumUri
                    if (!cover.isNullOrBlank()) {
                        AsyncImage(
                            model = ImageRequest.Builder(LocalContext.current)
                                .data(cover)
                                .crossfade(true)
                                .build(),
                            contentDescription = "Carátula de ${audio.title}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            appColors.accent.copy(alpha = 0.3f),
                                            appColors.accent.copy(alpha = 0.1f)
                                        )
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = appColors.accent,
                                modifier = Modifier.size(72.dp)
                            )
                        }
                    }

                    // Centro de disco vinilo cuando el tema personalizado usa estilo CIRCLE_VINYL
                    if (isVinylMode) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(appColors.background.copy(alpha = 0.92f))
                                .border(2.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                        )
                    }

                    // Animación visual al dar doble toque sobre la carátula para Favorito
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showDoubleTapHeart,
                        enter = androidx.compose.animation.scaleIn(initialScale = 0.4f) + androidx.compose.animation.fadeIn(),
                        exit = androidx.compose.animation.scaleOut(targetScale = 1.3f) + androidx.compose.animation.fadeOut(),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(92.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (favIsActive) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = null,
                                tint = Glassmorphism.favoritePink,
                                modifier = Modifier.size(52.dp)
                            )
                        }
                    }
                }

                when {
                    isCrtFrame -> {
                        com.frito.music.ui.theme.FritoCrtMonitorFrame(
                            accentColor = appColors.accent,
                            modifier = gestureModifier,
                            content = artworkInnerContent
                        )
                    }
                    isCyberHexFrame -> {
                        com.frito.music.ui.theme.FritoCyberHexArtworkFrame(
                            cyanAccent = appColors.accent,
                            yellowAccent = secondaryThemeAccent,
                            modifier = gestureModifier,
                            content = artworkInnerContent
                        )
                    }
                    isCassetteFrame -> {
                        com.frito.music.ui.theme.FritoWalkmanCassetteFrame(
                            isPlaying = isPlaying,
                            accentColor = appColors.accent,
                            modifier = gestureModifier,
                            content = artworkInnerContent
                        )
                    }
                    isWin95Frame -> {
                        com.frito.music.ui.theme.FritoWin95WindowFrame(
                            windowTitle = "Reproduciendo.exe",
                            modifier = gestureModifier,
                            content = artworkInnerContent
                        )
                    }
                    isVinylTurntableFrame -> {
                        com.frito.music.ui.theme.FritoLiquidVinylTurntableFrame(
                            isPlaying = isPlaying,
                            goldAccent = appColors.accent,
                            modifier = gestureModifier,
                            content = artworkInnerContent
                        )
                    }
                    isVhsChromeSunsetFrame -> {
                        com.frito.music.ui.theme.FritoVhsChromeSunsetFrame(
                            pinkAccent = appColors.accent,
                            cyanAccent = secondaryThemeAccent,
                            isPlaying = isPlaying,
                            modifier = gestureModifier,
                            content = artworkInnerContent
                        )
                    }
                    isCdJewelCaseFrame -> {
                        com.frito.music.ui.theme.FritoCdJewelCaseFrame(
                            modifier = gestureModifier,
                            content = artworkInnerContent
                        )
                    }
                    else -> {
                        Box(
                            modifier = gestureModifier
                                .glowShadow(
                                    color = Color.Black,
                                    alpha = if (isDark) 0.55f else 0.18f,
                                    blurRadius = 40.dp,
                                    offsetY = 18.dp,
                                    shape = artShape
                                )
                                .then(
                                    if (isPlaying) {
                                        Modifier.glowShadow(
                                            color = if (customThemeSpec.enabled) appColors.accent else Glassmorphism.emeraldAccent,
                                            alpha = if (isDark) 0.35f else 0.25f,
                                            blurRadius = 36.dp,
                                            spreadRadius = 1.dp,
                                            offsetY = 8.dp,
                                            shape = artShape
                                        )
                                    } else Modifier
                                )
                                .clip(artShape)
                                .background(appColors.surface)
                                .border(
                                    width = if (isVinylMode) 2.5.dp else 1.dp,
                                    color = if (isDark) Color.White.copy(alpha = if (isVinylMode) 0.22f else 0.12f)
                                            else Color.Black.copy(alpha = 0.08f),
                                    shape = artShape
                                ),
                            content = artworkInnerContent
                        )
                    }
                }
                } else {
                    // Modo Video activo: la carátula se retira por completo para mostrar el video Canvas en todo el reproductor
                    Spacer(modifier = Modifier.fillMaxSize())
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            val isNearBestPart = bestPartResult?.let { bp ->
                positionMs in bp.timestampMs..(bp.timestampMs + 10_000L)
            } == true

            // Cápsula centrada "🎵 Mejor Parte" (funciona offline y online)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                com.frito.music.ui.screens.player.BestPartPillButton(
                    isHighlighted = isNearBestPart,
                    containerColor = if (isVideoMode) Color.Black.copy(alpha = 0.42f) else overlayPillBg,
                    borderColor = if (isVideoMode) Color.White.copy(alpha = 0.36f) else overlayPillBorder,
                    contentColor = effectivePrimary,
                    onClick = {
                        viewModel.jumpToBestPart()
                    }
                )
            }

            // Letra en vivo (solo idioma original) arriba del nombre de la canción, clickable para ir a Letras
            com.frito.music.ui.screens.player.PlayerLiveLyricTicker(
                lyricsState = lyricsState,
                positionMs = positionMs,
                activeColor = effectivePrimary,
                inactiveColor = effectiveSecondary.copy(alpha = 0.65f),
                onOpenLyrics = { showLyrics = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp)
            )

            // Título, Artista y Botones de Acción
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = audio.title,
                        color = effectivePrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.4).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))

                    // Chip estilizado de artista con flecha '>'
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(overlayPillBg)
                            .clickable(enabled = audio.artist.isNotBlank()) {
                                haptics.light()
                                val artistName = audio.artist.trim()
                                if (artistName.isNotEmpty()) {
                                    coroutineScope.launch {
                                        val artistId = streamViewModel.findArtistIdByName(artistName)
                                        if (artistId != null) {
                                            onClose()
                                            onNavigateToArtist(artistId)
                                        } else {
                                            android.widget.Toast.makeText(
                                                context,
                                                "No se encontró perfil para $artistName",
                                                android.widget.Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = audio.artist.ifBlank { "Desconocido" },
                                color = effectiveSecondary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = effectiveSecondary.copy(alpha = 0.7f),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                // Botón de Descarga (solo para streaming online)
                if (isOnline) {
                    Box(
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(overlayPillBg)
                            .border(
                                width = 1.dp,
                                color = overlayPillBorder,
                                shape = CircleShape
                            )
                            .clickable {
                                haptics.light()
                                showDownloadQualitySheet = true
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "Descargar",
                            tint = effectivePrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // Botón de Favorito / Me Gusta con aura roja/rosada
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(
                            if (favIsActive) Glassmorphism.favoritePink.copy(alpha = 0.15f)
                            else overlayPillBg
                        )
                        .border(
                            width = 1.dp,
                            color = if (favIsActive) Glassmorphism.favoritePink.copy(alpha = 0.40f)
                            else overlayPillBorder,
                            shape = CircleShape
                        )
                        .clickable {
                            haptics.light()
                            val videoId = currentVideoId
                            if (isOnline && videoId != null) {
                                onlineLibraryViewModel.likeSong(videoId, !isOnlineLiked)
                            } else {
                                viewModel.toggleFavorite()
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (favIsActive) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Favorito",
                        tint = if (favIsActive) Glassmorphism.favoritePink else effectivePrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Barra Waveform de Progreso Acústico & Tiempos
            PlayerProgressSection(
                viewModel = viewModel,
                isPlaying = isPlaying,
                showLyrics = showLyrics,
                isOnline = isOnline,
                audioPath = audio.path,
                isVideoMode = isVideoMode,
                appColors = appColors
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Controles Principales de Reproducción (adaptados a tema: Glass, Arcade 16-Bit o Cyberpunk Hex)
            val controlsThemeSpec = com.frito.music.ui.theme.LocalCustomThemeSpec.current
            val controlsSecondaryAccent = remember(controlsThemeSpec.accentSecondaryHex) {
                com.frito.music.ui.theme.FritoThemeEngine.parseHexColor(controlsThemeSpec.accentSecondaryHex, Color(0xFFFFD166))
            }
            val activeControlAccent = if (controlsThemeSpec.enabled) appColors.accent else Glassmorphism.emeraldAccent

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Shuffle
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (shuffleModeEnabled) activeControlAccent.copy(alpha = 0.18f)
                            else Color.Transparent
                        )
                        .then(
                            if (shuffleModeEnabled) {
                                Modifier.border(
                                    width = 1.dp,
                                    color = activeControlAccent.copy(alpha = 0.45f),
                                    shape = CircleShape
                                )
                            } else Modifier
                        )
                        .clickable {
                            haptics.light()
                            viewModel.toggleShuffle()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = "Aleatorio",
                        tint = if (shuffleModeEnabled) activeControlAccent else effectiveSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Anterior
                when {
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "ARCADE_BEVEL" -> {
                        com.frito.music.ui.theme.FritoArcadeBevelButton(
                            containerColor = appColors.accent,
                            sizeDp = 52.dp,
                            onClick = {
                                haptics.light()
                                viewModel.skipPrevious()
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipPrevious,
                                contentDescription = "Anterior",
                                tint = Color(0xFF101018),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "HEX_GLOW" -> {
                        val cyberBtnShape = remember { com.frito.music.ui.theme.ChamferCutShape(cutPx = 14f) }
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(cyberBtnShape)
                                .background(Color(0xFF0E1525))
                                .border(1.2.dp, appColors.accent.copy(alpha = 0.65f), cyberBtnShape)
                                .clickable {
                                    haptics.light()
                                    viewModel.skipPrevious()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipPrevious,
                                contentDescription = "Anterior",
                                tint = appColors.accent,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "METAL_DECK" -> {
                        com.frito.music.ui.theme.FritoWalkmanMetalButton(
                            accentColor = appColors.accent,
                            isPrimary = false,
                            sizeDp = 52.dp,
                            onClick = { haptics.light(); viewModel.skipPrevious() }
                        ) {
                            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Anterior", tint = Color(0xFFE7DFD5), modifier = Modifier.size(28.dp))
                        }
                    }
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "WIN95_BEVEL" -> {
                        com.frito.music.ui.theme.FritoWin95BevelButton(
                            sizeDp = 50.dp,
                            onClick = { haptics.light(); viewModel.skipPrevious() }
                        ) {
                            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Anterior", tint = Color.Black, modifier = Modifier.size(26.dp))
                        }
                    }
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "LIQUID_GLASS_ORB" -> {
                        com.frito.music.ui.theme.FritoLiquidGlassOrbButton(
                            goldAccent = appColors.accent,
                            isPrimary = false,
                            sizeDp = 54.dp,
                            onClick = { haptics.light(); viewModel.skipPrevious() }
                        ) {
                            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Anterior", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "VAPOR_CHROME_RING" -> {
                        com.frito.music.ui.theme.FritoVaporChromeRingButton(
                            pinkAccent = appColors.accent,
                            cyanAccent = controlsSecondaryAccent,
                            isPrimary = false,
                            sizeDp = 54.dp,
                            onClick = { haptics.light(); viewModel.skipPrevious() }
                        ) {
                            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Anterior", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "FRUTIGER_AQUA_ORB" -> {
                        com.frito.music.ui.theme.FritoFrutigerAquaOrbButton(
                            isPrimary = false,
                            sizeDp = 54.dp,
                            onClick = { haptics.light(); viewModel.skipPrevious() }
                        ) {
                            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Anterior", tint = Color(0xFF074263), modifier = Modifier.size(28.dp))
                        }
                    }
                    else -> {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(overlayPillBg)
                                .border(
                                    width = 1.dp,
                                    color = overlayPillBorder,
                                    shape = CircleShape
                                )
                                .clickable {
                                    haptics.light()
                                    viewModel.skipPrevious()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipPrevious,
                                contentDescription = "Anterior",
                                tint = effectivePrimary,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                }

                // Botón Play / Pause Central
                when {
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "ARCADE_BEVEL" -> {
                        com.frito.music.ui.theme.FritoArcadeBevelButton(
                            containerColor = appColors.accent,
                            sizeDp = 76.dp,
                            onClick = {
                                haptics.medium()
                                viewModel.playPause()
                            }
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Play/Pausa",
                                tint = Color(0xFF101018),
                                modifier = Modifier.size(40.dp)
                            )
                        }
                    }
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "HEX_GLOW" -> {
                        com.frito.music.ui.theme.FritoCyberHexButton(
                            cyanAccent = appColors.accent,
                            yellowAccent = controlsSecondaryAccent,
                            sizeDp = 78.dp,
                            onClick = {
                                haptics.medium()
                                viewModel.playPause()
                            }
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Play/Pausa",
                                tint = appColors.accent,
                                modifier = Modifier.size(40.dp)
                            )
                        }
                    }
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "METAL_DECK" -> {
                        com.frito.music.ui.theme.FritoWalkmanMetalButton(
                            accentColor = appColors.accent,
                            isPrimary = true,
                            sizeDp = 76.dp,
                            onClick = { haptics.medium(); viewModel.playPause() }
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Play/Pausa",
                                tint = appColors.accent,
                                modifier = Modifier.size(40.dp)
                            )
                        }
                    }
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "WIN95_BEVEL" -> {
                        com.frito.music.ui.theme.FritoWin95BevelButton(
                            sizeDp = 72.dp,
                            onClick = { haptics.medium(); viewModel.playPause() }
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Play/Pausa",
                                tint = Color(0xFF000080),
                                modifier = Modifier.size(38.dp)
                            )
                        }
                    }
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "LIQUID_GLASS_ORB" -> {
                        com.frito.music.ui.theme.FritoLiquidGlassOrbButton(
                            goldAccent = appColors.accent,
                            isPrimary = true,
                            sizeDp = 78.dp,
                            onClick = { haptics.medium(); viewModel.playPause() }
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Play/Pausa",
                                tint = appColors.accent,
                                modifier = Modifier.size(42.dp)
                            )
                        }
                    }
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "VAPOR_CHROME_RING" -> {
                        com.frito.music.ui.theme.FritoVaporChromeRingButton(
                            pinkAccent = appColors.accent,
                            cyanAccent = controlsSecondaryAccent,
                            isPrimary = true,
                            sizeDp = 80.dp,
                            onClick = { haptics.medium(); viewModel.playPause() }
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Play/Pausa",
                                tint = Color.White,
                                modifier = Modifier.size(42.dp)
                            )
                        }
                    }
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "FRUTIGER_AQUA_ORB" -> {
                        com.frito.music.ui.theme.FritoFrutigerAquaOrbButton(
                            isPrimary = true,
                            sizeDp = 82.dp,
                            onClick = { haptics.medium(); viewModel.playPause() }
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Play/Pausa",
                                tint = Color.White,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                    }
                    else -> {
                        val playInteractionSource = remember { MutableInteractionSource() }
                        val isPlayPressed by playInteractionSource.collectIsPressedAsState()
                        val playButtonScale by animateFloatAsState(
                            targetValue = if (isPlayPressed) 0.92f else 1f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessHigh
                            ),
                            label = "playScale"
                        )

                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .scale(playButtonScale)
                                .glowShadow(
                                    color = if (controlsThemeSpec.enabled) appColors.accent else Glassmorphism.emeraldGradientStart,
                                    alpha = 0.42f,
                                    blurRadius = 24.dp,
                                    offsetY = 8.dp,
                                    shape = CircleShape
                                )
                                .clip(CircleShape)
                                .background(
                                    if (controlsThemeSpec.enabled) {
                                        Brush.linearGradient(listOf(appColors.accent, appColors.accent.copy(alpha = 0.85f)))
                                    } else {
                                        Brush.linearGradient(
                                            colors = listOf(
                                                Glassmorphism.emeraldGradientStart,
                                                Glassmorphism.emeraldGradientEnd
                                            )
                                        )
                                    }
                                )
                                .clickable(
                                    interactionSource = playInteractionSource,
                                    indication = null
                                ) {
                                    haptics.medium()
                                    viewModel.playPause()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Play/Pausa",
                                tint = Color.White,
                                modifier = Modifier.size(42.dp)
                            )
                        }
                    }
                }

                // Siguiente
                when {
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "ARCADE_BEVEL" -> {
                        com.frito.music.ui.theme.FritoArcadeBevelButton(
                            containerColor = controlsSecondaryAccent,
                            sizeDp = 52.dp,
                            onClick = {
                                haptics.light()
                                viewModel.skipNext()
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = "Siguiente",
                                tint = Color(0xFF101018),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "HEX_GLOW" -> {
                        val cyberBtnShape = remember { com.frito.music.ui.theme.ChamferCutShape(cutPx = 14f) }
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(cyberBtnShape)
                                .background(Color(0xFF0E1525))
                                .border(1.2.dp, controlsSecondaryAccent.copy(alpha = 0.65f), cyberBtnShape)
                                .clickable {
                                    haptics.light()
                                    viewModel.skipNext()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = "Siguiente",
                                tint = controlsSecondaryAccent,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "METAL_DECK" -> {
                        com.frito.music.ui.theme.FritoWalkmanMetalButton(
                            accentColor = appColors.accent,
                            isPrimary = false,
                            sizeDp = 52.dp,
                            onClick = { haptics.light(); viewModel.skipNext() }
                        ) {
                            Icon(Icons.Rounded.SkipNext, contentDescription = "Siguiente", tint = Color(0xFFE7DFD5), modifier = Modifier.size(28.dp))
                        }
                    }
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "WIN95_BEVEL" -> {
                        com.frito.music.ui.theme.FritoWin95BevelButton(
                            sizeDp = 50.dp,
                            onClick = { haptics.light(); viewModel.skipNext() }
                        ) {
                            Icon(Icons.Rounded.SkipNext, contentDescription = "Siguiente", tint = Color.Black, modifier = Modifier.size(26.dp))
                        }
                    }
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "LIQUID_GLASS_ORB" -> {
                        com.frito.music.ui.theme.FritoLiquidGlassOrbButton(
                            goldAccent = appColors.accent,
                            isPrimary = false,
                            sizeDp = 54.dp,
                            onClick = { haptics.light(); viewModel.skipNext() }
                        ) {
                            Icon(Icons.Rounded.SkipNext, contentDescription = "Siguiente", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "VAPOR_CHROME_RING" -> {
                        com.frito.music.ui.theme.FritoVaporChromeRingButton(
                            pinkAccent = appColors.accent,
                            cyanAccent = controlsSecondaryAccent,
                            isPrimary = false,
                            sizeDp = 54.dp,
                            onClick = { haptics.light(); viewModel.skipNext() }
                        ) {
                            Icon(Icons.Rounded.SkipNext, contentDescription = "Siguiente", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                    controlsThemeSpec.enabled && controlsThemeSpec.buttonStyle == "FRUTIGER_AQUA_ORB" -> {
                        com.frito.music.ui.theme.FritoFrutigerAquaOrbButton(
                            isPrimary = false,
                            sizeDp = 54.dp,
                            onClick = { haptics.light(); viewModel.skipNext() }
                        ) {
                            Icon(Icons.Rounded.SkipNext, contentDescription = "Siguiente", tint = Color(0xFF074263), modifier = Modifier.size(28.dp))
                        }
                    }
                    else -> {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(overlayPillBg)
                                .border(
                                    width = 1.dp,
                                    color = overlayPillBorder,
                                    shape = CircleShape
                                )
                                .clickable {
                                    haptics.light()
                                    viewModel.skipNext()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = "Siguiente",
                                tint = effectivePrimary,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                }

                // Repetir
                val isRepeatActive = repeatMode != Player.REPEAT_MODE_OFF
                val repeatIcon = if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat

                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (isRepeatActive) activeControlAccent.copy(alpha = 0.18f)
                            else Color.Transparent
                        )
                        .then(
                            if (isRepeatActive) {
                                Modifier.border(
                                    width = 1.dp,
                                    color = activeControlAccent.copy(alpha = 0.45f),
                                    shape = CircleShape
                                )
                            } else Modifier
                        )
                        .clickable {
                            haptics.light()
                            viewModel.toggleRepeat()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = repeatIcon,
                        contentDescription = "Repetir",
                        tint = if (isRepeatActive) activeControlAccent else effectiveSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Botones Cápsula de Cristal: Velocidad & Tono + Letra + Lista + Sueño/Boost (siempre visibles y sin recorte)
            Row(
                modifier = Modifier
                    .padding(bottom = 10.dp)
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 1. Botón Velocidad y Tono
                Box(
                    modifier = Modifier
                        .glowShadow(
                            color = Color.Black,
                            alpha = if (isDark) 0.30f else 0.12f,
                            blurRadius = 14.dp,
                            offsetY = 4.dp,
                            shape = RoundedCornerShape(22.dp)
                        )
                        .clip(RoundedCornerShape(22.dp))
                        .background(
                            if (playbackSpeed != 1.0f || playbackPitch != 1.0f)
                                Glassmorphism.emeraldAccent.copy(alpha = 0.18f)
                            else overlayPillBg
                        )
                        .border(
                            width = 1.dp,
                            color = if (playbackSpeed != 1.0f || playbackPitch != 1.0f)
                                Glassmorphism.emeraldAccent.copy(alpha = 0.40f)
                            else overlayPillBorder,
                            shape = RoundedCornerShape(22.dp)
                        )
                        .clickable {
                            haptics.light()
                            showSpeedPitchSheet = true
                        }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(17.dp)
                                .clip(CircleShape)
                                .background(
                                    if (playbackSpeed != 1.0f || playbackPitch != 1.0f)
                                        Glassmorphism.emeraldAccent.copy(alpha = 0.25f)
                                    else Color(0xFF3B82F6).copy(alpha = 0.22f)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = null,
                                tint = if (playbackSpeed != 1.0f || playbackPitch != 1.0f)
                                    Glassmorphism.emeraldAccent
                                else Color(0xFF60A5FA),
                                modifier = Modifier.size(11.dp)
                            )
                        }
                        Text(
                            text = String.format(java.util.Locale.US, "%.2fx", playbackSpeed),
                            color = effectivePrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // 2. Botón Letra en tiempo real
                Box(
                    modifier = Modifier
                        .glowShadow(
                            color = Color.Black,
                            alpha = if (isDark) 0.30f else 0.12f,
                            blurRadius = 14.dp,
                            offsetY = 4.dp,
                            shape = RoundedCornerShape(22.dp)
                        )
                        .clip(RoundedCornerShape(22.dp))
                        .background(overlayPillBg)
                        .border(
                            width = 1.dp,
                            color = overlayPillBorder,
                            shape = RoundedCornerShape(22.dp)
                        )
                        .clickable {
                            haptics.light()
                            showLyrics = true
                        }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(17.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF10B981).copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lyrics,
                                contentDescription = null,
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(11.dp)
                            )
                        }
                        Text(
                            text = "Letra",
                            color = effectivePrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // 3. Botón Lista (Cola de Reproducción)
                Box(
                    modifier = Modifier
                        .glowShadow(
                            color = Color.Black,
                            alpha = if (isDark) 0.30f else 0.12f,
                            blurRadius = 14.dp,
                            offsetY = 4.dp,
                            shape = RoundedCornerShape(22.dp)
                        )
                        .clip(RoundedCornerShape(22.dp))
                        .background(
                            if (showQueueSheet) Glassmorphism.emeraldAccent.copy(alpha = 0.18f)
                            else overlayPillBg
                        )
                        .border(
                            width = 1.dp,
                            color = if (showQueueSheet) Glassmorphism.emeraldAccent.copy(alpha = 0.40f)
                            else overlayPillBorder,
                            shape = RoundedCornerShape(22.dp)
                        )
                        .clickable {
                            haptics.light()
                            showQueueSheet = true
                        }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(17.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF8B5CF6).copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                contentDescription = null,
                                tint = Color(0xFFA78BFA),
                                modifier = Modifier.size(11.dp)
                            )
                        }
                        Text(
                            text = "Lista",
                            color = effectivePrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                        if (currentQueue.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(appColors.accent.copy(alpha = 0.25f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = "${currentQueue.size}",
                                    color = appColors.accent,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                // 4. Botón Rápido: Temporizador de apagado + Sobrevolumen (100%–200%)
                val hasTimerOrBoost = sleepRemainingMs > 0L || sleepStopAfterCurrent || boostPercent > 100
                Box(
                    modifier = Modifier
                        .glowShadow(
                            color = Color.Black,
                            alpha = if (isDark) 0.30f else 0.12f,
                            blurRadius = 14.dp,
                            offsetY = 4.dp,
                            shape = RoundedCornerShape(22.dp)
                        )
                        .clip(RoundedCornerShape(22.dp))
                        .background(
                            if (hasTimerOrBoost) appColors.accent.copy(alpha = 0.20f)
                            else overlayPillBg
                        )
                        .border(
                            width = 1.dp,
                            color = if (hasTimerOrBoost) appColors.accent.copy(alpha = 0.50f) else overlayPillBorder,
                            shape = RoundedCornerShape(22.dp)
                        )
                        .clickable {
                            haptics.light()
                            showSleepBoostSheet = true
                        }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(17.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFF59E0B).copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bedtime,
                                contentDescription = "Temporizador y Sobrevolumen",
                                tint = if (hasTimerOrBoost) appColors.accent else Color(0xFFFBBF24),
                                modifier = Modifier.size(11.dp)
                            )
                        }
                        Text(
                            text = when {
                                sleepRemainingMs > 0L -> formatDuration(sleepRemainingMs)
                                boostPercent > 100 -> "$boostPercent%"
                                else -> "Boost"
                            },
                            color = if (hasTimerOrBoost) appColors.accent else effectivePrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        // Overlay de Letras Sincronizadas (solo recolecta positionMs mientras está visible)
        AnimatedVisibility(
            visible = showLyrics,
            enter = slideInVertically(
                initialOffsetY = { it },
                animationSpec = AppAnimations.playerSlideTween()
            ),
            exit = slideOutVertically(
                targetOffsetY = { it },
                animationSpec = AppAnimations.playerSlideTween()
            )
        ) {
            val lyricsPositionMs by viewModel.positionMs.collectAsState()
            val lyricsDurationMs by viewModel.durationMs.collectAsState()
            SyncedLyricsView(
                lyricsState = lyricsState,
                positionMs = lyricsPositionMs,
                onSeekTo = { viewModel.seekTo(it) },
                onClose = {
                    haptics.light()
                    showLyrics = false
                },
                onRefresh = { viewModel.refreshLyrics() },
                albumArtUri = audio.albumUri,
                title = audio.title,
                artist = audio.artist,
                accentColor = appColors.accent,
                isPlaying = isPlaying,
                playbackSpeed = playbackSpeed,
                audioPath = audio.path,
                videoId = currentVideoId,
                durationMs = lyricsDurationMs
            )
        }

        // Bottom Sheet para Listas de Reproducción Locales
        if (showPlaylistSheet) {
            PlayerLocalPlaylistSheet(
                playlists = playlists,
                appColors = appColors,
                onDismiss = { showPlaylistSheet = false },
                onCreateNewClick = {
                    showPlaylistSheet = false
                    showCreateDialog = true
                },
                onSelectPlaylist = { playlistId ->
                    viewModel.addCurrentAudioToPlaylist(playlistId)
                    showPlaylistSheet = false
                }
            )
        }

        // Diálogo para Crear Lista Local
        if (showCreateDialog) {
            PlayerCreatePlaylistDialog(
                playlistName = newPlaylistName,
                onNameChange = { newPlaylistName = it },
                appColors = appColors,
                onDismiss = { showCreateDialog = false },
                onConfirm = {
                    if (newPlaylistName.isNotBlank()) {
                        val newPl = viewModel.createPlaylist(newPlaylistName.trim())
                        viewModel.addCurrentAudioToPlaylist(newPl.id)
                    }
                    showCreateDialog = false
                    newPlaylistName = ""
                }
            )
        }

        // Modal para añadir a YouTube Music Playlist
        if (showAddToYouTubePlaylist) {
            val videoId = currentVideoId ?: audio.path.substringAfterLast("/")
            AddToYouTubePlaylistModal(
                videoId = videoId,
                streamViewModel = streamViewModel,
                onDismiss = { showAddToYouTubePlaylist = false },
                onPlaylistCreated = { showAddToYouTubePlaylist = false }
            )
        }

        // Sheet de Selección de Calidad de Descarga
        if (showDownloadQualitySheet) {
            val videoId = currentVideoId?.ifBlank { null }
                ?: Regex("""(?<=v=|\/vi\/|youtu\.be\/|\/shorts\/)[a-zA-Z0-9_-]{11}""").find(audio.path)?.value
                ?: if (audio.path.length == 11 && !audio.path.startsWith("http")) audio.path else ""
            DownloadQualityBottomSheet(
                videoId = videoId,
                title = audio.title,
                artist = audio.artist,
                albumArtUrl = audio.albumUri,
                albumName = audio.album,
                onDismiss = { showDownloadQualitySheet = false }
            )
        }

        // Bottom Sheet: Estadísticas Nerd y Edición de Metadatos
        if (showNerdStatsSheet) {
            PlayerNerdStatsSheet(
                audio = audio,
                isOnline = isOnline,
                currentVideoId = currentVideoId,
                appColors = appColors,
                onDismiss = { showNerdStatsSheet = false },
                onSaveMetadata = { title, artist, album ->
                    viewModel.updateCurrentAudioMetadata(title, artist, album)
                }
            )
        }

        // Bottom Sheet: Velocidad y Tono
        if (showSpeedPitchSheet) {
            PlayerSpeedPitchSheet(
                playbackSpeed = playbackSpeed,
                playbackPitch = playbackPitch,
                appColors = appColors,
                onDismiss = { showSpeedPitchSheet = false },
                onApplyPreset = { preset -> viewModel.applySpeedPitchPreset(preset) },
                onParametersChange = { speed, pitch -> viewModel.setPlaybackParameters(speed, pitch) }
            )
        }

        // Bottom Sheet: Cola de Reproducción ("Lista") interactiva
        if (showQueueSheet) {
            PlayerQueueSheet(
                currentQueue = currentQueue,
                currentQueueIndex = currentQueueIndex,
                isPlaying = isPlaying,
                appColors = appColors,
                haptics = haptics,
                onDismiss = { showQueueSheet = false },
                onPlayIndex = { index -> viewModel.playQueueIndex(index) },
                autoplayEnabled = autoplayEnabled,
                onToggleAutoplay = { viewModel.toggleAutoplay() },
                onMoveItem = { from, to -> viewModel.moveQueueItem(from, to) },
                onRemoveItem = { idx -> viewModel.removeQueueItem(idx) }
            )
        }

        // Bottom Sheet: Temporizador de apagado + Sobrevolumen rápido
        if (showSleepBoostSheet) {
            PlayerSleepTimerAndBoostSheet(
                sleepRemainingMs = sleepRemainingMs,
                stopAfterCurrent = sleepStopAfterCurrent,
                boostPercent = boostPercent,
                extendedBoostUnlocked = extendedBoostUnlocked,
                appColors = appColors,
                onStartSleepMinutes = { mins -> viewModel.startSleepTimer(mins) },
                onSetStopAfterCurrent = { viewModel.setSleepStopAfterCurrent() },
                onCancelSleep = { viewModel.cancelSleepTimer() },
                onBoostChange = { pct -> viewModel.equalizerManager.setBoostPercent(pct) },
                onToggleExtendedBoost = { unlocked -> viewModel.equalizerManager.setExtendedBoostUnlocked(unlocked) },
                onDismiss = { showSleepBoostSheet = false }
            )
        }
    }
}
