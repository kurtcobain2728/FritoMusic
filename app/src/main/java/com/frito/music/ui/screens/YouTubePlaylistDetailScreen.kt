package com.frito.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.frito.music.ui.components.CollectionDownloadQualityBottomSheet
import com.frito.music.ui.theme.LocalAppColors
import com.frito.music.ui.viewmodels.PlayerViewModel
import com.frito.music.ui.viewmodels.StreamViewModel
import com.frito.music.utils.resize
import com.music.innertube.models.SongItem

@Composable
fun YouTubePlaylistDetailScreen(
    playlistId: String,
    streamViewModel: StreamViewModel,
    playerViewModel: PlayerViewModel,
    onBack: () -> Unit
) {
    val appColors = LocalAppColors.current

    val playlistPage by streamViewModel.selectedPlaylistSongs.collectAsState()
    val isLoading by streamViewModel.isLoadingPlaylists.collectAsState()
    val errorMessage by streamViewModel.errorMessage.collectAsState()

    val listState = rememberSaveable(key = "yt_playlist_$playlistId", saver = LazyListState.Saver) {
        LazyListState()
    }

    LaunchedEffect(playlistId) {
        streamViewModel.loadPlaylistSongs(playlistId)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appColors.background)
    ) {
        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize()) {
                CircularProgressIndicator(
                    color = Color(0xFF1DB954),
                    modifier = Modifier.align(Alignment.Center)
                )
                Box(
                    modifier = Modifier
                        .statusBarsPadding()
                        .padding(top = 12.dp, start = 16.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(appColors.surface)
                        .clickable { onBack() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Volver",
                        tint = appColors.textPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        } else if (errorMessage != null) {
            Box(modifier = Modifier.fillMaxSize()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Text(
                        text = errorMessage ?: "",
                        color = Color.Red,
                        modifier = Modifier.padding(16.dp)
                    )
                    Button(
                        onClick = { streamViewModel.loadPlaylistSongs(playlistId) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF1DB954)
                        )
                    ) {
                        Text("Reintentar", color = Color.White)
                    }
                }
                Box(
                    modifier = Modifier
                        .statusBarsPadding()
                        .padding(top = 12.dp, start = 16.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(appColors.surface)
                        .clickable { onBack() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Volver",
                        tint = appColors.textPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        } else if (playlistPage != null) {
            val page = playlistPage!!
            val playlist = page.playlist
            val songs = page.songs
            var showDownloadPlaylistSheet by remember { mutableStateOf(false) }

            if (showDownloadPlaylistSheet && songs.isNotEmpty()) {
                CollectionDownloadQualityBottomSheet(
                    collectionTitle = playlist.title.ifBlank { "Playlist" },
                    subtitleOwner = playlist.author?.name ?: "YouTube Music",
                    coverUrl = playlist.thumbnail,
                    songs = songs,
                    isPlaylist = true,
                    onDismiss = { showDownloadPlaylistSheet = false }
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize()
            ) {
                // Header
                item {
                    Box(modifier = Modifier.fillMaxWidth().height(340.dp)) {
                        Box(modifier = Modifier.fillMaxSize().background(Color.DarkGray)) {
                            if (playlist.thumbnail != null) {
                                AsyncImage(
                                    model = playlist.thumbnail.resize(width = 500),
                                    contentDescription = playlist.title,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .padding(top = 48.dp, start = 16.dp)
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.5f))
                                .clickable { onBack() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .align(Alignment.BottomCenter)
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.Transparent,
                                        0.45f to appColors.background.copy(alpha = 0.72f),
                                        1f to appColors.background
                                    )
                                )
                        )
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp)
                        ) {
                            Text(
                                text = playlist.title,
                                color = appColors.textPrimary,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = playlist.author?.name ?: "Playlist",
                                color = appColors.textSecondary,
                                fontSize = 16.sp
                            )
                            if (songs.isNotEmpty()) {
                                Text(
                                    text = "${songs.size} canciones",
                                    color = appColors.textSecondary.copy(alpha = 0.8f),
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                }

                // Play All / Shuffle buttons
                if (songs.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Shuffle Button
                            Button(
                                onClick = {
                                    if (!playerViewModel.shuffleModeEnabled.value) {
                                        playerViewModel.toggleShuffle()
                                    }
                                    val randomIndex = songs.indices.random()
                                    playPlaylistSongs(songs, randomIndex, streamViewModel, playerViewModel)
                                },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = appColors.surface
                                ),
                                shape = RoundedCornerShape(24.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Shuffle,
                                    contentDescription = null,
                                    tint = appColors.textPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Aleatorio",
                                    color = appColors.textPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            // Play All Button
                            Button(
                                onClick = {
                                    playPlaylistSongs(songs, 0, streamViewModel, playerViewModel)
                                },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF1DB954)
                                ),
                                shape = RoundedCornerShape(24.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = Color.White
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Reproducir",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            // Download Playlist Button
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(appColors.surface)
                                    .clickable { showDownloadPlaylistSheet = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = "Descargar playlist",
                                    tint = appColors.accent,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }

                // Songs list
                itemsIndexed(songs, key = { index, song -> "${song.id}_$index" }) { index, song ->
                    YouTubePlaylistSongItem(
                        index = index + 1,
                        song = song,
                        onClick = {
                            playPlaylistSongs(songs, index, streamViewModel, playerViewModel)
                        }
                    )
                }

                // Bottom spacing
                item { Spacer(modifier = Modifier.height(40.dp)) }
            }
        }
    }
}

private fun playPlaylistSongs(
    songs: List<SongItem>,
    startIndex: Int,
    streamViewModel: StreamViewModel,
    playerViewModel: PlayerViewModel
) {
    val song = songs[startIndex]
    streamViewModel.playAlbumSong(song, playerViewModel, queueSongs = songs)
}

@Composable
fun YouTubePlaylistSongItem(
    index: Int,
    song: SongItem,
    onClick: () -> Unit
) {
    val appColors = LocalAppColors.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "$index",
            color = appColors.textSecondary,
            fontSize = 16.sp,
            modifier = Modifier.width(24.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF1A1A1A)),
            contentAlignment = Alignment.Center
        ) {
            if (song.thumbnail != null) {
                AsyncImage(
                    model = song.thumbnail.resize(width = 112),
                    contentDescription = song.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = appColors.textSecondary
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                color = appColors.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = song.artists.joinToString(", ") { it.name },
                color = appColors.textSecondary,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color(0xFF1DB954))
                .clickable { onClick() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = "Play",
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}