package com.frito.music.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.frito.music.data.models.AudioFile
import com.frito.music.data.models.StreamableTrack
import com.frito.music.ui.theme.LocalAppColors
import com.frito.music.ui.viewmodels.OnlineLibraryViewModel
import com.frito.music.ui.viewmodels.PlayerViewModel
import com.frito.music.ui.viewmodels.StreamViewModel
import com.music.innertube.YouTube
import com.music.innertube.models.SongItem
import com.music.innertube.models.WatchEndpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Menú contextual completo (⋮) reutilizable para canciones de Stream, Artista y Álbum:
 * - Reproducir siguiente
 * - Añadir a la cola
 * - Descargar
 * - Añadir a playlist de YouTube Music
 * - Ir al artista
 * - Ir al álbum
 * - Iniciar Radio de esta canción
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StreamSongContextSheet(
    videoId: String,
    title: String,
    artist: String,
    artistBrowseId: String? = null,
    albumName: String? = null,
    albumBrowseId: String? = null,
    thumbnailUrl: String,
    durationMs: Long = 0L,
    playerViewModel: PlayerViewModel,
    streamViewModel: StreamViewModel,
    onlineLibraryViewModel: OnlineLibraryViewModel? = null,
    onNavigateToArtist: ((String) -> Unit)? = null,
    onNavigateToAlbum: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val appColors = LocalAppColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showDownloadSheet by remember { mutableStateOf(false) }
    var showAddToYtPlaylist by remember { mutableStateOf(false) }

    val audioStub = remember(videoId, title, artist, albumName, thumbnailUrl, durationMs) {
        AudioFile(
            id = videoId.hashCode().toLong(),
            title = title,
            artist = artist,
            path = "",
            durationMs = durationMs,
            sizeBytes = 0L,
            albumUri = thumbnailUrl.ifBlank { null },
            album = albumName ?: "Stream",
            dateAdded = 0L
        )
    }

    if (showDownloadSheet) {
        DownloadQualityBottomSheet(
            videoId = videoId,
            title = title,
            artist = artist,
            albumArtUrl = thumbnailUrl,
            albumName = albumName ?: "",
            onDismiss = {
                showDownloadSheet = false
                onDismiss()
            }
        )
        return
    }

    if (showAddToYtPlaylist) {
        AddToYouTubePlaylistModal(
            videoId = videoId,
            streamViewModel = streamViewModel,
            onDismiss = {
                showAddToYtPlaylist = false
                onDismiss()
            },
            onPlaylistCreated = {
                showAddToYtPlaylist = false
                onDismiss()
            }
        )
        return
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = appColors.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 20.dp)
        ) {
            // Cabecera de la canción
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(appColors.background),
                    contentAlignment = Alignment.Center
                ) {
                    if (thumbnailUrl.isNotBlank()) {
                        AsyncImage(
                            model = thumbnailUrl,
                            contentDescription = title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = appColors.textSecondary)
                    }
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        color = appColors.textPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = artist,
                        color = appColors.textSecondary,
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            HorizontalDivider(
                color = appColors.textSecondary.copy(alpha = 0.14f),
                modifier = Modifier.padding(vertical = 8.dp)
            )

            ContextActionRow(
                icon = Icons.Rounded.PlayArrow,
                label = "Reproducir siguiente",
                tint = appColors.accent
            ) {
                playerViewModel.playNext(audioStub, videoId = videoId)
                Toast.makeText(context, "Se reproducirá a continuación", Toast.LENGTH_SHORT).show()
                onDismiss()
            }

            ContextActionRow(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                label = "Añadir a la cola",
                tint = appColors.textPrimary
            ) {
                playerViewModel.addToQueue(audioStub, videoId = videoId)
                Toast.makeText(context, "Añadida al final de la cola", Toast.LENGTH_SHORT).show()
                onDismiss()
            }

            ContextActionRow(
                icon = Icons.Rounded.Radio,
                label = "Iniciar Radio de esta canción",
                tint = Color(0xFF10B981)
            ) {
                Toast.makeText(context, "Creando Radio para $title...", Toast.LENGTH_SHORT).show()
                scope.launch {
                    val radioSongs = withContext(Dispatchers.IO) {
                        YouTube.next(WatchEndpoint(videoId = videoId)).getOrNull()?.items.orEmpty()
                    }
                    if (radioSongs.isNotEmpty()) {
                        val firstSong = radioSongs.firstOrNull { it.id == videoId } ?: radioSongs.first()
                        streamViewModel.playArtistSong(firstSong, playerViewModel, queueSongs = radioSongs)
                    } else {
                        streamViewModel.playTrack(
                            StreamableTrack(
                                videoId = videoId,
                                title = title,
                                artist = artist,
                                album = albumName,
                                durationMs = durationMs,
                                thumbnailUrl = thumbnailUrl
                            ),
                            playerViewModel
                        )
                    }
                    onDismiss()
                }
            }

            ContextActionRow(
                icon = Icons.Rounded.Download,
                label = "Descargar canción",
                tint = appColors.accent
            ) {
                showDownloadSheet = true
            }

            ContextActionRow(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                label = "Añadir a playlist de YouTube",
                tint = appColors.textPrimary
            ) {
                showAddToYtPlaylist = true
            }

            if (onNavigateToArtist != null && artist.isNotBlank()) {
                ContextActionRow(
                    icon = Icons.Rounded.Person,
                    label = "Ir al artista",
                    tint = appColors.textPrimary
                ) {
                    if (!artistBrowseId.isNullOrBlank()) {
                        onNavigateToArtist(artistBrowseId)
                        onDismiss()
                    } else {
                        scope.launch {
                            val foundId = withContext(Dispatchers.IO) {
                                YouTube.search(artist, YouTube.SearchFilter.FILTER_ARTIST)
                                    .getOrNull()?.items
                                    ?.filterIsInstance<com.music.innertube.models.ArtistItem>()
                                    ?.firstOrNull()?.id
                            }
                            if (!foundId.isNullOrBlank()) {
                                onNavigateToArtist(foundId)
                            } else {
                                Toast.makeText(context, "No se encontró el perfil del artista", Toast.LENGTH_SHORT).show()
                            }
                            onDismiss()
                        }
                    }
                }
            }

            if (onNavigateToAlbum != null && (!albumBrowseId.isNullOrBlank() || !albumName.isNullOrBlank())) {
                ContextActionRow(
                    icon = Icons.Rounded.Album,
                    label = "Ir al álbum",
                    tint = appColors.textPrimary
                ) {
                    if (!albumBrowseId.isNullOrBlank()) {
                        onNavigateToAlbum(albumBrowseId)
                        onDismiss()
                    } else {
                        scope.launch {
                            val foundId = withContext(Dispatchers.IO) {
                                YouTube.search("${albumName.orEmpty()} $artist", YouTube.SearchFilter.FILTER_ALBUM)
                                    .getOrNull()?.items
                                    ?.filterIsInstance<com.music.innertube.models.AlbumItem>()
                                    ?.firstOrNull()?.browseId
                            }
                            if (!foundId.isNullOrBlank()) {
                                onNavigateToAlbum(foundId)
                            } else {
                                Toast.makeText(context, "No se encontró el álbum", Toast.LENGTH_SHORT).show()
                            }
                            onDismiss()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContextActionRow(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    val appColors = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            color = appColors.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
fun StreamSongContextSheet(
    song: SongItem,
    playerViewModel: PlayerViewModel,
    streamViewModel: StreamViewModel,
    onlineLibraryViewModel: OnlineLibraryViewModel? = null,
    onNavigateToArtist: ((String) -> Unit)? = null,
    onNavigateToAlbum: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    StreamSongContextSheet(
        videoId = song.id,
        title = song.title,
        artist = song.artists.joinToString(", ") { it.name },
        artistBrowseId = song.artists.firstOrNull { !it.id.isNullOrBlank() }?.id,
        albumName = song.album?.name,
        albumBrowseId = song.album?.id?.takeIf { it.isNotBlank() },
        thumbnailUrl = song.thumbnail,
        durationMs = (song.duration?.toLong() ?: 0L) * 1000L,
        playerViewModel = playerViewModel,
        streamViewModel = streamViewModel,
        onlineLibraryViewModel = onlineLibraryViewModel,
        onNavigateToArtist = onNavigateToArtist,
        onNavigateToAlbum = onNavigateToAlbum,
        onDismiss = onDismiss
    )
}
