package com.frito.music.downloader

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.frito.music.MainActivity
import com.frito.music.data.network.yt.PlaybackHttpClient
import com.frito.music.data.network.yt.StreamClientUtils
import com.frito.music.data.network.yt.YouTubeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.UUID

class OnlineMusicDownloadWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    private val notificationManager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    companion object {
        const val KEY_VIDEO_ID = "video_id"
        const val KEY_TITLE = "title"
        const val KEY_ARTIST = "artist"
        const val KEY_QUALITY = "quality"
        const val KEY_ALBUM_ART_URL = "album_art_url"
        const val KEY_ALBUM_NAME = "album_name"
        const val KEY_TRACK_NUMBER = "track_number"
        const val KEY_TOTAL_TRACKS = "total_tracks"
        const val KEY_CONTINUE_ON_ERROR = "continue_on_error"
        const val KEY_LOCAL_PLAYLIST_ID = "local_playlist_id"

        const val CHANNEL_ID = "frito_music_downloads"
        const val CHANNEL_ID_COMPLETE = "frito_music_downloads_complete"
        private const val TAG = "OnlineMusicDownloadWorker"

        const val PROGRESS = "progress"
        const val SPEED = "speed"
        const val DOWNLOADED_MB = "downloaded_mb"
        const val TOTAL_MB = "total_mb"
        const val TRACK_NAME = "track_name"
        const val ARTIST_NAME = "artist_name"

        fun createNotificationChannels(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

                val progressChannel = NotificationChannel(
                    CHANNEL_ID,
                    "Descargas en Progreso",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Muestra el progreso y velocidad de descarga en tiempo real"
                    setShowBadge(false)
                }

                val completeChannel = NotificationChannel(
                    CHANNEL_ID_COMPLETE,
                    "Descargas Completadas",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Avisa cuando una canción termina de descargarse"
                    setShowBadge(true)
                }

                notificationManager.createNotificationChannel(progressChannel)
                notificationManager.createNotificationChannel(completeChannel)
            }
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val videoId = inputData.getString(KEY_VIDEO_ID)
            ?: inputData.getString("trackId")
            ?: inputData.getString("videoId")
            ?: ""

        val trackName = inputData.getString(KEY_TITLE)
            ?: inputData.getString("trackName")
            ?: inputData.getString("title")
            ?: "Descargando canción"

        val artistName = inputData.getString(KEY_ARTIST)
            ?: inputData.getString("artistName")
            ?: inputData.getString("artist")
            ?: ""

        val trackNumber = inputData.getInt(KEY_TRACK_NUMBER, 0).let { if (it > 0) it else null }
            ?: inputData.getInt("trackNumber", 0).let { if (it > 0) it else null }
        val totalTracks = inputData.getInt(KEY_TOTAL_TRACKS, 0).let { if (it > 0) it else null }
            ?: inputData.getInt("totalTracks", 0).let { if (it > 0) it else null }

        val notificationId = safeNotificationId(videoId.ifEmpty { trackName })
        return createForegroundInfo(notificationId, trackName, artistName, trackNumber, totalTracks)
    }

    private fun safeNotificationId(key: String): Int = (key.hashCode() and 0x7FFFFFFF) + 1000

    private fun inferExtensionFromUrl(url: String, defaultExt: String = "webm"): String {
        val lower = url.lowercase(Locale.US)
        return when {
            lower.contains("audio/mp4") || lower.contains("audio%2fmp4") ||
                lower.contains("itag=140") || lower.contains("itag=141") || lower.contains("itag=139") -> "m4a"
            lower.contains("audio/webm") || lower.contains("audio%2fwebm") ||
                lower.contains("itag=251") || lower.contains("itag=250") || lower.contains("itag=249") -> "webm"
            else -> defaultExt
        }
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val videoId = inputData.getString(KEY_VIDEO_ID)
            ?: inputData.getString("trackId")
            ?: inputData.getString("videoId")
            ?: ""

        val trackName = inputData.getString(KEY_TITLE)
            ?: inputData.getString("trackName")
            ?: inputData.getString("title")
            ?: "Canción desconocida"

        val artistName = inputData.getString(KEY_ARTIST)
            ?: inputData.getString("artistName")
            ?: inputData.getString("artist")
            ?: "Artista desconocido"

        val albumArtUrl = inputData.getString(KEY_ALBUM_ART_URL)
            ?: inputData.getString("albumArtUrl")
            ?: inputData.getString("thumbnailUrl")
            ?: inputData.getString("image")
            ?: ""

        val albumName = inputData.getString(KEY_ALBUM_NAME)
            ?: inputData.getString("albumName")
            ?: inputData.getString("album")
            ?: ""

        val trackNumber = inputData.getInt(KEY_TRACK_NUMBER, 0).let { if (it > 0) it else null }
            ?: inputData.getInt("trackNumber", 0).let { if (it > 0) it else null }

        val totalTracks = inputData.getInt(KEY_TOTAL_TRACKS, 0).let { if (it > 0) it else null }
            ?: inputData.getInt("totalTracks", 0).let { if (it > 0) it else null }

        val qualityStr = inputData.getString(KEY_QUALITY)
            ?: inputData.getString("quality")
            ?: "normal"
        val continueOnError = inputData.getBoolean(KEY_CONTINUE_ON_ERROR, false)
        val localPlaylistId = inputData.getString(KEY_LOCAL_PLAYLIST_ID).orEmpty()

        val quality = when (qualityStr.lowercase()) {
            "flac", "high", "lossless" -> OnlineQuality.HIGH
            "320kbps", "medium", "saavn" -> OnlineQuality.MEDIUM
            else -> OnlineQuality.NORMAL
        }

        fun buildFailureData(errMsg: String) = workDataOf(
            "error" to errMsg,
            "failed" to true,
            "trackName" to trackName,
            "artistName" to artistName,
            KEY_VIDEO_ID to videoId,
            KEY_TITLE to trackName,
            KEY_ARTIST to artistName,
            KEY_QUALITY to qualityStr,
            KEY_ALBUM_ART_URL to albumArtUrl,
            KEY_ALBUM_NAME to albumName,
            KEY_TRACK_NUMBER to (trackNumber ?: 0),
            KEY_TOTAL_TRACKS to (totalTracks ?: 0),
            KEY_LOCAL_PLAYLIST_ID to localPlaylistId
        )

        // Deduplicación real: si la canción ya existe localmente en Room + disco, no volver a descargarla
        val existingDownload = com.frito.music.data.local.DownloadRegistry.findExistingDownload(
            context = applicationContext,
            videoId = videoId.takeIf { it.isNotBlank() },
            artist = artistName,
            title = trackName
        )
        if (existingDownload != null) {
            if (localPlaylistId.isNotBlank()) {
                runCatching {
                    val dao = com.frito.music.data.local.FritoDatabase.getInstance(applicationContext).localPlaylistDao()
                    val nextPos = dao.getMaxPosition(localPlaylistId) + 1
                    dao.insertTrack(
                        com.frito.music.data.local.LocalPlaylistTrackEntity(
                            playlistId = localPlaylistId,
                            audioPath = existingDownload.filePath,
                            position = nextPos
                        )
                    )
                }
            }
            Log.i(TAG, "Omitida descarga duplicada para '$trackName' (ya existe en ${existingDownload.filePath})")
            return@withContext Result.success(
                workDataOf(
                    "uri" to existingDownload.filePath,
                    "trackName" to trackName,
                    "artistName" to artistName,
                    "skipped_duplicate" to true
                )
            )
        }

        createNotificationChannels(applicationContext)
        val notificationId = safeNotificationId(videoId.ifEmpty { trackName })
        val completionNotificationId = notificationId + 100000

        runCatching {
            setForeground(createForegroundInfo(notificationId, trackName, artistName, trackNumber, totalTracks))
        }.onFailure {
            Log.w(TAG, "No se pudo establecer foreground info: ${it.message}")
        }

        // Informar nombre y estado inicial para el Gestor de Descargas inmediatamente
        setProgress(
            workDataOf(
                PROGRESS to 0,
                "trackName" to trackName,
                TRACK_NAME to trackName,
                ARTIST_NAME to artistName,
                SPEED to "Iniciando...",
                DOWNLOADED_MB to 0f,
                TOTAL_MB to 0f
            )
        )

        val tempDir = File(applicationContext.cacheDir, "online_downloads").apply { mkdirs() }
        val tempFile = File(tempDir, "temp_${UUID.randomUUID()}.tmp")

        try {
            val resolvingText = if (trackNumber != null && totalTracks != null && totalTracks > 1) {
                "Pista $trackNumber de $totalTracks • Resolviendo calidad..."
            } else {
                "Resolviendo mejor calidad..."
            }
            updateNotification(notificationId, trackName, 0, 100, resolvingText, "", artistName, trackNumber, totalTracks)

            val resolvedResult = OnlineQualityResolver.resolve(
                context = applicationContext,
                videoId = videoId,
                title = trackName,
                artist = artistName,
                requestedQuality = quality
            )

            if (resolvedResult.isFailure) {
                val err = resolvedResult.exceptionOrNull()?.message ?: "No se pudo obtener enlace de descarga"
                Log.e(TAG, "Fallo al resolver track: $err")
                showErrorNotification(completionNotificationId, trackName, artistName, err)
                val failureData = buildFailureData(err)
                return@withContext if (continueOnError) Result.success(failureData) else Result.failure(failureData)
            }

            val resolved = resolvedResult.getOrThrow()
            var finalExtension = resolved.extension

            var downloadUrl = resolved.streamUrl
            val streamHost = downloadUrl.toHttpUrlOrNull()?.host
            val isYouTubeHost = streamHost != null && StreamClientUtils.isYouTubeMediaHost(streamHost)

            // Si es un host de YouTube, limpiar cualquier parámetro 'range' preexistente en la URL para evitar conflicto con la cabecera Range
            if (isYouTubeHost) {
                downloadUrl = downloadUrl.toHttpUrlOrNull()?.newBuilder()?.removeAllQueryParameters("range")?.build()?.toString() ?: downloadUrl
            }

            suspend fun copyStreamWithProgress(
                stream: InputStream,
                output: OutputStream,
                initialDownloaded: Long,
                expectedTotalBytes: Long,
                progressState: LongArray
            ): Long {
                // progressState[0] = totalDownloaded, progressState[1] = lastUpdateMs, progressState[2] = lastBytes
                progressState[0] = initialDownloaded
                val totalMb = if (expectedTotalBytes > 0) expectedTotalBytes / (1024f * 1024f) else 0f
                val buffer = ByteArray(8192)
                var read: Int
                while (stream.read(buffer).also { read = it } != -1) {
                    if (!coroutineContext.isActive || isStopped) {
                        throw CancellationException("Descarga cancelada")
                    }
                    output.write(buffer, 0, read)
                    progressState[0] += read

                    val now = System.currentTimeMillis()
                    if (now - progressState[1] > 700L) {
                        val elapsedSec = (now - progressState[1]) / 1000f
                        val deltaBytes = progressState[0] - progressState[2]
                        val speedKbps = if (elapsedSec > 0f) (deltaBytes / 1024f) / elapsedSec else 0f
                        val speedText = if (speedKbps > 1024f) {
                            String.format(Locale.US, "%.1f MB/s", speedKbps / 1024f)
                        } else {
                            String.format(Locale.US, "%.0f KB/s", speedKbps)
                        }
                        val downloadedMb = progressState[0] / (1024f * 1024f)
                        val percent = if (expectedTotalBytes > 0) {
                            ((progressState[0] * 100) / expectedTotalBytes).toInt().coerceIn(0, 99)
                        } else 0

                        progressState[1] = now
                        progressState[2] = progressState[0]

                        setProgress(
                            workDataOf(
                                PROGRESS to percent,
                                DOWNLOADED_MB to downloadedMb,
                                TOTAL_MB to totalMb,
                                SPEED to speedText,
                                "trackName" to trackName,
                                TRACK_NAME to trackName,
                                ARTIST_NAME to artistName
                            )
                        )
                        val progressText = if (totalMb > 0f) {
                            String.format(Locale.US, "%.1f / %.1f MB", downloadedMb, totalMb)
                        } else {
                            String.format(Locale.US, "%.1f MB", downloadedMb)
                        }
                        updateNotification(notificationId, trackName, percent, 100, progressText, speedText, artistName, trackNumber, totalTracks)
                    }
                }
                return progressState[0]
            }

            suspend fun downloadToFile(url: String, isYt: Boolean, file: File): Long {
                val httpUrl = url.toHttpUrlOrNull() ?: throw Exception("URL inválida")
                val clen = httpUrl.queryParameter("clen")?.toLongOrNull()?.takeIf { it > 0 } ?: -1L
                val progressState = longArrayOf(0L, System.currentTimeMillis(), 0L)

                if (isYt && clen > 0) {
                    // Descarga por fragmentos (chunks) de 1 MB para YouTube:
                    // Simula el buffer de un reproductor legítimo y evita que el CDN bloquee con HTTP 403
                    val chunkSize = 1024 * 1024L
                    var start = 0L

                    FileOutputStream(file).use { output ->
                        while (start < clen) {
                            if (!coroutineContext.isActive || isStopped) {
                                throw CancellationException("Descarga cancelada")
                            }
                            val end = minOf(start + chunkSize - 1, clen - 1)
                            val request = Request.Builder()
                                .url(url)
                                .header("Range", "bytes=$start-$end")
                                .build()

                            PlaybackHttpClient.client.newCall(request).execute().use { response ->
                                if (!response.isSuccessful) {
                                    throw Exception("HTTP ${response.code}")
                                }
                                response.body.byteStream().use { stream ->
                                    copyStreamWithProgress(stream, output, progressState[0], clen, progressState)
                                }
                            }
                            start = end + 1
                        }
                    }
                    return progressState[0]
                } else {
                    // Descarga directa continua para Saavn, Qobuz o streams sin clen
                    val requestBuilder = Request.Builder().url(url)
                    if (!isYt) {
                        requestBuilder.header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                    }
                    PlaybackHttpClient.client.newCall(requestBuilder.build()).execute().use { response ->
                        if (!response.isSuccessful) {
                            throw Exception("HTTP ${response.code}")
                        }
                        val totalBytes = response.body.contentLength()
                        FileOutputStream(file).use { output ->
                            response.body.byteStream().use { stream ->
                                copyStreamWithProgress(stream, output, 0L, totalBytes, progressState)
                            }
                        }
                    }
                    return progressState[0]
                }
            }

            var downloadSuccess = false
            try {
                downloadToFile(downloadUrl, isYouTubeHost, tempFile)
                downloadSuccess = true
            } catch (e: Exception) {
                if (e is CancellationException || isStopped) throw e
                Log.w(TAG, "Descarga inicial falló: ${e.message}. Probando fallback...")
                tempFile.delete()

                // Fallback 1: Si es YouTube o falló la URL inicial, probar con NewPipe directo (URL limpia)
                if (videoId.isNotBlank()) {
                    val newPipeUrl = YouTubeRepository.getStreamUrlNewPipeFirst(videoId).getOrNull()
                    if (!newPipeUrl.isNullOrEmpty()) {
                        try {
                            val isYtFallback = StreamClientUtils.isYouTubeMediaHost(newPipeUrl.toHttpUrlOrNull()?.host.orEmpty())
                            val cleanFallback = newPipeUrl.toHttpUrlOrNull()?.newBuilder()?.removeAllQueryParameters("range")?.build()?.toString() ?: newPipeUrl
                            downloadToFile(cleanFallback, isYtFallback, tempFile)
                            finalExtension = inferExtensionFromUrl(cleanFallback, finalExtension)
                            downloadSuccess = true
                        } catch (e2: Exception) {
                            if (e2 is CancellationException || isStopped) throw e2
                            Log.w(TAG, "Fallback NewPipe falló: ${e2.message}")
                            tempFile.delete()
                        }
                    }
                }

                // Fallback 2: Saavn 320 kbps oficial si todavía no se pudo descargar
                if (!downloadSuccess && trackName.isNotBlank() && artistName.isNotBlank()) {
                    val saavn = OnlineQualityResolver.tryResolveSaavn(trackName, artistName)
                    if (saavn != null && saavn.streamUrl.isNotBlank()) {
                        try {
                            downloadToFile(saavn.streamUrl, false, tempFile)
                            finalExtension = saavn.extension
                            downloadSuccess = true
                        } catch (e3: Exception) {
                            if (e3 is CancellationException || isStopped) throw e3
                            Log.w(TAG, "Fallback Saavn falló: ${e3.message}")
                            tempFile.delete()
                        }
                    }
                }

                if (!downloadSuccess) {
                    val msg = "Error en la descarga: ${e.message ?: "403"}"
                    showErrorNotification(completionNotificationId, trackName, artistName, msg)
                    val failureData = buildFailureData(msg)
                    return@withContext if (continueOnError) Result.success(failureData) else Result.failure(failureData)
                }
            }

            if (!tempFile.exists() || tempFile.length() == 0L) {
                tempFile.delete()
                val msg = "Archivo descargado vacío"
                showErrorNotification(completionNotificationId, trackName, artistName, msg)
                val failureData = buildFailureData(msg)
                return@withContext if (continueOnError) Result.success(failureData) else Result.failure(failureData)
            }

            // Mover al destino final (directo con fallback a MediaStore Scoped Storage)
            val destinationFile = StorageUtils.createDirectAudioFile(
                artistName = artistName,
                trackName = trackName,
                extension = finalExtension,
                albumName = albumName.ifEmpty { null },
                trackNumber = trackNumber,
                context = applicationContext
            )
            val savedDirect = runCatching {
                tempFile.copyTo(destinationFile, overwrite = true)
                true
            }.getOrElse { ex ->
                Log.w(TAG, "Escritura directa falló (${ex.message}); usando MediaStore fallback")
                false
            }
            var finalSavedUriString = destinationFile.absolutePath
            var savedFileBytes = tempFile.length()
            if (!savedDirect) {
                val streamPair = StorageUtils.createAudioFileStream(
                    context = applicationContext,
                    artistName = artistName,
                    albumName = albumName,
                    trackName = trackName,
                    extension = finalExtension
                ) ?: throw IOException("No se pudo crear archivo de salida en almacenamiento")
                val (destUri, outStream) = streamPair
                try {
                    outStream.use { output ->
                        tempFile.inputStream().use { input -> input.copyTo(output) }
                    }
                    StorageUtils.commitAudioFile(applicationContext, destUri)
                    finalSavedUriString = destUri.toString()
                } catch (ex: Exception) {
                    StorageUtils.deleteAudioFile(applicationContext, destUri)
                    throw ex
                }
            } else {
                savedFileBytes = destinationFile.length()
            }
            tempFile.delete()

            // 1. Descargar la carátula en máxima resolución HD, guardarla en carpeta e incrustar tags reales (ID3/FLAC)
            val targetCoverUrl = getHighResCoverUrl(albumArtUrl, resolved.artworkUrl, videoId)
            var downloadedCoverBytes: ByteArray? = null
            if (!targetCoverUrl.isNullOrBlank()) {
                runCatching {
                    fun fetchCoverBytes(url: String): ByteArray? {
                        val req = Request.Builder()
                            .url(url)
                            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                            .build()
                        return PlaybackHttpClient.client.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) resp.body.bytes() else null
                        }
                    }

                    val artBytes = fetchCoverBytes(targetCoverUrl)
                        ?: if (targetCoverUrl.contains("maxresdefault.jpg")) {
                            fetchCoverBytes(targetCoverUrl.replace("maxresdefault.jpg", "hqdefault.jpg"))
                        } else null

                    if (artBytes != null && artBytes.isNotEmpty()) {
                        downloadedCoverBytes = artBytes
                        if (savedDirect) {
                            val coverName = if (albumName.isNotBlank()) "cover.jpg" else "${destinationFile.nameWithoutExtension}.jpg"
                            val coverFile = File(destinationFile.parentFile, coverName)
                            if (!coverFile.exists()) {
                                coverFile.writeBytes(artBytes)
                                Log.d(TAG, "Carátula HD guardada: ${coverFile.absolutePath} (${artBytes.size / 1024} KB)")
                            }
                        }
                    }
                }.onFailure {
                    Log.w(TAG, "No se pudo descargar la carátula: ${it.message}")
                }
            }

            // 1.5 Incrustar metadatos reales (Título, Artista, Álbum, Track #, Carátula) en MP3 / FLAC
            if (savedDirect) {
                runCatching {
                    AudioTagWriter.writeTags(
                        file = destinationFile,
                        tags = AudioTagWriter.AudioTags(
                            title = trackName,
                            artist = artistName,
                            album = albumName.ifEmpty { artistName },
                            trackNumber = trackNumber,
                            coverBytes = downloadedCoverBytes
                        )
                    )
                }.onFailure {
                    Log.w(TAG, "Aviso al escribir tags ID3/FLAC para $trackName: ${it.message}")
                }
            }

            // 1.6 Registrar en Room (deduplicación futura) y enlazar a playlist offline si corresponde
            runCatching {
                com.frito.music.data.local.DownloadRegistry.recordDownload(
                    context = applicationContext,
                    videoId = videoId,
                    filePath = finalSavedUriString,
                    title = trackName,
                    artist = artistName,
                    album = albumName.ifEmpty { null },
                    quality = qualityStr
                )
                if (localPlaylistId.isNotBlank() && savedDirect) {
                    val dao = com.frito.music.data.local.FritoDatabase.getInstance(applicationContext).localPlaylistDao()
                    val nextPos = dao.getMaxPosition(localPlaylistId) + 1
                    dao.insertTrack(
                        com.frito.music.data.local.LocalPlaylistTrackEntity(
                            playlistId = localPlaylistId,
                            audioPath = destinationFile.absolutePath,
                            position = nextPos
                        )
                    )
                }
            }

            // 2. Descargar y guardar la letra sincronizada (.lrc) para reproducción 100% OFFLINE
            runCatching {
                val lyricsRepo = com.frito.music.data.repository.LyricsRepository(applicationContext)
                lyricsRepo.getLyrics(
                    title = trackName,
                    artist = artistName,
                    videoId = videoId.takeIf { it.isNotBlank() },
                    localFilePath = if (savedDirect) destinationFile.absolutePath else null
                )
            }.onFailure {
                Log.w(TAG, "No se pudo obtener letra para $trackName: ${it.message}")
            }

            // 3. Indexar en MediaStore con metadatos si se guardó directo
            if (savedDirect) {
                StorageUtils.scanAudioFile(
                    context = applicationContext,
                    file = destinationFile,
                    title = trackName,
                    artist = artistName,
                    album = albumName.ifEmpty { artistName },
                    trackNumber = trackNumber
                )
            }

            Log.d(TAG, "Descarga completada y guardada en: $finalSavedUriString")
            showCompletionNotification(
                completionNotificationId = completionNotificationId,
                trackName = trackName,
                artistName = artistName,
                albumName = albumName,
                trackNumber = trackNumber,
                totalTracks = totalTracks
            )
            setProgress(
                workDataOf(
                    PROGRESS to 100,
                    "trackName" to trackName,
                    TRACK_NAME to trackName,
                    ARTIST_NAME to artistName,
                    SPEED to "Completado",
                    DOWNLOADED_MB to (savedFileBytes / (1024f * 1024f)),
                    TOTAL_MB to (savedFileBytes / (1024f * 1024f))
                )
            )

            Result.success(
                workDataOf(
                    "uri" to finalSavedUriString,
                    "trackName" to trackName,
                    "artistName" to artistName
                )
            )
        } catch (e: CancellationException) {
            tempFile.delete()
            notificationManager.cancel(notificationId)
            throw e
        } catch (e: Exception) {
            tempFile.delete()
            if (isStopped) {
                notificationManager.cancel(notificationId)
                return@withContext Result.failure()
            }
            Log.e(TAG, "Error durante la descarga online", e)
            val errMsg = e.message ?: "Error desconocido"
            showErrorNotification(completionNotificationId, trackName, artistName, errMsg)
            val failureData = buildFailureData(errMsg)
            if (continueOnError) Result.success(failureData) else Result.failure(failureData)
        }
    }

    private fun getHighResCoverUrl(albumArtUrl: String, resolvedArtUrl: String?, videoId: String): String? {
        val raw = when {
            albumArtUrl.isNotBlank() -> albumArtUrl
            !resolvedArtUrl.isNullOrBlank() -> resolvedArtUrl
            videoId.isNotBlank() && !videoId.startsWith("http") && videoId.length == 11 ->
                "https://i.ytimg.com/vi/$videoId/maxresdefault.jpg"
            else -> null
        } ?: return null

        return when {
            raw.contains("googleusercontent.com") -> {
                val base = if (raw.contains("=w")) raw.split("=w")[0]
                else if (raw.contains("=s")) raw.split("=s")[0]
                else raw
                "$base=w1200-h1200-l90-rj"
            }
            raw.contains("yt3.ggpht.com") -> {
                val base = raw.split("=")[0].split("-s")[0]
                "$base=s1200"
            }
            raw.contains("i.ytimg.com") -> {
                raw.replace(Regex("""(default|mqdefault|hqdefault|sddefault)\.jpg"""), "maxresdefault.jpg")
            }
            raw.contains("saavncdn.com") -> {
                raw.replace("150x150", "500x500").replace("50x50", "500x500")
            }
            else -> raw
        }
    }

    private fun createForegroundInfo(
        notificationId: Int,
        trackName: String,
        artistName: String = "",
        trackNumber: Int? = null,
        totalTracks: Int? = null
    ): ForegroundInfo {
        val title = if (trackNumber != null && totalTracks != null && totalTracks > 1) {
            "($trackNumber/$totalTracks) $trackName"
        } else {
            trackName
        }
        val content = if (artistName.isNotBlank() && artistName != "Artista desconocido") {
            if (trackNumber != null && totalTracks != null && totalTracks > 1) {
                "$artistName • Pista $trackNumber de $totalTracks"
            } else {
                artistName
            }
        } else "Iniciando descarga..."

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(content)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setProgress(100, 0, true)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    private fun updateNotification(
        notificationId: Int,
        trackName: String,
        progress: Int,
        max: Int,
        text: String,
        subText: String,
        artistName: String = "",
        trackNumber: Int? = null,
        totalTracks: Int? = null
    ) {
        runCatching {
            val title = if (trackNumber != null && totalTracks != null && totalTracks > 1) {
                "($trackNumber/$totalTracks) $trackName"
            } else {
                trackName
            }
            val content = if (artistName.isNotBlank() && artistName != "Artista desconocido") {
                "$artistName • $text"
            } else {
                text
            }
            val effectiveSubText = if (trackNumber != null && totalTracks != null && totalTracks > 1) {
                if (subText.isNotBlank()) "$subText • $trackNumber/$totalTracks" else "$trackNumber/$totalTracks"
            } else {
                subText
            }
            val isIndeterminate = progress == 0 && text.contains("Resolviendo")
            val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(content)
                .setSubText(effectiveSubText)
                .setSmallIcon(if (progress >= 100) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_sys_download)
                .setProgress(max, progress, isIndeterminate)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOnlyAlertOnce(true)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

            notificationManager.notify(notificationId, builder.build())
        }
    }

    private fun showCompletionNotification(
        completionNotificationId: Int,
        trackName: String,
        artistName: String = "",
        albumName: String = "",
        trackNumber: Int? = null,
        totalTracks: Int? = null
    ) {
        runCatching {
            val intent = Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                applicationContext,
                completionNotificationId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val isAlbum = trackNumber != null && totalTracks != null && totalTracks > 1
            val isLastTrack = isAlbum && trackNumber == totalTracks

            val titleText = when {
                isLastTrack && albumName.isNotBlank() -> "¡Álbum completo descargado!"
                isAlbum -> "($trackNumber/$totalTracks) $trackName"
                else -> trackName
            }

            val content = when {
                isLastTrack && albumName.isNotBlank() -> "$albumName • $artistName"
                isAlbum -> "$artistName • Pista $trackNumber de $totalTracks descargada"
                artistName.isNotBlank() && artistName != "Artista desconocido" -> "$artistName • Descarga completada"
                else -> "Descarga completada con éxito"
            }

            val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID_COMPLETE)
                .setContentTitle(titleText)
                .setContentText(content)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setOngoing(false)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)

            notificationManager.notify(completionNotificationId, builder.build())
        }
    }

    private fun showErrorNotification(
        completionNotificationId: Int,
        trackName: String,
        artistName: String = "",
        errorMessage: String
    ) {
        runCatching {
            val content = if (artistName.isNotBlank() && artistName != "Artista desconocido") {
                "$artistName • $errorMessage"
            } else {
                errorMessage
            }

            val retryIntent = Intent(applicationContext, DownloadRetryReceiver::class.java).apply {
                action = DownloadRetryReceiver.ACTION_RETRY_FAILED
            }
            val retryPendingIntent = PendingIntent.getBroadcast(
                applicationContext,
                completionNotificationId + 77,
                retryIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID_COMPLETE)
                .setContentTitle("Error al descargar: $trackName")
                .setContentText("$content • Las demás continúan descargándose")
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .addAction(
                    android.R.drawable.ic_menu_rotate,
                    "Reintentar fallidos",
                    retryPendingIntent
                )
                .setAutoCancel(true)
                .setOngoing(false)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)

            notificationManager.notify(completionNotificationId, builder.build())
        }
    }
}
