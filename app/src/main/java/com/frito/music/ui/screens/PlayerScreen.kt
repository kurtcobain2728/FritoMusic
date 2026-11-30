package com.frito.music.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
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
import com.frito.music.ui.screens.player.PlayerSpeedPitchSheet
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
    val playbackSpeed by viewModel.playbackSpeed.collectAsState()
    val playbackPitch by viewModel.playbackPitch.collectAsState()
    val currentQueue by viewModel.currentQueue.collectAsState()
    val currentQueueIndex by viewModel.currentQueueIndex.collectAsState()

    var showLyrics by remember { mutableStateOf(false) }
    var showPlaylistSheet by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var showAddToYouTubePlaylist by remember { mutableStateOf(false) }
    var showDownloadQualitySheet by remember { mutableStateOf(false) }
    var showNerdStatsSheet by remember { mutableStateOf(false) }
    var showSpeedPitchSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var isVideoMode by remember(currentVideoId) { mutableStateOf(false) }
    var isVideoAvailable by remember(currentVideoId) { mutableStateOf(false) }

    BackHandler(enabled = showLyrics) {
        showLyrics = false
    }

    LaunchedEffect(currentVideoId, isOnline) {
        isVideoMode = false
        isVideoAvailable = false
        val videoId = currentVideoId
        if (isOnline && !videoId.isNullOrBlank()) {
            val isRealVideo = com.frito.music.data.network.yt.YouTubeRepository.isRealMusicVideo(videoId)
            val available = com.frito.music.data.network.yt.YouTubeRepository.hasVideoTrack(videoId)
            isVideoAvailable = available
            if (available && isRealVideo) {
                isVideoMode = true
            }
        }
    }

    val appColors = LocalAppColors.current
    val haptics = rememberAppHaptics()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val isDark = appColors.isDark
    val effectivePrimary = if (isVideoMode) Color.White else appColors.textPrimary
    val effectiveSecondary = if (isVideoMode) Color.White.copy(alpha = 0.78f) else appColors.textSecondary
    val overlayPillBg = if (isDark || isVideoMode) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
    val overlayPillBorder = if (isDark || isVideoMode) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.06f)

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
        // Fondo del reproductor: Video Canvas full-bleed (estilo Spotify Canvas / YT Music) o ambiental
        if (isVideoMode && !currentVideoId.isNullOrBlank()) {
            NativeVideoCanvasPlayer(
                videoId = currentVideoId!!,
                isPlaying = isPlaying,
                positionMsFlow = viewModel.positionMs,
                playbackSpeed = playbackSpeed,
                playbackPitch = playbackPitch,
                albumArtUri = audio.albumUri?.let { ImageUtils.highRes(it) } ?: audio.albumUri,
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
                    .padding(top = 8.dp, bottom = 12.dp)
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
                    .padding(bottom = 8.dp),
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
                                (if (isPlaying) Glassmorphism.emeraldAccent else appColors.accent)
                                    .copy(alpha = 0.12f)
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
                                        .background(Glassmorphism.emeraldAccent)
                                )
                            }
                            Text(
                                text = "REPRODUCIENDO",
                                color = if (isPlaying) Glassmorphism.emeraldAccent else appColors.accent,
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
                            imageVector = if (isOnline) Icons.Rounded.PlaylistAdd else Icons.Rounded.BookmarkBorder,
                            contentDescription = "Añadir a lista",
                            tint = effectivePrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Toggle [ Carátula | Video ] visible únicamente si la pista es online y tiene video disponible
            if (isOnline && !currentVideoId.isNullOrBlank() && isVideoAvailable) {
                Row(
                    modifier = Modifier
                        .padding(bottom = 10.dp)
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
            }

            if (!isVideoMode) {
                // Carátula 3D con Scale Punch y Aura Esmeralda Dinámica
                val albumArtScale by animateFloatAsState(
                    targetValue = if (isPlaying) 1.0f else 0.92f,
                    animationSpec = AppAnimations.fluidPlayerTween,
                    label = "albumArtScale"
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                        .aspectRatio(1f)
                        .scale(albumArtScale)
                        .glowShadow(
                            color = Color.Black,
                            alpha = if (isDark) 0.55f else 0.18f,
                            blurRadius = 40.dp,
                            offsetY = 18.dp,
                            shape = RoundedCornerShape(28.dp)
                        )
                        .then(
                            if (isPlaying) {
                                Modifier.glowShadow(
                                    color = Glassmorphism.emeraldAccent,
                                    alpha = if (isDark) 0.35f else 0.25f,
                                    blurRadius = 36.dp,
                                    spreadRadius = 1.dp,
                                    offsetY = 8.dp,
                                    shape = RoundedCornerShape(28.dp)
                                )
                            } else Modifier
                        )
                        .clip(RoundedCornerShape(28.dp))
                        .background(appColors.surface)
                        .border(
                            width = 1.dp,
                            color = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(28.dp)
                        )
                ) {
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
                }
            } else {
                // Modo Video activo: la carátula se retira por completo para mostrar el video Canvas en todo el reproductor
                Spacer(modifier = Modifier.weight(1f))
            }

            Spacer(modifier = Modifier.weight(1f))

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

            Spacer(modifier = Modifier.height(16.dp))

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

            Spacer(modifier = Modifier.weight(1f))

            // Controles Principales de Reproducción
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
                            if (shuffleModeEnabled) Glassmorphism.emeraldAccent.copy(alpha = 0.18f)
                            else Color.Transparent
                        )
                        .then(
                            if (shuffleModeEnabled) {
                                Modifier.border(
                                    width = 1.dp,
                                    color = Glassmorphism.emeraldAccent.copy(alpha = 0.45f),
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
                        tint = if (shuffleModeEnabled) Glassmorphism.emeraldAccent else effectiveSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Anterior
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

                // Botón Play / Pause Central con Gradiente Esmeralda y Resplandor Difuso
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
                            color = Glassmorphism.emeraldGradientStart,
                            alpha = 0.42f,
                            blurRadius = 24.dp,
                            offsetY = 8.dp,
                            shape = CircleShape
                        )
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    Glassmorphism.emeraldGradientStart,
                                    Glassmorphism.emeraldGradientEnd
                                )
                            )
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

                // Siguiente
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

                // Repetir
                val isRepeatActive = repeatMode != Player.REPEAT_MODE_OFF
                val repeatIcon = if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat

                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (isRepeatActive) Glassmorphism.emeraldAccent.copy(alpha = 0.18f)
                            else Color.Transparent
                        )
                        .then(
                            if (isRepeatActive) {
                                Modifier.border(
                                    width = 1.dp,
                                    color = Glassmorphism.emeraldAccent.copy(alpha = 0.45f),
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
                        tint = if (isRepeatActive) Glassmorphism.emeraldAccent else effectiveSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Botones Cápsula de Cristal: Velocidad & Tono + Letra + Lista
            Row(
                modifier = Modifier
                    .padding(bottom = 12.dp)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 1. Botón Velocidad y Tono (Estilo Musicolet)
                Box(
                    modifier = Modifier
                        .glowShadow(
                            color = Color.Black,
                            alpha = if (isDark) 0.30f else 0.12f,
                            blurRadius = 16.dp,
                            offsetY = 4.dp,
                            shape = RoundedCornerShape(24.dp)
                        )
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            if (playbackSpeed != 1.0f || playbackPitch != 1.0f)
                                Glassmorphism.emeraldAccent.copy(alpha = 0.18f)
                            else Color.White.copy(alpha = 0.08f)
                        )
                        .border(
                            width = 1.dp,
                            color = if (playbackSpeed != 1.0f || playbackPitch != 1.0f)
                                Glassmorphism.emeraldAccent.copy(alpha = 0.40f)
                            else Color.White.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(24.dp)
                        )
                        .clickable {
                            haptics.light()
                            showSpeedPitchSheet = true
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(
                                    if (playbackSpeed != 1.0f || playbackPitch != 1.0f)
                                        Glassmorphism.emeraldAccent.copy(alpha = 0.25f)
                                    else Color(0xFF3B82F6).copy(alpha = 0.20f)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = null,
                                tint = if (playbackSpeed != 1.0f || playbackPitch != 1.0f)
                                    Glassmorphism.emeraldAccent
                                else Color(0xFF60A5FA),
                                modifier = Modifier.size(13.dp)
                            )
                        }
                        Text(
                            text = String.format(java.util.Locale.US, "%.2fx", playbackSpeed),
                            color = effectivePrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.2).sp
                        )
                    }
                }

                // 2. Botón Letra en tiempo real
                Box(
                    modifier = Modifier
                        .glowShadow(
                            color = Color.Black,
                            alpha = if (isDark) 0.30f else 0.12f,
                            blurRadius = 16.dp,
                            offsetY = 4.dp,
                            shape = RoundedCornerShape(24.dp)
                        )
                        .clip(RoundedCornerShape(24.dp))
                        .background(overlayPillBg)
                        .border(
                            width = 1.dp,
                            color = overlayPillBorder,
                            shape = RoundedCornerShape(24.dp)
                        )
                        .clickable {
                            haptics.light()
                            showLyrics = true
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF10B981).copy(alpha = 0.20f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lyrics,
                                contentDescription = null,
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(13.dp)
                            )
                        }
                        Text(
                            text = "Letra",
                            color = effectivePrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.2).sp
                        )
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowUp,
                            contentDescription = null,
                            tint = effectiveSecondary.copy(alpha = 0.8f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // 3. Botón Lista (Cola de Reproducción)
                Box(
                    modifier = Modifier
                        .glowShadow(
                            color = Color.Black,
                            alpha = if (isDark) 0.30f else 0.12f,
                            blurRadius = 16.dp,
                            offsetY = 4.dp,
                            shape = RoundedCornerShape(24.dp)
                        )
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            if (showQueueSheet) Glassmorphism.emeraldAccent.copy(alpha = 0.18f)
                            else overlayPillBg
                        )
                        .border(
                            width = 1.dp,
                            color = if (showQueueSheet) Glassmorphism.emeraldAccent.copy(alpha = 0.40f)
                            else overlayPillBorder,
                            shape = RoundedCornerShape(24.dp)
                        )
                        .clickable {
                            haptics.light()
                            showQueueSheet = true
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF8B5CF6).copy(alpha = 0.20f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                contentDescription = null,
                                tint = Color(0xFFA78BFA),
                                modifier = Modifier.size(13.dp)
                            )
                        }
                        Text(
                            text = "Lista",
                            color = effectivePrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.2).sp
                        )
                        if (currentQueue.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(appColors.accent.copy(alpha = 0.25f))
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = "${currentQueue.size}",
                                    color = appColors.accent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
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
                playbackSpeed = playbackSpeed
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

        // Bottom Sheet: Cola de Reproducción ("Lista")
        if (showQueueSheet) {
            PlayerQueueSheet(
                currentQueue = currentQueue,
                currentQueueIndex = currentQueueIndex,
                isPlaying = isPlaying,
                appColors = appColors,
                haptics = haptics,
                onDismiss = { showQueueSheet = false },
                onPlayIndex = { index -> viewModel.playQueueIndex(index) }
            )
        }
    }
}
