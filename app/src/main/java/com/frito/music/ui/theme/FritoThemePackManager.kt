package com.frito.music.ui.theme

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Gestor de paquetes de temas .fritotheme (archivo ZIP estándar renombrado con theme.json +
 * fuente .ttf/.otf y wallpaper opcionales) y archivos ligeros .fritotheme.json.
 */
object FritoThemePackManager {
    private const val MAX_PACK_BYTES = 16 * 1024 * 1024 // 16 MB límite seguro

    /**
     * Empaqueta un [FritoThemeSpec] en un archivo .fritotheme (ZIP con theme.json + assets si existen)
     * y abre la hoja nativa para compartirlo por WhatsApp, Telegram o guardar en archivos.
     */
    suspend fun exportAndShareFritoTheme(
        context: Context,
        spec: FritoThemeSpec,
        asJsonOnly: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "shared_themes").apply { mkdirs() }
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(8)?.forEach { it.delete() }

            val safeName = spec.name
                .replace(Regex("""[^A-Za-z0-9_-]"""), "_")
                .trim('_')
                .ifBlank { "mi_tema" }

            val portableSpec = spec.copy(
                enabled = true,
                customFontPath = null,
                customWallpaperPath = null
            )

            val outFile: File
            val mimeType: String
            if (asJsonOnly) {
                outFile = File(dir, "$safeName.fritotheme.json")
                outFile.writeText(FritoThemeEngine.exportToJson(portableSpec), StandardCharsets.UTF_8)
                mimeType = "application/json"
            } else {
                outFile = File(dir, "$safeName.fritotheme")
                writePackZip(
                    targetFile = outFile,
                    spec = portableSpec,
                    fontFile = spec.customFontPath?.let { File(it) }?.takeIf { it.exists() },
                    wallpaperFile = spec.customWallpaperPath?.let { File(it) }?.takeIf { it.exists() }
                )
                mimeType = "application/octet-stream"
            }

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", outFile)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Tema FritoMusic: ${spec.name}")
                clipData = ClipData.newRawUri(outFile.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Compartir tema ${outFile.name}").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (context !is android.app.Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            withContext(Dispatchers.Main) {
                context.startActivity(chooser)
            }
            true
        }.onFailure { err ->
            android.util.Log.e("FritoThemePackManager", "Error exportando tema", err)
        }.getOrDefault(false)
    }

    /**
     * Empaqueta el ZIP .fritotheme puro (testeable en JVM sin dependencias Android).
     */
    internal fun writePackZip(
        targetFile: File,
        spec: FritoThemeSpec,
        fontFile: File? = null,
        wallpaperFile: File? = null
    ) {
        ZipOutputStream(FileOutputStream(targetFile)).use { zos ->
            zos.putNextEntry(ZipEntry("theme.json"))
            zos.write(FritoThemeEngine.exportToJson(spec).toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()

            if (fontFile != null && fontFile.exists() && fontFile.length() > 0L) {
                val ext = fontFile.extension.lowercase(Locale.ROOT).takeIf { it == "ttf" || it == "otf" } ?: "ttf"
                zos.putNextEntry(ZipEntry("fonts/custom.$ext"))
                fontFile.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }

            if (wallpaperFile != null && wallpaperFile.exists() && wallpaperFile.length() > 0L) {
                val ext = wallpaperFile.extension.lowercase(Locale.ROOT)
                    .takeIf { it in setOf("png", "jpg", "jpeg", "webp") } ?: "webp"
                zos.putNextEntry(ZipEntry("assets/wallpaper.$ext"))
                wallpaperFile.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }
        }
    }

    /**
     * Importa automáticamente tanto un paquete binario .fritotheme (ZIP) como un archivo .fritotheme.json.
     */
    suspend fun importFromUri(context: Context, uri: Uri): Result<FritoThemeSpec> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(chunk)
                    if (read <= 0) break
                    total += read
                    require(total <= MAX_PACK_BYTES) { "El archivo de tema supera el límite de 16 MB" }
                    buffer.write(chunk, 0, read)
                }
                buffer.toByteArray()
            } ?: throw IllegalArgumentException("No se pudo leer el archivo seleccionado")

            val extractRoot = File(context.applicationContext.filesDir, "custom_themes")
            parseThemeBytes(bytes, extractRoot).getOrThrow()
        }
    }

    /**
     * Detecta si [bytes] es un ZIP (.fritotheme) o texto JSON (.fritotheme.json), extrae recursos seguros
     * (con protección contra path traversal) y devuelve el [FritoThemeSpec] listo para aplicar.
     */
    internal fun parseThemeBytes(bytes: ByteArray, extractRootDir: File): Result<FritoThemeSpec> = runCatching {
        require(bytes.isNotEmpty()) { "Archivo de tema vacío" }
        val isZip = bytes.size >= 4 &&
            bytes[0] == 'P'.code.toByte() &&
            bytes[1] == 'K'.code.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()

        if (!isZip) {
            val rawJson = String(bytes, StandardCharsets.UTF_8)
            return@runCatching FritoThemeEngine.importFromJson(rawJson).getOrThrow().copy(enabled = true)
        }

        var themeJsonText: String? = null
        var extractedFontBytes: Pair<String, ByteArray>? = null
        var extractedWallpaperBytes: Pair<String, ByteArray>? = null

        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var totalExtracted = 0
            while (true) {
                val entry = zis.nextEntry ?: break
                if (entry.isDirectory) {
                    zis.closeEntry()
                    continue
                }
                val name = entry.name.replace('\\', '/').trimStart('/')
                if (name.contains("..")) {
                    zis.closeEntry()
                    continue
                }
                val entryOut = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val n = zis.read(buf)
                    if (n <= 0) break
                    totalExtracted += n
                    require(totalExtracted <= MAX_PACK_BYTES) { "Paquete .fritotheme demasiado grande" }
                    entryOut.write(buf, 0, n)
                }
                val entryBytes = entryOut.toByteArray()
                val lower = name.lowercase(Locale.ROOT)
                when {
                    lower == "theme.json" || lower == "manifest.json" || lower.endsWith(".fritotheme.json") -> {
                        themeJsonText = String(entryBytes, StandardCharsets.UTF_8)
                    }
                    lower.endsWith(".ttf") || lower.endsWith(".otf") -> {
                        if (extractedFontBytes == null) {
                            val ext = if (lower.endsWith(".otf")) "otf" else "ttf"
                            extractedFontBytes = ext to entryBytes
                        }
                    }
                    lower.endsWith(".webp") || lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> {
                        if (lower.contains("wallpaper") || lower.contains("background") || lower.startsWith("assets/")) {
                            if (extractedWallpaperBytes == null) {
                                val ext = lower.substringAfterLast('.', "webp")
                                extractedWallpaperBytes = ext to entryBytes
                            }
                        }
                    }
                }
                zis.closeEntry()
            }
        }

        val rawJson = themeJsonText
            ?: throw IllegalArgumentException("El paquete .fritotheme no contiene theme.json")
        var spec = FritoThemeEngine.importFromJson(rawJson).getOrThrow().copy(enabled = true)

        val safeId = spec.id.replace(Regex("""[^A-Za-z0-9_-]"""), "_").ifBlank { "imported_${System.currentTimeMillis()}" }
        val packDir = File(extractRootDir, safeId).apply { mkdirs() }

        extractedFontBytes?.let { (ext, fontData) ->
            val fontDest = File(packDir, "custom.$ext")
            fontDest.writeBytes(fontData)
            spec = spec.copy(fontPack = "CUSTOM", customFontPath = fontDest.absolutePath)
        }
        extractedWallpaperBytes?.let { (ext, imgData) ->
            val wpDest = File(packDir, "wallpaper.$ext")
            wpDest.writeBytes(imgData)
            spec = spec.copy(customWallpaperPath = wpDest.absolutePath)
        }

        FritoThemeEngine.sanitize(spec)
    }
}
