package com.frito.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.PlayArrow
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
import com.frito.music.data.models.FolderNode
import com.frito.music.ui.theme.LocalAppColors
import com.frito.music.ui.theme.textColorForBackground
import com.frito.music.ui.viewmodels.PlayerViewModel

@Composable
fun OfflineAlbumDetailScreen(
    albumGroup: OfflineAlbumGroup,
    playerViewModel: PlayerViewModel,
    onBack: () -> Unit
) {
    val appColors = LocalAppColors.current
    val context = LocalContext.current
    val favorites by playerViewModel.favorites.collectAsState()
    val totalDurationMs = remember(albumGroup.tracks) { albumGroup.tracks.sumOf { it.durationMs.coerceAtLeast(0L) } }
    val fadeBg = if (appColors.background == Color.Transparent) Color(0xFF141114) else appColors.background

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(fadeBg)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 136.dp)
        ) {
            item(key = "offline_album_hero") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                ) {
                    if (!albumGroup.coverUri.isNullOrBlank()) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(albumGroup.coverUri)
                                .crossfade(300)
                                .build(),
                            contentDescription = albumGroup.albumName,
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
                                imageVector = Icons.Rounded.Album,
                                contentDescription = null,
                                tint = appColors.textSecondary.copy(alpha = 0.35f),
                                modifier = Modifier.size(100.dp)
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = 0.40f),
                                    0.45f to Color.Transparent,
                                    0.78f to fadeBg.copy(alpha = 0.86f),
                                    1f to fadeBg
                                )
                            )
                    )

                    Box(
                        modifier = Modifier
                            .statusBarsPadding()
                            .padding(start = 16.dp, top = 10.dp)
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.52f))
                            .clickable(onClick = onBack)
                            .align(Alignment.TopStart),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Volver",
                            tint = Color.White
                        )
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = albumGroup.albumName,
                            color = Color.White,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val countLabel = if (albumGroup.tracks.size == 1) "1 canción" else "${albumGroup.tracks.size} canciones"
                        Text(
                            text = "${albumGroup.artistName} • $countLabel • ${FolderNode.formatTotalDuration(totalDurationMs)}",
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 13.5.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            // Botones Reproducir y Aleatorio
            item(key = "offline_album_actions") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = {
                            if (albumGroup.tracks.isNotEmpty()) {
                                playerViewModel.playAudios(albumGroup.tracks, 0)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = appColors.accent),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = textColorForBackground(appColors.accent)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "Reproducir",
                            color = textColorForBackground(appColors.accent),
                            fontWeight = FontWeight.Bold
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            if (albumGroup.tracks.isNotEmpty()) {
                                if (!playerViewModel.shuffleModeEnabled.value) playerViewModel.toggleShuffle()
                                playerViewModel.playAudios(albumGroup.tracks.shuffled(), 0)
                            }
                        },
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Shuffle, contentDescription = null, tint = appColors.textPrimary)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Aleatorio", color = appColors.textPrimary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            itemsIndexed(albumGroup.tracks, key = { _, song -> song.path }) { index, song ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${index + 1}",
                        color = appColors.textSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .padding(start = 14.dp)
                            .width(24.dp)
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        OfflineSongDetailRow(
                            song = song,
                            isFavorite = favorites.contains(song.path),
                            appColors = appColors,
                            onPlay = { playerViewModel.playAudios(albumGroup.tracks, index) },
                            onPlayNext = { playerViewModel.playNext(song) },
                            onAddToQueue = { playerViewModel.addToQueue(song) },
                            onToggleFavorite = { playerViewModel.toggleFavorite(song.path) }
                        )
                    }
                }
            }
        }
    }
}
