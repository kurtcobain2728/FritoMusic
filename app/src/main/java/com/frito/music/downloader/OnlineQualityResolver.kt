package com.frito.music.downloader

import android.content.Context
import android.util.Base64
import android.util.Log
import com.frito.music.data.models.StreamableTrack
import com.frito.music.data.network.yt.PlaybackHttpClient
import com.frito.music.data.network.yt.YouTubeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

enum class OnlineQuality(val id: String, val label: String, val badge: String, val description: String) {
    NORMAL("normal", "Normal", "160 kbps", "YouTube Music Oficial (Rápida y garantizada)"),
    MEDIUM("medium", "Media", "320 kbps", "Alta fidelidad estándar (AAC 320 kbps)"),
    HIGH("flac", "Alta (Lossless)", "FLAC", "Calidad de estudio sin pérdida (Hi-Res / CD)")
}

data class ResolvedTrack(
    val streamUrl: String,
    val extension: String,
    val bitRate: String,
    val resolvedQuality: OnlineQuality,
    val fallbackUsed: Boolean = false,
    val artworkUrl: String? = null
)

object OnlineQualityResolver {
    private const val TAG = "OnlineQualityResolver"
    private val VIDEO_ID_EXACT_REGEX = Regex("""^[a-zA-Z0-9_-]{11}$""")
    private val VIDEO_ID_URL_REGEX = Regex("""(?<=v=|\/vi\/|youtu\.be\/|\/shorts\/)[a-zA-Z0-9_-]{11}""")
    private val OFFICIAL_REGEX = Regex("""\(official.*?\)|\[official.*?\]""", RegexOption.IGNORE_CASE)
    private val VIDEO_TAG_REGEX = Regex("""\(video.*?\)|\[video.*?\]""", RegexOption.IGNORE_CASE)
    private val AUDIO_TAG_REGEX = Regex("""\(audio.*?\)|\[audio.*?\]""", RegexOption.IGNORE_CASE)
    private val REMASTER_REGEX = Regex("""\(remaster.*?\)|\[remaster.*?\]""", RegexOption.IGNORE_CASE)
    private val FEAT_REGEX = Regex("""\(feat\..*?\)|\[feat\..*?\]""", RegexOption.IGNORE_CASE)
    private val FT_REGEX = Regex("""\(ft\..*?\)|\[ft\..*?\]""", RegexOption.IGNORE_CASE)
    private val DIACRITICS_REGEX = Regex("""\p{InCombiningDiacriticalMarks}+""")
    private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{Nd}\s]""")
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val ARTIST_STOP_WORDS = setOf("the", "and", "los", "las", "del", "con", "feat", "for", "featuring")

    suspend fun resolve(
        context: Context,
        videoId: String,
        title: String,
        artist: String,
        requestedQuality: OnlineQuality
    ): Result<ResolvedTrack> = withContext(Dispatchers.IO) {
        runCatching {
            when (requestedQuality) {
                OnlineQuality.HIGH -> {
                    val losslessResult = LosslessClient.resolve(context, title, artist)
                    if (losslessResult != null) {
                        Log.d(TAG, "Resuelto FLAC nativo: ${losslessResult.bitRate}")
                        return@runCatching losslessResult
                    }

                    val saavnResult = tryResolveSaavn(title, artist)
                    if (saavnResult != null) {
                        Log.d(TAG, "FLAC no disponible, fallback a 320 kbps verificado")
                        return@runCatching saavnResult.copy(
                            resolvedQuality = OnlineQuality.MEDIUM,
                            fallbackUsed = true
                        )
                    }

                    Log.d(TAG, "Fallback garantizado a YouTube Music Oficial")
                    resolveNormal(videoId, title, artist).copy(
                        resolvedQuality = OnlineQuality.NORMAL,
                        fallbackUsed = true
                    )
                }

                OnlineQuality.MEDIUM -> {
                    val saavnResult = tryResolveSaavn(title, artist)
                    if (saavnResult != null) {
                        return@runCatching saavnResult
                    }

                    Log.d(TAG, "320 kbps no disponible con certeza, fallback garantizado a YouTube Oficial")
                    resolveNormal(videoId, title, artist).copy(
                        resolvedQuality = OnlineQuality.NORMAL,
                        fallbackUsed = true
                    )
                }

                OnlineQuality.NORMAL -> {
                    resolveNormal(videoId, title, artist)
                }
            }
        }
    }

    /**
     * Intenta resolver únicamente proveedores alternativos (Qobuz si está configurado, luego JioSaavn)
     * SIN volver a llamar a YouTube. Usado por el rescate en reproducción de PlayerViewModel/MusicService.
     */
    suspend fun resolveAlternativesOnly(
        context: Context,
        title: String,
        artist: String
    ): ResolvedTrack? = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext null
        runCatching {
            LosslessClient.resolve(context, title, artist)?.let { return@withContext it }
            tryResolveSaavn(title, artist)
        }.onFailure {
            if (it is CancellationException) throw it
        }.getOrNull()
    }

    private suspend fun resolveNormal(videoId: String, title: String, artist: String): ResolvedTrack {
        val extractedId = extractVideoId(videoId)
        val effectiveVideoId = if (!extractedId.isNullOrBlank()) {
            extractedId
        } else {
            val query = "$title $artist".trim()
            if (query.isNotBlank()) {
                val results = YouTubeRepository.search(query).getOrNull().orEmpty()
                findBestYouTubeMatch(results, title, artist)?.videoId ?: videoId
            } else {
                videoId
            }
        }

        val streamUrl = YouTubeRepository.getStreamUrl(effectiveVideoId).getOrThrow()
        val formatDetails = YouTubeRepository.getResolvedFormatDetails(effectiveVideoId)
        val realExtension = inferExtensionFromFormatOrUrl(formatDetails?.container, formatDetails?.mimeType, streamUrl)
        val realBitrate = formatDetails?.bitrate?.takeIf { it > 0 }?.let { "${it / 1000} kbps" } ?: "160 kbps"

        val ytArt = if (effectiveVideoId.isNotBlank() && !effectiveVideoId.startsWith("http")) {
            "https://i.ytimg.com/vi/$effectiveVideoId/hqdefault.jpg"
        } else null

        return ResolvedTrack(
            streamUrl = streamUrl,
            extension = realExtension,
            bitRate = realBitrate,
            resolvedQuality = OnlineQuality.NORMAL,
            fallbackUsed = false,
            artworkUrl = ytArt
        )
    }

    internal fun inferExtensionFromFormatOrUrl(container: String?, mimeType: String?, url: String): String {
        val lowerContainer = container.orEmpty().lowercase(Locale.US)
        val lowerMime = mimeType.orEmpty().lowercase(Locale.US)
        val lowerUrl = url.lowercase(Locale.US)
        return when {
            lowerContainer == "webm" || lowerMime.contains("webm") || lowerMime.contains("opus") ||
                lowerUrl.contains("mime=audio%2fwebm") || lowerUrl.contains("mime=audio/webm") -> "opus"
            lowerMime.contains("flac") -> "flac"
            else -> "m4a"
        }
    }

    private fun extractVideoId(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (trimmed.length == 11 && trimmed.matches(VIDEO_ID_EXACT_REGEX)) {
            return trimmed
        }
        return VIDEO_ID_URL_REGEX.find(trimmed)?.value
    }

    private fun findBestYouTubeMatch(
        tracks: List<StreamableTrack>,
        targetTitle: String,
        targetArtist: String
    ): StreamableTrack? {
        if (tracks.isEmpty()) return null
        val normTargetTitle = normalizeForMatching(targetTitle)
        val normTargetArtist = normalizeForMatching(targetArtist)

        var bestTrack: StreamableTrack? = null
        var bestScore = -1.0

        for (track in tracks) {
            val normTitle = normalizeForMatching(track.title)
            val normArtist = normalizeForMatching(track.artist)

            val titleSim = calculateSimilarity(normTargetTitle, normTitle)
            val artistSim = if (normTargetArtist.isNotBlank()) calculateSimilarity(normTargetArtist, normArtist) else 1.0

            val tokenOverlap = if (normTargetArtist.isNotBlank()) {
                val targetTokens = normTargetArtist.split(" ").filter { it.length > 2 && it !in ARTIST_STOP_WORDS }
                if (targetTokens.any { normArtist.contains(it) }) 0.25 else 0.0
            } else 0.0

            val score = (titleSim * 0.6) + (artistSim * 0.3) + tokenOverlap
            if (score > bestScore) {
                bestScore = score
                bestTrack = track
            }
        }

        return if (bestScore >= 0.45) bestTrack else null
    }

    /**
     * Búsqueda en JioSaavn con FILTRADO ESTRICTO DE SIMILITUD.
     */
    suspend fun tryResolveSaavn(title: String, artist: String): ResolvedTrack? = withContext(Dispatchers.IO) {
        try {
            val query = "$title $artist".trim()
            val encoded = URLEncoder.encode(query, "UTF-8")
            val client = PlaybackHttpClient.client

            val searchUrl = "https://www.jiosaavn.com/api.php?__call=search.getResults&q=$encoded&_format=json&_marker=0&ctx=android&p=1&n=10"
            val candidates = mutableListOf<SaavnCandidate>()

            val searchReq = Request.Builder()
                .url(searchUrl)
                .header("User-Agent", "Mozilla/5.0")
                .build()
            client.newCall(searchReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val text = resp.body.string()
                    val root = JSONObject(text)
                    val resultsArray = root.optJSONArray("results")
                    if (resultsArray != null) {
                        for (i in 0 until resultsArray.length()) {
                            val item = resultsArray.getJSONObject(i)
                            val songId = item.optString("id", "")
                            val candTitle = item.optString("song", item.optString("title", ""))
                            val candArtist = item.optString("primary_artists", item.optString("singers", ""))
                            val encryptedUrl = item.optString("encrypted_media_url", "")
                            val image = item.optString("image", "")
                            val disabled = item.optString("disabled", "") == "true"
                            val has320 = item.optString("320kbps", "") == "true"
                            if (songId.isNotBlank() && !disabled) {
                                candidates.add(SaavnCandidate(songId, candTitle, candArtist, encryptedUrl, image, has320))
                            }
                        }
                    }
                }
            }

            if (candidates.isEmpty()) {
                val autoUrl = "https://www.jiosaavn.com/api.php?__call=autocomplete.get&query=$encoded&_format=json&_marker=0&ctx=android"
                val autoReq = Request.Builder()
                    .url(autoUrl)
                    .header("User-Agent", "Mozilla/5.0")
                    .build()
                client.newCall(autoReq).execute().use { autoResp ->
                    if (autoResp.isSuccessful) {
                        val autoText = autoResp.body.string()
                        val autoRoot = JSONObject(autoText)
                        val songsObj = autoRoot.optJSONObject("songs")
                        val dataArray = songsObj?.optJSONArray("data")
                        if (dataArray != null) {
                            for (i in 0 until dataArray.length()) {
                                val item = dataArray.getJSONObject(i)
                                val songId = item.optString("id", "")
                                val candTitle = item.optString("title", "")
                                val moreInfo = item.optJSONObject("more_info")
                                val candArtist = moreInfo?.optString("primary_artists", "")?.takeIf { it.isNotBlank() }
                                    ?: moreInfo?.optString("singers", "")?.takeIf { it.isNotBlank() }
                                    ?: item.optString("description", "")
                                if (songId.isNotBlank()) {
                                    candidates.add(SaavnCandidate(songId, candTitle, candArtist, "", item.optString("image", ""), false))
                                }
                            }
                        }
                    }
                }
            }

            if (candidates.isEmpty()) return@withContext null

            for (candidate in candidates) {
                if (isStrictCandidateMatch(candidate.title, candidate.artist, title, artist)) {
                    Log.d(TAG, "Coincidencia estricta verificada en Saavn: ${candidate.title} por ${candidate.artist}")

                    var encryptedMediaUrl = candidate.encryptedMediaUrl
                    var artwork = candidate.image.replace("150x150", "500x500")
                    var supports320 = candidate.supports320

                    if (encryptedMediaUrl.isBlank()) {
                        val detailsUrl = "https://www.jiosaavn.com/api.php?__call=song.getDetails&pids=${candidate.id}&_format=json&_marker=0&ctx=android"
                        val detailsReq = Request.Builder()
                            .url(detailsUrl)
                            .header("User-Agent", "Mozilla/5.0")
                            .build()
                        client.newCall(detailsReq).execute().use { detailsResp ->
                            if (detailsResp.isSuccessful) {
                                val detailsText = detailsResp.body.string()
                                val detailsRoot = JSONObject(detailsText)
                                val songObj = detailsRoot.optJSONObject(candidate.id)
                                encryptedMediaUrl = songObj?.optString("encrypted_media_url", "") ?: ""
                                supports320 = songObj?.optString("320kbps", "") == "true"
                                val detailImage = songObj?.optString("image", "")
                                if (!detailImage.isNullOrBlank()) {
                                    artwork = detailImage.replace("150x150", "500x500")
                                }
                            }
                        }
                    }

                    if (encryptedMediaUrl.isBlank()) continue

                    val decryptedUrl = decryptJioSaavnUrl(encryptedMediaUrl) ?: continue
                    val httpsUrl = if (decryptedUrl.startsWith("http://")) {
                        "https://" + decryptedUrl.removePrefix("http://")
                    } else decryptedUrl
                    val finalUrl = if (supports320) {
                        httpsUrl.replace("_96.mp4", "_320.mp4").replace("_160.mp4", "_320.mp4")
                    } else {
                        httpsUrl
                    }

                    return@withContext ResolvedTrack(
                        streamUrl = finalUrl,
                        extension = "m4a",
                        bitRate = if (supports320) "320 kbps" else "160 kbps",
                        resolvedQuality = if (supports320) OnlineQuality.MEDIUM else OnlineQuality.NORMAL,
                        fallbackUsed = false,
                        artworkUrl = artwork.ifBlank { null }
                    )
                }
            }

            Log.d(TAG, "Ningún resultado en Saavn pasó la verificación estricta para '$title - $artist'.")
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Error resolviendo Saavn 320k: ${e.message}")
            null
        }
    }

    private data class SaavnCandidate(
        val id: String,
        val title: String,
        val artist: String,
        val encryptedMediaUrl: String,
        val image: String,
        val supports320: Boolean
    )

    fun isStrictCandidateMatch(
        candidateTitle: String,
        candidateArtist: String,
        targetTitle: String,
        targetArtist: String
    ): Boolean {
        val normTargetTitle = normalizeForMatching(targetTitle)
        val normTargetArtist = normalizeForMatching(targetArtist)
        val normCandTitle = normalizeForMatching(candidateTitle)
        val normCandArtist = normalizeForMatching(candidateArtist)

        if (normTargetTitle.isBlank() || normCandTitle.isBlank()) return false

        val isCoverOrKaraoke = normCandTitle.contains("karaoke") ||
                normCandTitle.contains("piano instrumental") ||
                normCandTitle.contains("tribute") ||
                normCandTitle.contains("originally performed by")
        val targetIsCover = normTargetTitle.contains("karaoke") || normTargetTitle.contains("tribute")
        if (isCoverOrKaraoke && !targetIsCover) {
            return false
        }

        val titleSimilarity = calculateSimilarity(normTargetTitle, normCandTitle)
        val titleMatches = titleSimilarity >= 0.70 ||
                (normCandTitle.length >= 5 && normTargetTitle.contains(normCandTitle)) ||
                (normTargetTitle.length >= 5 && normCandTitle.contains(normTargetTitle))

        if (!titleMatches) return false

        if (normTargetArtist.isNotBlank()) {
            val targetArtistTokens = normTargetArtist.split(" ").filter { it.length > 2 && it !in ARTIST_STOP_WORDS }
            val candArtistTokens = normCandArtist.split(" ").filter { it.length > 2 && it !in ARTIST_STOP_WORDS }

            val artistSimilarity = calculateSimilarity(normTargetArtist, normCandArtist)
            val hasTokenOverlap = targetArtistTokens.any { t -> normCandArtist.contains(t) } ||
                    candArtistTokens.any { c -> normTargetArtist.contains(c) }

            val artistMatches = artistSimilarity >= 0.60 || hasTokenOverlap
            if (!artistMatches) {
                return false
            }
        }

        return true
    }

    private fun normalizeForMatching(text: String): String {
        val folded = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD)
            .replace(DIACRITICS_REGEX, "")
        return folded.lowercase(Locale.US)
            .replace(OFFICIAL_REGEX, "")
            .replace(VIDEO_TAG_REGEX, "")
            .replace(AUDIO_TAG_REGEX, "")
            .replace(REMASTER_REGEX, "")
            .replace(FEAT_REGEX, "")
            .replace(FT_REGEX, "")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace(NON_ALNUM_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    private fun calculateSimilarity(s1: String, s2: String): Double {
        if (s1 == s2) return 1.0
        if (s1.isEmpty() || s2.isEmpty()) return 0.0
        val maxLen = maxOf(s1.length, s2.length)
        val distance = levenshtein(s1, s2)
        return 1.0 - (distance.toDouble() / maxLen.toDouble())
    }

    private fun levenshtein(s1: String, s2: String): Int {
        val (shortStr, longStr) = if (s1.length <= s2.length) s1 to s2 else s2 to s1
        var prev = IntArray(shortStr.length + 1) { it }
        var curr = IntArray(shortStr.length + 1)
        for (i in 1..longStr.length) {
            curr[0] = i
            for (j in 1..shortStr.length) {
                val cost = if (longStr[i - 1] == shortStr[j - 1]) 0 else 1
                curr[j] = minOf(
                    prev[j] + 1,
                    curr[j - 1] + 1,
                    prev[j - 1] + cost
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[shortStr.length]
    }

    private fun decryptJioSaavnUrl(encryptedBase64: String): String? {
        return try {
            val keyBytes = "38346591".toByteArray(Charsets.UTF_8)
            val keySpec = SecretKeySpec(keyBytes, "DES")
            val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, keySpec)
            val decodedBytes = Base64.decode(encryptedBase64, Base64.DEFAULT)
            val decryptedBytes = cipher.doFinal(decodedBytes)
            String(decryptedBytes, Charsets.UTF_8).trim()
        } catch (e: Exception) {
            Log.w(TAG, "Error desencriptando URL de Saavn: ${e.message}")
            null
        }
    }
}
