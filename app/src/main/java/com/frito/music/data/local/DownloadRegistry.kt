package com.frito.music.data.local

import android.content.Context
import com.frito.music.downloader.StorageUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Registro central en Room + verificación en disco para deduplicación real de descargas.
 * Evita volver a descargar la misma canción cuando el usuario descarga 2 playlists o álbumes
 * que comparten pistas.
 */
object DownloadRegistry {

    fun normalizeTrackKey(artist: String, title: String): String {
        val cleanArtist = StorageUtils.sanitizeFilename(artist).lowercase(Locale.ROOT).trim()
        val cleanTitle = StorageUtils.sanitizeFilename(title).lowercase(Locale.ROOT).trim()
        return "$cleanArtist|$cleanTitle"
    }

    suspend fun findExistingDownload(
        context: Context,
        videoId: String?,
        artist: String,
        title: String
    ): DownloadedTrackEntity? = withContext(Dispatchers.IO) {
        val dao = FritoDatabase.getInstance(context).downloadedTrackDao()

        if (!videoId.isNullOrBlank()) {
            val byId = dao.findByVideoId(videoId)
            if (byId != null) {
                if (isStoredPathValid(byId.filePath)) return@withContext byId
                // El usuario borró el archivo manualmente: limpiar registro obsoleto
                dao.deleteByVideoId(videoId)
            }
        }

        val normKey = normalizeTrackKey(artist, title)
        val byKey = dao.findByNormalizedKey(normKey)
        if (byKey != null) {
            if (isStoredPathValid(byKey.filePath)) return@withContext byKey
            dao.deleteByVideoId(byKey.videoId)
        }

        null
    }

    suspend fun recordDownload(
        context: Context,
        videoId: String,
        filePath: String,
        title: String,
        artist: String,
        album: String?,
        quality: String
    ) = withContext(Dispatchers.IO) {
        val keyId = videoId.ifBlank { normalizeTrackKey(artist, title) }
        val dao = FritoDatabase.getInstance(context).downloadedTrackDao()
        dao.upsert(
            DownloadedTrackEntity(
                videoId = keyId,
                filePath = filePath,
                title = title,
                artist = artist,
                album = album?.takeIf { it.isNotBlank() },
                normalizedKey = normalizeTrackKey(artist, title),
                quality = quality,
                downloadedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun getAllValidDownloadedVideoIds(context: Context): Set<String> = withContext(Dispatchers.IO) {
        val dao = FritoDatabase.getInstance(context).downloadedTrackDao()
        val all = dao.getAll()
        val valid = HashSet<String>(all.size)
        for (item in all) {
            if (isStoredPathValid(item.filePath)) {
                valid.add(item.videoId)
                valid.add(item.normalizedKey)
            } else {
                dao.deleteByVideoId(item.videoId)
            }
        }
        valid
    }

    private fun isStoredPathValid(path: String): Boolean {
        if (path.isBlank()) return false
        if (path.startsWith("content://")) return true
        val file = File(path)
        return file.exists() && file.length() > 0L
    }
}
