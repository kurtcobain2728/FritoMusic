package com.frito.music.ui.components

import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.frito.music.downloader.OnlineMusicDownloadWorker
import com.frito.music.downloader.OnlineQuality
import com.music.innertube.models.SongItem

@Composable
fun AlbumDownloadQualityBottomSheet(
    albumTitle: String,
    artistName: String,
    albumArtUrl: String? = null,
    songs: List<SongItem>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    fun startAlbumDownload(quality: OnlineQuality) {
        if (songs.isEmpty()) {
            Toast.makeText(context, "El álbum no contiene canciones para descargar", Toast.LENGTH_SHORT).show()
            onDismiss()
            return
        }

        val workRequests = songs.mapIndexed { index, song ->
            val trackNum = index + 1
            val songArtist = song.artists.firstOrNull()?.name?.ifBlank { artistName } ?: artistName
            val songThumbnail = song.thumbnail.ifBlank { albumArtUrl ?: "" }
            val paddedOrder = trackNum.toString().padStart(4, '0')
            val shortTrackTitle = song.title.take(60)
            val trackLabel = "${trackNum.toString().padStart(2, '0')} - $shortTrackTitle"

            OneTimeWorkRequestBuilder<OnlineMusicDownloadWorker>()
                .addTag("download")
                .addTag("album_download")
                .addTag("track_order:$paddedOrder")
                .addTag("track_label:$trackLabel")
                .setInputData(
                    workDataOf(
                        OnlineMusicDownloadWorker.KEY_VIDEO_ID to song.id,
                        OnlineMusicDownloadWorker.KEY_TITLE to song.title,
                        OnlineMusicDownloadWorker.KEY_ARTIST to songArtist,
                        OnlineMusicDownloadWorker.KEY_QUALITY to quality.id,
                        OnlineMusicDownloadWorker.KEY_ALBUM_ART_URL to songThumbnail,
                        OnlineMusicDownloadWorker.KEY_ALBUM_NAME to albumTitle,
                        OnlineMusicDownloadWorker.KEY_TRACK_NUMBER to trackNum,
                        OnlineMusicDownloadWorker.KEY_TOTAL_TRACKS to songs.size,
                        OnlineMusicDownloadWorker.KEY_CONTINUE_ON_ERROR to true,
                        // Claves de respaldo para compatibilidad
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
                        "albumName" to albumTitle,
                        "album" to albumTitle,
                        "trackNumber" to trackNum,
                        "totalTracks" to songs.size
                    )
                )
                .build()
        }

        // Encadenar pista por pista en orden estricto para evitar saturación y errores por descargas simultáneas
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

        Toast.makeText(
            context,
            "En cola secuencial: $albumTitle (${songs.size} canciones en ${quality.badge})",
            Toast.LENGTH_LONG
        ).show()
        onDismiss()
    }

    DownloadQualitySheetContent(
        headerIcon = Icons.Rounded.Album,
        headerEyebrow = "DESCARGAR ÁLBUM COMPLETO",
        headerTitle = albumTitle,
        headerSubtitle = "$artistName • ${songs.size} canciones",
        destinationText = "Se guardará en: Almacenamiento Principal / FritoMusic / $artistName / $albumTitle /",
        extraFooterNote = "Orden de pistas: 01, 02, 03... indexado automáticamente en Inicio",
        permissionMessage = "Para guardar y organizar el álbum directamente en la carpeta FritoMusic / $artistName / $albumTitle de tu almacenamiento principal, se requiere conceder acceso al almacenamiento.",
        onDismiss = onDismiss,
        onStartDownload = ::startAlbumDownload
    )
}
