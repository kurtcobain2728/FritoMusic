package com.frito.music.utils

import android.util.LruCache
import com.frito.music.data.network.yt.PlaybackHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder

object LyricsTranslator {

    private val HTML_COMMENT_REGEX = Regex("<!--[\\s\\S]*?-->")
    private val HTML_TAG_REGEX = Regex("<[^>]*>")
    private val cache = object : LruCache<String, List<String>>(50) {}

    /**
     * Traduce una lista de líneas de letra al idioma objetivo (por defecto español 'es').
     * Usa caché LRU acotada y verifica la alineación exacta de líneas antes de cachear.
     */
    suspend fun translate(lines: List<String>, targetLang: String = "es"): List<String> = withContext(Dispatchers.IO) {
        if (lines.isEmpty()) return@withContext emptyList()

        val cacheKey = "$targetLang:${lines.joinToString("\n").hashCode()}:${lines.size}"
        synchronized(cache) { cache.get(cacheKey) }?.let { return@withContext it }

        val directResult = runCatching { translateViaGtx(lines, targetLang) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
        if (!directResult.isNullOrEmpty() && directResult.size == lines.size) {
            val cleaned = directResult.map { cleanLine(it) }
            synchronized(cache) { cache.put(cacheKey, cleaned) }
            return@withContext cleaned
        }

        val chunkedResult = runCatching { translateViaGtxChunked(lines, targetLang) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
        if (!chunkedResult.isNullOrEmpty() && chunkedResult.size == lines.size) {
            val cleaned = chunkedResult.map { cleanLine(it) }
            synchronized(cache) { cache.put(cacheKey, cleaned) }
            return@withContext cleaned
        }

        lines
    }

    private fun translateViaGtx(lines: List<String>, targetLang: String): List<String>? {
        val textToTranslate = lines.joinToString("\n")
        val encodedLang = URLEncoder.encode(targetLang, "UTF-8")
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$encodedLang&dt=t"
        val body = FormBody.Builder()
            .add("q", textToTranslate)
            .build()
        val request = Request.Builder()
            .url(url)
            .post(body)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
            )
            .build()

        PlaybackHttpClient.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val responseText = response.body.string()
            val jsonArray = JSONArray(responseText)
            val sentencesArray = jsonArray.optJSONArray(0) ?: return null

            val translatedBuilder = StringBuilder()
            for (i in 0 until sentencesArray.length()) {
                val sentence = sentencesArray.optJSONArray(i) ?: continue
                translatedBuilder.append(sentence.optString(0, ""))
            }

            val splitLines = translatedBuilder.toString().split("\n")
            // Exigir tamaño exacto: evita guardar traducciones corridas si GTX fusionó/dividió líneas
            if (splitLines.size != lines.size) return null
            return splitLines.map { cleanLine(it) }
        }
    }

    private fun translateViaGtxChunked(lines: List<String>, targetLang: String): List<String> {
        val chunkSize = 15
        val chunks = lines.chunked(chunkSize)
        val result = mutableListOf<String>()

        for (chunk in chunks) {
            val translatedChunk = translateViaGtx(chunk, targetLang)
            if (translatedChunk != null && translatedChunk.size == chunk.size) {
                result.addAll(translatedChunk)
            } else {
                // Fallback línea por línea para bloques desalineados
                for (line in chunk) {
                    val single = if (line.isBlank()) listOf("") else translateViaGtx(listOf(line), targetLang)
                    result.add(single?.firstOrNull() ?: line)
                }
            }
        }

        return result
    }

    private fun cleanLine(text: String): String {
        return text
            .replace(HTML_COMMENT_REGEX, "")
            .replace(HTML_TAG_REGEX, "")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .trim()
    }
}
