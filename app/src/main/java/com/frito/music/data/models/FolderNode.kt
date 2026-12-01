package com.frito.music.data.models

import android.net.Uri
import java.io.File
import java.util.Locale

data class FolderNode(
    val name: String,
    val path: String,
    var realPath: String = "",
    val subfolders: MutableMap<String, FolderNode> = mutableMapOf(),
    val audios: MutableList<AudioFile> = mutableListOf()
) {
    // Cuenta cuántos audios hay en esta carpeta y sus subcarpetas
    fun getTotalAudioCount(): Int {
        var count = audios.size
        for (subfolder in subfolders.values) {
            count += subfolder.getTotalAudioCount()
        }
        return count
    }

    // Duración total acumulada (ms) de esta carpeta y todas sus subcarpetas
    fun getTotalDurationMs(): Long {
        var total = 0L
        for (audio in audios) {
            total += audio.durationMs.coerceAtLeast(0L)
        }
        for (subfolder in subfolders.values) {
            total += subfolder.getTotalDurationMs()
        }
        return total
    }

    // Obtiene la carátula representativa: cover local, canción directa o primera subcarpeta
    fun getRepresentativeArtworkUri(): String? = getRepresentativeArtworkCandidates(maxCandidates = 1).firstOrNull()

    /**
     * Devuelve hasta [maxCandidates] URIs candidatas de carátula en orden determinístico:
     * 1. Archivos cover locales (cover.jpg / .cover.jpg / folder.jpg)
     * 2. Canciones directas (priorizando carátulas file:// locales sobre content:// MediaStore)
     * 3. Recursivamente desde la PRIMERA subcarpeta alfabética (si solo contiene subcarpetas)
     */
    fun getRepresentativeArtworkCandidates(maxCandidates: Int = 8): List<String> {
        val result = LinkedHashSet<String>()
        fun collect(node: FolderNode) {
            if (result.size >= maxCandidates) return
            if (node.realPath.isNotBlank()) {
                val dir = File(node.realPath)
                if (dir.isDirectory) {
                    for (name in COVER_CANDIDATES) {
                        val f = File(dir, name)
                        if (f.exists() && f.length() > 0L) {
                            result.add(Uri.fromFile(f).toString())
                            if (result.size >= maxCandidates) return
                        }
                    }
                }
            }
            if (node.audios.isNotEmpty()) {
                val sortedAudios = node.audios.sortedBy { it.title.lowercase(Locale.ROOT) }
                // Primero portadas de archivo directo (siempre existen en disco)
                for (audio in sortedAudios) {
                    val uri = audio.albumUri
                    if (!uri.isNullOrBlank() && uri.startsWith("file://")) {
                        result.add(uri)
                        if (result.size >= maxCandidates) return
                    }
                }
                // Luego URIs de MediaStore albumart
                for (audio in sortedAudios) {
                    val uri = audio.albumUri
                    if (!uri.isNullOrBlank() && !uri.startsWith("file://")) {
                        result.add(uri)
                        if (result.size >= maxCandidates) return
                    }
                }
            }
            // Si la carpeta solo tiene subcarpetas (o aún faltan candidatas), heredar de la PRIMERA subcarpeta en orden alfabético
            for (subfolder in node.subfolders.values.sortedBy { it.name.lowercase(Locale.ROOT) }) {
                collect(subfolder)
                if (result.size >= maxCandidates) return
            }
        }
        collect(this)
        return result.toList()
    }

    // Recopila todas las canciones de la carpeta y subcarpetas en orden alfabético estable
    fun collectAllAudios(): List<AudioFile> {
        val list = mutableListOf<AudioFile>()
        list.addAll(audios.sortedBy { it.title.lowercase(Locale.ROOT) })
        for (subfolder in subfolders.values.sortedBy { it.name.lowercase(Locale.ROOT) }) {
            list.addAll(subfolder.collectAllAudios())
        }
        return list
    }

    fun getParentDisplayName(): String {
        val trimmed = path.trim('/')
        if (!trimmed.contains('/')) return "Almacenamiento"
        return trimmed.substringBeforeLast('/').substringAfterLast('/').ifBlank { "Almacenamiento" }
    }

    companion object {
        private val COVER_CANDIDATES = listOf("cover.jpg", ".cover.jpg", "cover.png", ".cover.png", "folder.jpg", "folder.png", "album.jpg")

        fun formatTotalDuration(ms: Long): String {
            val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            return if (hours > 0L) {
                String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.US, "%d:%02d", minutes, seconds)
            }
        }
    }
}
