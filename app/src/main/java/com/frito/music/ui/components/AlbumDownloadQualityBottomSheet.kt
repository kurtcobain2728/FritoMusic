package com.frito.music.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.frito.music.data.local.DownloadRegistry
import com.frito.music.data.repository.PlaylistRepository
import com.frito.music.downloader.OnlineMusicDownloadWorker
import com.frito.music.downloader.OnlineQuality
import com.frito.music.ui.theme.LocalAppColors
import com.music.innertube.models.SongItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AlbumDownloadQualityBottomSheet(
    albumTitle: String,
    artistName: String,
    albumArtUrl: String? = null,
    songs: List<SongItem>,
    onDismiss: () -> Unit
) {
    CollectionDownloadQualityBottomSheet(
        collectionTitle = albumTitle,
        subtitleOwner = artistName,
        coverUrl = albumArtUrl,
        songs = songs,
        isPlaylist = false,
        onDismiss = onDismiss
    )
}

/**
 * Hoja reutilizable para descargar álbumes completos, playlists propias/migradas o Me Gusta
 * en cola secuencial 1-a-1 con:
 * - Deduplicación inteligente en Room + WorkManager (nunca descarga 2 veces la misma canción)
 * - Creación opcional de playlist local offline enlazando automáticamente las ya descargadas.
 */
@Composable
fun CollectionDownloadQualityBottomSheet(
    collectionTitle: String,
    subtitleOwner: String,
    coverUrl: String? = null,
    songs: List<SongItem>,
    isPlaylist: Boolean = true,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    val scope = rememberCoroutineScope()

    var createOfflinePlaylist by remember { mutableStateOf(isPlaylist) }
    var alreadyDownloadedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var activeQueuedVideoIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isScanningExisting by remember { mutableStateOf(true) }

    LaunchedEffect(songs) {
        isScanningExisting = true
        val (downloaded, queued) = withContext(Dispatchers.IO) {
            val reg = DownloadRegistry.getAllValidDownloadedVideoIds(context)
            val active = runCatching {
                WorkManager.getInstance(context).getWorkInfosByTag("download").get()
                    .filter {
                        it.state == WorkInfo.State.RUNNING ||
                            it.state == WorkInfo.State.ENQUEUED ||
                            it.state == WorkInfo.State.BLOCKED
                    }
                    .flatMap { it.tags }
                    .filter { it.startsWith("videoId:") }
                    .map { it.removePrefix("videoId:") }
                    .toSet()
            }.getOrDefault(emptySet())
            reg to active
        }
        alreadyDownloadedKeys = downloaded
        activeQueuedVideoIds = queued
        isScanningExisting = false
    }

    val dedupSummary = remember(songs, alreadyDownloadedKeys, activeQueuedVideoIds, subtitleOwner) {
        var alreadyCount = 0
        val pending = mutableListOf<Pair<Int, SongItem>>()
        val seenInBatch = HashSet<String>()
        songs.forEachIndexed { idx, song ->
            val songArtist = song.artists.firstOrNull()?.name?.ifBlank { subtitleOwner } ?: subtitleOwner
            val normKey = DownloadRegistry.normalizeTrackKey(songArtist, song.title)
            val batchKey = song.id.ifBlank { normKey }
            if (!seenInBatch.add(batchKey)) return@forEachIndexed
            val exists = alreadyDownloadedKeys.contains(song.id) ||
                alreadyDownloadedKeys.contains(normKey) ||
                activeQueuedVideoIds.contains(song.id)
            if (exists) alreadyCount++ else pending.add((idx + 1) to song)
        }
        pending to alreadyCount
    }

    val pendingSongs = dedupSummary.first
    val alreadyDownloadedCount = dedupSummary.second

    fun startCollectionDownload(quality: OnlineQuality) {
        if (songs.isEmpty()) {
            Toast.makeText(context, "No hay canciones para descargar", Toast.LENGTH_SHORT).show()
            onDismiss()
            return
        }

        scope.launch {
            var targetLocalPlaylistId = ""
            if (isPlaylist && createOfflinePlaylist) {
                val repo = PlaylistRepository(context)
                val localPl = repo.getOrCreatePlaylistByName(collectionTitle)
                targetLocalPlaylistId = localPl.id
                // Enlazar inmediatamente las pistas ya descargadas en disco a la playlist offline
                val existingPaths = withContext(Dispatchers.IO) {
                    songs.mapNotNull { s ->
                        val artist = s.artists.firstOrNull()?.name?.ifBlank { subtitleOwner } ?: subtitleOwner
                        DownloadRegistry.findExistingDownload(context, s.id, artist, s.title)?.filePath
                    }
                }
                if (existingPaths.isNotEmpty()) {
                    repo.addMultipleToPlaylist(targetLocalPlaylistId, existingPaths)
                }
            }

            if (pendingSongs.isEmpty()) {
                val msg = if (targetLocalPlaylistId.isNotBlank()) {
                    "Todas las canciones ya estaban descargadas • Enlazadas a tu playlist offline"
                } else {
                    "Todas las canciones de esta lista ya están descargadas"
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                onDismiss()
                return@launch
            }

            val workRequests = pendingSongs.mapIndexed { queuePos, (originalTrackNum, song) ->
                val songArtist = song.artists.firstOrNull()?.name?.ifBlank { subtitleOwner } ?: subtitleOwner
                val songThumbnail = song.thumbnail.ifBlank { coverUrl ?: "" }
                val paddedOrder = (queuePos + 1).toString().padStart(4, '0')
                val shortTrackTitle = song.title.take(60)
                val trackLabel = "${originalTrackNum.toString().padStart(2, '0')} - $shortTrackTitle"

                OneTimeWorkRequestBuilder<OnlineMusicDownloadWorker>()
                    .addTag("download")
                    .addTag("album_download")
                    .apply { if (song.id.isNotBlank()) addTag("videoId:${song.id}") }
                    .addTag("collection:${collectionTitle.take(40)}")
                    .addTag("track_order:$paddedOrder")
                    .addTag("track_label:$trackLabel")
                    .setInputData(
                        workDataOf(
                            OnlineMusicDownloadWorker.KEY_VIDEO_ID to song.id,
                            OnlineMusicDownloadWorker.KEY_TITLE to song.title,
                            OnlineMusicDownloadWorker.KEY_ARTIST to songArtist,
                            OnlineMusicDownloadWorker.KEY_QUALITY to quality.id,
                            OnlineMusicDownloadWorker.KEY_ALBUM_ART_URL to songThumbnail,
                            OnlineMusicDownloadWorker.KEY_ALBUM_NAME to collectionTitle,
                            OnlineMusicDownloadWorker.KEY_TRACK_NUMBER to originalTrackNum,
                            OnlineMusicDownloadWorker.KEY_TOTAL_TRACKS to songs.size,
                            OnlineMusicDownloadWorker.KEY_CONTINUE_ON_ERROR to true,
                            OnlineMusicDownloadWorker.KEY_LOCAL_PLAYLIST_ID to targetLocalPlaylistId,
                            "video_id" to song.id,
                            "trackId" to song.id,
                            "videoId" to song.id,
                            "title" to song.title,
                            "trackName" to song.title,
                            "artist" to songArtist,
                            "artistName" to songArtist,
                            "quality" to quality.id,
                            "albumArtUrl" to songThumbnail,
                            "thumbnailUrl" to songThumbnail,
                            "albumName" to collectionTitle,
                            "album" to collectionTitle,
                            "trackNumber" to originalTrackNum,
                            "totalTracks" to songs.size
                        )
                    )
                    .build()
            }

            val workManager = WorkManager.getInstance(context)
            var continuation = workManager.beginUniqueWork(
                "album_download_queue",
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                workRequests.first()
            )
            for (i in 1 until workRequests.size) {
                continuation = continuation.then(workRequests[i])
            }
            continuation.enqueue()

            val skippedNote = if (alreadyDownloadedCount > 0) " ($alreadyDownloadedCount ya descargadas omitidas)" else ""
            Toast.makeText(
                context,
                "En cola secuencial: ${pendingSongs.size} nuevas de $collectionTitle$skippedNote",
                Toast.LENGTH_LONG
            ).show()
            onDismiss()
        }
    }

    val headerIcon: ImageVector = if (isPlaylist) Icons.AutoMirrored.Rounded.QueueMusic else Icons.Rounded.Album
    val headerEyebrow = if (isPlaylist) "DESCARGAR PLAYLIST COMPLETA" else "DESCARGAR ÁLBUM COMPLETO"
    val extraSummary = if (isScanningExisting) {
        "Verificando canciones ya descargadas..."
    } else if (alreadyDownloadedCount > 0) {
        "${pendingSongs.size} nuevas por descargar • $alreadyDownloadedCount ya descargadas (se omitirán)"
    } else {
        "Cola secuencial 1 a 1 • Si una falla, continúa con las demás automáticamente"
    }

    DownloadQualitySheetContent(
        headerIcon = headerIcon,
        headerEyebrow = headerEyebrow,
        headerTitle = collectionTitle,
        headerSubtitle = "$subtitleOwner • ${songs.size} canciones",
        destinationText = "Se guardará en: Almacenamiento Principal / FritoMusic / ${if (isPlaylist) collectionTitle else "$subtitleOwner / $collectionTitle"} /",
        extraFooterNote = extraSummary,
        permissionMessage = "Para guardar y organizar tu música directamente en FritoMusic se requiere acceso al almacenamiento.",
        onDismiss = onDismiss,
        onStartDownload = ::startCollectionDownload
    )
}
