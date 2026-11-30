package com.frito.music.downloader

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File
import java.io.OutputStream
import java.util.Locale

object StorageUtils {

    private val INVALID_FILENAME_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F\u007F]""")

    /**
     * Sanitiza el nombre del archivo para que sea seguro y válido en todos los sistemas de archivos.
     * Previene path traversal (".", ".."), caracteres de control y nombres excesivamente largos.
     */
    fun sanitizeFilename(name: String): String {
        val cleaned = name
            .replace(INVALID_FILENAME_CHARS, "_")
            .trim { it <= ' ' || it == '.' }
            .take(180)
            .trimEnd(' ', '.')
        if (cleaned.isBlank() || cleaned == "." || cleaned == "..") {
            return ""
        }
        return cleaned
    }

    fun mimeTypeForExtension(extension: String): String {
        return when (extension.removePrefix(".").lowercase(Locale.US)) {
            "flac" -> "audio/flac"
            "m4a", "aac", "mp4" -> "audio/mp4"
            "opus" -> "audio/opus"
            "webm" -> "audio/webm"
            "ogg" -> "audio/ogg"
            "wav" -> "audio/wav"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            else -> "audio/mpeg"
        }
    }

    fun resolveTreeUriToPath(uri: Uri): String? {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
        val parts = docId.split(":", limit = 2)
        val volume = parts.getOrNull(0).orEmpty()
        val relPath = parts.getOrNull(1).orEmpty().trimStart('/')
        return when {
            volume.equals("primary", ignoreCase = true) -> {
                @Suppress("DEPRECATION")
                val root = Environment.getExternalStorageDirectory().absolutePath
                if (relPath.isBlank()) root else "$root/$relPath"
            }
            volume.isNotBlank() && !volume.equals("home", ignoreCase = true) -> {
                if (relPath.isBlank()) "/storage/$volume" else "/storage/$volume/$relPath"
            }
            else -> null
        }
    }

    /**
     * Devuelve un par que contiene el Uri final donde escribir, y un OutputStream.
     * En Android 10+ (Q) usa MediaStore y el atributo RELATIVE_PATH.
     * En Android 9 e inferior usa File directo en Environment.getExternalStoragePublicDirectory.
     *
     * @param extension extensión real del archivo ("flac", "mp3", "m4a", "opus", "ogg").
     */
    fun createAudioFileStream(
        context: Context,
        artistName: String,
        albumName: String,
        trackName: String,
        extension: String = "mp3"
    ): Pair<Uri, OutputStream>? {
        val safeArtist = sanitizeFilename(artistName).ifEmpty { "Desconocido" }
        val safeAlbum = sanitizeFilename(albumName)
        val safeTrack = sanitizeFilename(trackName).ifEmpty { "Pista Desconocida" }

        val cleanExtension = extension.removePrefix(".").lowercase(Locale.US).ifEmpty { "mp3" }
        val mimeType = mimeTypeForExtension(cleanExtension)
        val fileName = "$safeTrack.$cleanExtension"

        // La estructura será: Music/FritoMusic/{Artist}/{Album}/
        val relativePath = if (safeAlbum.isNotEmpty()) {
            "${Environment.DIRECTORY_MUSIC}/FritoMusic/$safeArtist/$safeAlbum"
        } else {
            "${Environment.DIRECTORY_MUSIC}/FritoMusic/$safeArtist"
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val contentValues = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.RELATIVE_PATH, relativePath)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }

            val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = context.contentResolver.insert(collection, contentValues) ?: return null

            val outStream = context.contentResolver.openOutputStream(uri, "w")
            if (outStream == null) {
                // No dejar filas IS_PENDING huérfanas en MediaStore
                runCatching { context.contentResolver.delete(uri, null, null) }
                return null
            }
            return Pair(uri, outStream)
        } else {
            // Legacy storage (requiere WRITE_EXTERNAL_STORAGE)
            @Suppress("DEPRECATION")
            val publicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
            
            val fritoDir = File(publicDir, "FritoMusic")
            val artistDir = File(fritoDir, safeArtist)
            val targetDir = if (safeAlbum.isNotEmpty()) File(artistDir, safeAlbum) else artistDir
            
            if (!targetDir.exists()) {
                targetDir.mkdirs()
            }
            
            val targetFile = File(targetDir, fileName)
            val uri = Uri.fromFile(targetFile)
            return Pair(uri, targetFile.outputStream())
        }
    }

    /**
     * Marca el archivo como terminado (solo relevante para MediaStore en Android 10+).
     */
    fun commitAudioFile(context: Context, uri: Uri) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val contentValues = ContentValues().apply {
                put(MediaStore.Audio.Media.IS_PENDING, 0)
            }
            try {
                context.contentResolver.update(uri, contentValues, null, null)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
    
    /**
     * Elimina el archivo parcial si falla la descarga (MediaStore).
     */
    fun deleteAudioFile(context: Context, uri: Uri) {
        try {
            if (uri.scheme == "file") {
                uri.path?.let { File(it).delete() }
            } else {
                context.contentResolver.delete(uri, null, null)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private const val PREFS_STORAGE = "frito_storage_settings"
    private const val KEY_CUSTOM_DOWNLOAD_DIR = "custom_download_dir"

    fun getCustomDownloadDirectory(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS_STORAGE, Context.MODE_PRIVATE)
        return prefs.getString(KEY_CUSTOM_DOWNLOAD_DIR, null)?.takeIf { it.isNotBlank() }
    }

    fun setCustomDownloadDirectory(context: Context, path: String?) {
        val prefs = context.getSharedPreferences(PREFS_STORAGE, Context.MODE_PRIVATE)
        if (path.isNullOrBlank()) {
            prefs.edit().remove(KEY_CUSTOM_DOWNLOAD_DIR).apply()
        } else {
            prefs.edit().putString(KEY_CUSTOM_DOWNLOAD_DIR, path).apply()
        }
    }

    /**
     * Crea un archivo físico directamente en /storage/emulated/0/FritoMusic/{safeArtist}/{safeAlbum}/{safeTrack}.{ext}
     * o en el directorio personalizado elegido por el usuario (memoria interna o tarjeta SD).
     * Si no existe la carpeta, la crea.
     * Si se especifica albumName, crea la subcarpeta del Álbum dentro del Artista.
     * Si se especifica trackNumber (> 0), formatea el nombre con ceros a la izquierda (ej: "01 - Nombre.m4a").
     */
    fun createDirectAudioFile(
        artistName: String,
        trackName: String,
        extension: String = "mp3",
        albumName: String? = null,
        trackNumber: Int? = null,
        context: Context? = null
    ): File {
        val safeArtist = sanitizeFilename(artistName).ifEmpty { "Desconocido" }
        val safeTrack = sanitizeFilename(trackName).ifEmpty { "Pista Desconocida" }
        val cleanExtension = extension.removePrefix(".").lowercase().ifEmpty { "mp3" }

        val fileName = if (trackNumber != null && trackNumber > 0) {
            String.format(Locale.US, "%02d - %s.%s", trackNumber, safeTrack, cleanExtension)
        } else {
            "$safeTrack.$cleanExtension"
        }

        val customDir = context?.let { getCustomDownloadDirectory(it) }?.let { File(it) }
        val baseDir = if (customDir != null && (customDir.exists() || customDir.mkdirs()) && customDir.canWrite()) {
            customDir
        } else {
            @Suppress("DEPRECATION")
            val rootDir = Environment.getExternalStorageDirectory()
            val fritoMusicDir = File(rootDir, "FritoMusic")
            val canUseRoot = runCatching {
                (fritoMusicDir.exists() || fritoMusicDir.mkdirs()) && fritoMusicDir.canWrite()
            }.getOrDefault(false)

            if (canUseRoot) fritoMusicDir else {
                // Fallback a Music/FritoMusic si el sistema no permite escribir directamente en la raíz
                @Suppress("DEPRECATION")
                val publicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
                File(publicDir, "FritoMusic").apply { if (!exists()) mkdirs() }
            }
        }

        val artistDir = File(baseDir, safeArtist).apply { if (!exists()) mkdirs() }

        val targetDir = if (!albumName.isNullOrBlank()) {
            val safeAlbum = sanitizeFilename(albumName).ifEmpty { "Álbum" }
            File(artistDir, safeAlbum).apply { if (!exists()) mkdirs() }
        } else {
            artistDir
        }

        return File(targetDir, fileName)
    }

    /**
     * Notifica al MediaScanner de Android para que indexe inmediatamente el archivo descargado
     * y aparezca de inmediato en "Inicio" de FritoMusic y en todo el sistema.
     */
    fun scanAudioFile(
        context: Context,
        file: File,
        title: String? = null,
        artist: String? = null,
        album: String? = null,
        trackNumber: Int? = null,
        onComplete: ((Uri?) -> Unit)? = null
    ) {
        val cleanExtension = file.extension.lowercase(Locale.US)
        val mimeType = mimeTypeForExtension(cleanExtension)
        android.media.MediaScannerConnection.scanFile(
            context,
            arrayOf(file.absolutePath),
            arrayOf(mimeType)
        ) { _, uri ->
            if (uri != null && (title != null || artist != null || album != null || trackNumber != null)) {
                runCatching {
                    val values = ContentValues().apply {
                        if (!title.isNullOrBlank()) put(MediaStore.Audio.Media.TITLE, title)
                        if (!artist.isNullOrBlank()) put(MediaStore.Audio.Media.ARTIST, artist)
                        if (!album.isNullOrBlank()) put(MediaStore.Audio.Media.ALBUM, album)
                        if (trackNumber != null && trackNumber > 0) put(MediaStore.Audio.Media.TRACK, trackNumber)
                    }
                    context.contentResolver.update(uri, values, null, null)
                }.onFailure {
                    android.util.Log.w("StorageUtils", "No se pudo actualizar metadatos MediaStore: ${it.message}")
                }
            }
            onComplete?.invoke(uri)
        }
    }
}

