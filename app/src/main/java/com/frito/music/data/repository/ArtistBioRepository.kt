package com.frito.music.data.repository

import com.frito.music.data.network.yt.PlaybackHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Repositorio para obtener resúmenes biográficos de artistas desde la API REST de Wikipedia.
 */
object ArtistBioRepository {

    private const val WIKI_USER_AGENT = "FritoMusic/1.0 (Android; contact@frito.music)"

    suspend fun fetchWikipediaBio(artistName: String): String? = withContext(Dispatchers.IO) {
        val cleanName = artistName
            .replace(Regex("(?i)\\s*-\\s*topic\\b"), "")
            .replace(Regex("(?i)\\s*vevo\\b"), "")
            .trim()
        if (cleanName.isBlank()) return@withContext null

        queryWiki("es", cleanName)
            ?: queryWiki("es", "$cleanName (banda)")
            ?: queryWiki("es", "$cleanName (músico)")
            ?: queryWiki("en", cleanName)
            ?: queryWiki("en", "$cleanName (band)")
            ?: queryWiki("en", "$cleanName (musician)")
    }

    private fun queryWiki(lang: String, queryTitle: String): String? {
        return try {
            val encoded = URLEncoder.encode(queryTitle.replace(" ", "_"), "UTF-8")
            val request = Request.Builder()
                .url("https://$lang.wikipedia.org/api/rest_v1/page/summary/$encoded")
                .header("User-Agent", WIKI_USER_AGENT)
                .get()
                .build()

            PlaybackHttpClient.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val json = response.body.string()
                if (json.isBlank()) return null
                JSONObject(json).optString("extract").takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            null
        }
    }
}
