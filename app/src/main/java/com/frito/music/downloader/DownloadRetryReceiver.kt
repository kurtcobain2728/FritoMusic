package com.frito.music.downloader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Receiver para el botón "Reintentar fallidos" en las notificaciones de error de descarga
 * y utilidad compartida con DownloadsManagerScreen.
 */
class DownloadRetryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_RETRY_FAILED) return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val count = DownloadRetryHelper.retryAllFailedSync(context.applicationContext)
                withContext(Dispatchers.Main) {
                    val msg = if (count > 0) {
                        "Reintentando $count descarga(s) fallida(s) en cola secuencial"
                    } else {
                        "No hay descargas fallidas para reintentar"
                    }
                    Toast.makeText(context.applicationContext, msg, Toast.LENGTH_SHORT).show()
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_RETRY_FAILED = "com.frito.music.ACTION_RETRY_FAILED_DOWNLOADS"
    }
}

object DownloadRetryHelper {

    fun retrySingleWorkInfo(context: Context, workInfo: WorkInfo): Boolean {
        val out = workInfo.outputData
        val videoId = out.getString(OnlineMusicDownloadWorker.KEY_VIDEO_ID).orEmpty()
        val title = out.getString(OnlineMusicDownloadWorker.KEY_TITLE)
            ?: out.getString("trackName")
            ?: workInfo.tags.firstOrNull { it.startsWith("track_label:") }?.removePrefix("track_label:")
            ?: return false
        val artist = out.getString(OnlineMusicDownloadWorker.KEY_ARTIST)
            ?: out.getString("artistName")
            ?: "Artista desconocido"
        val quality = out.getString(OnlineMusicDownloadWorker.KEY_QUALITY) ?: "normal"
        val albumArt = out.getString(OnlineMusicDownloadWorker.KEY_ALBUM_ART_URL).orEmpty()
        val albumName = out.getString(OnlineMusicDownloadWorker.KEY_ALBUM_NAME).orEmpty()
        val trackNum = out.getInt(OnlineMusicDownloadWorker.KEY_TRACK_NUMBER, 0)
        val totalTracks = out.getInt(OnlineMusicDownloadWorker.KEY_TOTAL_TRACKS, 0)
        val localPlaylistId = out.getString(OnlineMusicDownloadWorker.KEY_LOCAL_PLAYLIST_ID).orEmpty()

        val req = buildRetryRequest(
            videoId = videoId,
            title = title,
            artist = artist,
            quality = quality,
            albumArtUrl = albumArt,
            albumName = albumName,
            trackNum = trackNum,
            totalTracks = totalTracks,
            localPlaylistId = localPlaylistId,
            orderIndex = if (trackNum > 0) trackNum else 1
        )
        WorkManager.getInstance(context).beginUniqueWork(
            "album_download_queue",
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            req
        ).enqueue()
        return true
    }

    fun retryAllFailedSync(context: Context): Int {
        val wm = WorkManager.getInstance(context)
        val infos = runCatching { wm.getWorkInfosByTag("download").get() }.getOrDefault(emptyList())
        val failedInfos = infos.filter {
            it.state == WorkInfo.State.FAILED || it.outputData.getBoolean("failed", false)
        }.sortedBy { info ->
            info.tags.firstOrNull { it.startsWith("track_order:") }
                ?.removePrefix("track_order:")
                ?.toIntOrNull() ?: Int.MAX_VALUE
        }
        if (failedInfos.isEmpty()) return 0

        val seenKeys = HashSet<String>()
        val requests = failedInfos.mapIndexedNotNull { idx, info ->
            val out = info.outputData
            val videoId = out.getString(OnlineMusicDownloadWorker.KEY_VIDEO_ID).orEmpty()
            val title = out.getString(OnlineMusicDownloadWorker.KEY_TITLE)
                ?: out.getString("trackName")
                ?: info.tags.firstOrNull { it.startsWith("track_label:") }?.removePrefix("track_label:")
                ?: return@mapIndexedNotNull null
            val artist = out.getString(OnlineMusicDownloadWorker.KEY_ARTIST)
                ?: out.getString("artistName")
                ?: "Artista desconocido"
            val dedupKey = videoId.ifBlank { "$artist|$title" }
            if (!seenKeys.add(dedupKey)) return@mapIndexedNotNull null

            val quality = out.getString(OnlineMusicDownloadWorker.KEY_QUALITY) ?: "normal"
            val albumArt = out.getString(OnlineMusicDownloadWorker.KEY_ALBUM_ART_URL).orEmpty()
            val albumName = out.getString(OnlineMusicDownloadWorker.KEY_ALBUM_NAME).orEmpty()
            val trackNum = out.getInt(OnlineMusicDownloadWorker.KEY_TRACK_NUMBER, idx + 1)
            val totalTracks = out.getInt(OnlineMusicDownloadWorker.KEY_TOTAL_TRACKS, failedInfos.size)
            val localPlaylistId = out.getString(OnlineMusicDownloadWorker.KEY_LOCAL_PLAYLIST_ID).orEmpty()

            buildRetryRequest(
                videoId = videoId,
                title = title,
                artist = artist,
                quality = quality,
                albumArtUrl = albumArt,
                albumName = albumName,
                trackNum = trackNum,
                totalTracks = totalTracks,
                localPlaylistId = localPlaylistId,
                orderIndex = idx + 1
            )
        }
        if (requests.isEmpty()) return 0

        // Limpiar trabajos terminados antes de reencolar los fallidos para que el historial se vea limpio
        wm.pruneWork()
        var continuation = wm.beginUniqueWork(
            "album_download_queue",
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            requests.first()
        )
        for (i in 1 until requests.size) {
            continuation = continuation.then(requests[i])
        }
        continuation.enqueue()
        return requests.size
    }

    private fun buildRetryRequest(
        videoId: String,
        title: String,
        artist: String,
        quality: String,
        albumArtUrl: String,
        albumName: String,
        trackNum: Int,
        totalTracks: Int,
        localPlaylistId: String,
        orderIndex: Int
    ) = OneTimeWorkRequestBuilder<OnlineMusicDownloadWorker>()
        .addTag("download")
        .addTag("album_download")
        .apply { if (videoId.isNotBlank()) addTag("videoId:$videoId") }
        .addTag("track_order:${orderIndex.toString().padStart(4, '0')}")
        .addTag("track_label:${trackNum.toString().padStart(2, '0')} - ${title.take(60)}")
        .setInputData(
            workDataOf(
                OnlineMusicDownloadWorker.KEY_VIDEO_ID to videoId,
                OnlineMusicDownloadWorker.KEY_TITLE to title,
                OnlineMusicDownloadWorker.KEY_ARTIST to artist,
                OnlineMusicDownloadWorker.KEY_QUALITY to quality,
                OnlineMusicDownloadWorker.KEY_ALBUM_ART_URL to albumArtUrl,
                OnlineMusicDownloadWorker.KEY_ALBUM_NAME to albumName,
                OnlineMusicDownloadWorker.KEY_TRACK_NUMBER to trackNum,
                OnlineMusicDownloadWorker.KEY_TOTAL_TRACKS to totalTracks,
                OnlineMusicDownloadWorker.KEY_CONTINUE_ON_ERROR to true,
                OnlineMusicDownloadWorker.KEY_LOCAL_PLAYLIST_ID to localPlaylistId
            )
        )
        .build()
}
