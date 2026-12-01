package com.frito.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.frito.music.data.models.AudioFile
import com.frito.music.data.models.FolderNode
import com.frito.music.ui.theme.AppColors
import com.frito.music.ui.theme.LocalAppColors
import com.frito.music.ui.theme.textColorForBackground
import com.frito.music.ui.viewmodels.PlayerViewModel
import java.util.Locale

data class OfflineAlbumGroup(
    val albumName: String,
    val artistName: String,
    val coverUri: String?,
    val tracks: List<AudioFile>
)

/**
 * Pantalla de detalle de Artista Offline inspirada fielmente en la referencia del usuario:
 * Hero inmersivo con foto real del artista en caché + nombre centrado + conteo/duración total +
 * sección Canciones + secciones Álbumes / Sencillos con botón Play en esquina inferior izquierda + FAB ▶.
 */
@Composable
fun OfflineArtistDetailScreen(
    artistName: String,
    artistPhotoUrl: String?,
    songs: List<AudioFile>,
    playerViewModel: PlayerViewModel,
    onAlbumClick: (OfflineAlbumGroup) -> Unit,
    onBack: () -> Unit
) {
    val appColors = LocalAppColors.current
    val context = LocalContext.current
    val favorites by playerViewModel.favorites.collectAsState()
    var showTopMenu by remember { mutableStateOf(false) }

    val sortedSongs = remember(songs) {
        songs.sortedBy { it.title.lowercase(Locale.ROOT) }
    }
    val totalDurationMs = remember(sortedSongs) { sortedSongs.sumOf { it.durationMs.coerceAtLeast(0L) } }
    val heroImage = remember(artistPhotoUrl, sortedSongs) {
        artistPhotoUrl?.takeIf { it.isNotBlank() } ?: sortedSongs.firstOrNull { !it.albumUri.isNullOrBlank() }?.albumUri
    }

    val groupedReleases = remember(sortedSongs, artistName) {
        sortedSongs
            .groupBy { it.album.ifBlank { "Sencillos" } }
            .map { (albumTitle, tracks) ->
                OfflineAlbumGroup(
                    albumName = albumTitle,
                    artistName = artistName,
                    coverUri = tracks.firstOrNull { !it.albumUri.isNullOrBlank() }?.albumUri,
                    tracks = tracks.sortedBy { it.title.lowercase(Locale.ROOT) }
                )
            }
            .sortedByDescending { it.tracks.size }
    }
    val albums = remember(groupedReleases) { groupedReleases.filter { it.tracks.size >= 4 } }
    val singles = remember(groupedReleases) { groupedReleases.filter { it.tracks.size < 4 } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (appColors.background == Color.Transparent) Color(0xFF141114) else appColors.background)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 136.dp)
        ) {
            // ── Hero Full-Bleed con foto del artista + nombre centrado + conteo • duración ──
            item(key = "artist_hero") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(370.dp)
                ) {
                    if (!heroImage.isNullOrBlank()) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(heroImage)
                                .crossfade(300)
                                .build(),
                            contentDescription = artistName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(appColors.surface),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = null,
                                tint = appColors.textSecondary.copy(alpha = 0.35f),
                                modifier = Modifier.size(110.dp)
                            )
                        }
                    }

                    val fadeBottom = if (appColors.background == Color.Transparent) Color(0xFF141114) else appColors.background
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = 0.35f),
                                    0.45f to Color.Transparent,
                                    0.78f to fadeBottom.copy(alpha = 0.84f),
                                    1f to fadeBottom
                                )
                            )
                    )

                    // Top bar transparente: ← y ⋮
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .align(Alignment.TopCenter),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Volver",
                                tint = Color.White
                            )
                        }
                        Box {
                            IconButton(onClick = { showTopMenu = true }) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "Más opciones",
                                    tint = Color.White
                                )
                            }
                            DropdownMenu(
                                expanded = showTopMenu,
                                onDismissRequest = { showTopMenu = false },
                                modifier = Modifier.background(appColors.surface)
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Reproducir aleatorio", color = appColors.textPrimary) },
                                    leadingIcon = { Icon(Icons.Rounded.Shuffle, contentDescription = null, tint = appColors.accent) },
                                    onClick = {
                                        showTopMenu = false
                                        if (sortedSongs.isNotEmpty()) {
                                            if (!playerViewModel.shuffleModeEnabled.value) playerViewModel.toggleShuffle()
                                            playerViewModel.playAudios(sortedSongs.shuffled(), 0)
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Añadir todo a la cola", color = appColors.textPrimary) },
                                    leadingIcon = { Icon(Icons.Rounded.QueueMusic, contentDescription = null, tint = appColors.textSecondary) },
                                    onClick = {
                                        showTopMenu = false
                                        sortedSongs.forEach { playerViewModel.addToQueue(it) }
                                    }
                                )
                            }
                        }
                    }

                    // Nombre centrado + conteo • duración (como Captura 1)
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = artistName,
                            color = Color.White,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        val countLabel = if (sortedSongs.size == 1) "1 canción" else "${sortedSongs.size} canciones"
                        Text(
                            text = "$countLabel • ${FolderNode.formatTotalDuration(totalDurationMs)}",
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // ── Sección Canciones ──
            if (sortedSongs.isNotEmpty()) {
                item(key = "header_songs") {
                    Text(
                        text = "Canciones",
                        color = appColors.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 10.dp)
                    )
                }

                itemsIndexed(sortedSongs, key = { _, song -> song.path }) { index, song ->
                    OfflineSongDetailRow(
                        song = song,
                        isFavorite = favorites.contains(song.path),
                        appColors = appColors,
                        onPlay = { playerViewModel.playAudios(sortedSongs, index) },
                        onPlayNext = { playerViewModel.playNext(song) },
                        onAddToQueue = { playerViewModel.addToQueue(song) },
                        onToggleFavorite = { playerViewModel.toggleFavorite(song.path) }
                    )
                }
            }

            // ── Sección Álbumes (4+ pistas) ──
            if (albums.isNotEmpty()) {
                item(key = "header_albums") {
                    HorizontalDivider(
                        color = appColors.textSecondary.copy(alpha = 0.12f),
                        modifier = Modifier.padding(vertical = 14.dp)
                    )
                    Text(
                        text = "Álbumes",
                        color = appColors.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(albums, key = { it.albumName }) { group ->
                            OfflineReleaseCard(
                                group = group,
                                appColors = appColors,
                                onClick = { onAlbumClick(group) },
                                onPlayClick = { playerViewModel.playAudios(group.tracks, 0) }
                            )
                        }
                    }
                }
            }

            // ── Sección Sencillos (1–3 pistas, como Captura 1) ──
            if (singles.isNotEmpty()) {
                item(key = "header_singles") {
                    HorizontalDivider(
                        color = appColors.textSecondary.copy(alpha = 0.12f),
                        modifier = Modifier.padding(vertical = 14.dp)
                    )
                    Text(
                        text = "Sencillos",
                        color = appColors.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(singles, key = { it.albumName }) { group ->
                            OfflineReleaseCard(
                                group = group,
                                appColors = appColors,
                                onClick = { onAlbumClick(group) },
                                onPlayClick = { playerViewModel.playAudios(group.tracks, 0) }
                            )
                        }
                    }
                }
            }
        }

        // ── FAB flotante inferior derecho ▶ (idéntico a Captura 1) ──
        if (sortedSongs.isNotEmpty()) {
            FloatingActionButton(
                onClick = { playerViewModel.playAudios(sortedSongs, 0) },
                containerColor = appColors.accent,
                contentColor = textColorForBackground(appColors.accent),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 112.dp)
                    .size(56.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Reproducir todo",
                    modifier = Modifier.size(30.dp)
                )
            }
        }
    }
}

@Composable
internal fun OfflineReleaseCard(
    group: OfflineAlbumGroup,
    appColors: AppColors,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Column(
        modifier = modifier
            .width(152.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(152.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(appColors.surface)
        ) {
            if (!group.coverUri.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(group.coverUri)
                        .size(320)
                        .crossfade(200)
                        .build(),
                    contentDescription = group.albumName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = appColors.textSecondary,
                    modifier = Modifier
                        .size(48.dp)
                        .align(Alignment.Center)
                )
            }

            // Botón Play en esquina inferior izquierda (exacto a Captura 1)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .size(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .clickable(onClick = onPlayClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Reproducir",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = group.albumName,
            color = appColors.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = group.artistName,
            color = appColors.textSecondary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun OfflineSongDetailRow(
    song: AudioFile,
    isFavorite: Boolean,
    appColors: AppColors,
    onPlay: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val context = LocalContext.current
    var showMenu by remember { mutableStateOf(false) }
    val durationStr = remember(song.durationMs) { FolderNode.formatTotalDuration(song.durationMs) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
            .padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(50.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(appColors.surface),
            contentAlignment = Alignment.Center
        ) {
            if (!song.albumUri.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(song.albumUri)
                        .size(140)
                        .crossfade(200)
                        .build(),
                    contentDescription = song.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = appColors.textSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                color = appColors.textPrimary,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${song.artist} • $durationStr",
                color = appColors.textSecondary,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box {
            IconButton(onClick = { showMenu = true }) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Opciones",
                    tint = appColors.textSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false },
                modifier = Modifier.background(appColors.surface)
            ) {
                DropdownMenuItem(
                    text = { Text("Reproducir siguiente", color = appColors.textPrimary) },
                    leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = appColors.accent) },
                    onClick = {
                        showMenu = false
                        onPlayNext()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Añadir a la cola", color = appColors.textPrimary) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, tint = appColors.textSecondary) },
                    onClick = {
                        showMenu = false
                        onAddToQueue()
                    }
                )
                DropdownMenuItem(
                    text = { Text(if (isFavorite) "Quitar de favoritos" else "Añadir a favoritos", color = appColors.textPrimary) },
                    leadingIcon = {
                        Icon(
                            imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = null,
                            tint = if (isFavorite) Color(0xFFFF6B6B) else appColors.textSecondary
                        )
                    },
                    onClick = {
                        showMenu = false
                        onToggleFavorite()
                    }
                )
            }
        }
    }
}
