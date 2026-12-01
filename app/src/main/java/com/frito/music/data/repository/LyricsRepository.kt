package com.frito.music.data.repository

import android.content.Context
import android.util.Log
import com.frito.music.data.models.LyricLine
import com.frito.music.data.models.LyricsData
import com.frito.music.data.network.yt.PlaybackHttpClient
import com.frito.music.data.network.yt.YouTubeRepository
import com.frito.music.data.preferences.SecurePrefsHelper
import com.frito.music.utils.LrcParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs

class LyricsRepository(context: Context) {
    private val appContext = context.applicationContext

    companion object {
        private const val TAG = "LyricsRepository"
        private const val LRCLIB_BASE_URL = "https://lrclib.net/api"
        private const val USER_AGENT = "FritoMusic/1.0 (Android; https://github.com/kurtcobain2728/FritoMusic)"
        private const val MUSIXMATCH_APP_ID = "web-desktop-app-v1.0"
        private const val MUSIXMATCH_BASE_URL = "https://apic-desktop.musixmatch.com/ws/1.1"
        private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{Nd}\s]""")
        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val TRACK_NUM_REGEX = Regex("""^\d{1,3}\s*[-.]\s*""")
        private val TITLE_NOISE_REGEX = Regex("""(?i)\s*[\(\[](?:official\s*(?:video|audio|music\s*video|lyric\s*video)|video\s*oficial|audio\s*oficial|video|audio|remaster(?:ed)?(?:\s*\d{4})?|deluxe(?:\s*edition)?|hd|4k)[\)\]]""")
        private val FEAT_REGEX = Regex("""(?i)\s*[\(\[](?:ft\.|feat\.).*?[\)\]]""")
        private val TOPIC_SUFFIX_REGEX = Regex("""(?i)\s*-\s*topic$""")
        private val VEVO_SUFFIX_REGEX = Regex("""(?i)\s*vevo$""")
        private val STOP_WORDS = setOf("the", "and", "los", "las", "del", "con", "por", "para", "for", "you", "que")
    }

    @Volatile
    private var cachedMusixmatchToken: String? = null

    suspend fun getLyrics(
        title: String,
        artist: String,
        durationSeconds: Long? = null,
        videoId: String? = null,
        localFilePath: String? = null,
        forceRefresh: Boolean = false
    ): LyricsData? = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext null

        val (cleanTitle, cleanArtist) = cleanMetadata(title, artist)
        val cacheKey = generateCacheKey(cleanArtist, cleanTitle)

        // 1. Archivo .lrc local (omitir si el usuario pidió refrescar manualmente)
        if (!forceRefresh && !localFilePath.isNullOrBlank() && !localFilePath.startsWith("http")) {
            val localLrcFile = runCatching {
                val dotIndex = localFilePath.lastIndexOf('.')
                if (dotIndex > 0) File(localFilePath.substring(0, dotIndex) + ".lrc") else null
            }.getOrNull()

            if (localLrcFile != null && localLrcFile.exists() && localLrcFile.canRead()) {
                val content = runCatching { localLrcFile.readText() }.getOrNull()
                if (!content.isNullOrBlank()) {
                    val parsed = LrcParser.parse(content)
                    return@withContext if (parsed.isNotEmpty()) {
                        LyricsData(
                            title = title,
                            artist = artist,
                            lines = parsed,
                            plainLyrics = content,
                            isSynced = true,
                            source = "Local"
                        )
                    } else {
                        LyricsData(
                            title = title,
                            artist = artist,
                            lines = emptyList(),
                            plainLyrics = content,
                            isSynced = false,
                            source = "Local"
                        )
                    }
                }
            }
        }

        // 2. Caché persistente en Room + disco (letras 100% offline para pistas ya vistas)
        if (!forceRefresh) {
            val roomCached = runCatching {
                com.frito.music.data.local.FritoDatabase.getInstance(appContext).lyricsCacheDao().get(cacheKey)
            }.getOrNull()
            if (roomCached != null && roomCached.lyricsText.isNotBlank()) {
                val parsed = if (roomCached.isSynced) LrcParser.parse(roomCached.lyricsText) else emptyList()
                return@withContext LyricsData(
                    title = title,
                    artist = artist,
                    lines = parsed,
                    plainLyrics = roomCached.lyricsText,
                    isSynced = parsed.isNotEmpty(),
                    source = "Offline (Caché)"
                )
            }
            val cached = getFromDiskCache(cacheKey, title, artist)
            if (cached != null) {
                return@withContext cached
            }
        }

        // 3. LRCLIB /api/get con duración
        val lrcWithDur = fetchFromLrclibGet(cleanTitle, cleanArtist, durationSeconds)
        if (lrcWithDur != null && lrcWithDur.isSynced) {
            saveToDiskCache(cacheKey, lrcWithDur, localFilePath)
            return@withContext lrcWithDur
        }

        // 4. LRCLIB /api/get sin restricción de duración (solo si se pasó duración antes)
        val lrcNoDur = if (durationSeconds != null && durationSeconds > 0) {
            fetchFromLrclibGet(cleanTitle, cleanArtist, null)
        } else null
        if (lrcNoDur != null && lrcNoDur.isSynced) {
            saveToDiskCache(cacheKey, lrcNoDur, localFilePath)
            return@withContext lrcNoDur
        }

        // 5. LRCLIB /api/search
        val searchResult = fetchFromLrclibSearch(cleanTitle, cleanArtist, durationSeconds)
        if (searchResult != null && searchResult.isSynced) {
            saveToDiskCache(cacheKey, searchResult, localFilePath)
            return@withContext searchResult
        }

        // 6. Musixmatch (una sola búsqueda de trackId para sincronizada + texto plano)
        val mxmLookup = fetchMusixmatch(cleanTitle, cleanArtist)
        if (mxmLookup?.synced != null && mxmLookup.synced.isSynced) {
            saveToDiskCache(cacheKey, mxmLookup.synced, localFilePath)
            return@withContext mxmLookup.synced
        }

        // 7. Letra de YouTube Music
        val ytLyricsPlain = if (!videoId.isNullOrBlank()) {
            runCatching { YouTubeRepository.getLyrics(videoId).getOrNull() }.getOrNull()?.takeIf { it.isNotBlank() }
        } else null

        // 8. Texto plano verificado (manteniendo fuente real e isSynced = false sin falsificar .lrc)
        val plainSourcePair: Pair<String, String>? = when {
            !lrcWithDur?.plainLyrics.isNullOrBlank() -> lrcWithDur!!.plainLyrics!! to "LRCLIB"
            !lrcNoDur?.plainLyrics.isNullOrBlank() -> lrcNoDur!!.plainLyrics!! to "LRCLIB"
            !searchResult?.plainLyrics.isNullOrBlank() -> searchResult!!.plainLyrics!! to "LRCLIB"
            !ytLyricsPlain.isNullOrBlank() -> ytLyricsPlain to "YouTube"
            !mxmLookup?.plainText.isNullOrBlank() -> mxmLookup!!.plainText!! to "Musixmatch"
            else -> null
        }

        if (plainSourcePair != null) {
            val plainData = LyricsData(
                title = title,
                artist = artist,
                lines = emptyList(),
                plainLyrics = plainSourcePair.first,
                isSynced = false,
                source = plainSourcePair.second
            )
            saveToDiskCache(cacheKey, plainData, localFilePath = null)
            return@withContext plainData
        }

        null
    }

    private fun normalizeForMatch(str: String): String {
        return str.lowercase(Locale.US)
            .replace(NON_ALNUM_REGEX, "")
            .trim()
    }

    private fun hasSignificantTokenOverlap(s1: String, s2: String): Boolean {
        val tokens1 = s1.split(WHITESPACE_REGEX).filter { it.length > 2 && it !in STOP_WORDS }.toSet()
        val tokens2 = s2.split(WHITESPACE_REGEX).filter { it.length > 2 && it !in STOP_WORDS }.toSet()
        if (tokens1.isEmpty() || tokens2.isEmpty()) return false
        return tokens1.intersect(tokens2).isNotEmpty()
    }

    private fun matchesTrackAndArtist(
        candTrack: String,
        candArtist: String,
        targetTrack: String,
        targetArtist: String
    ): Boolean {
        val normCandTrack = normalizeForMatch(candTrack)
        val normTargetTrack = normalizeForMatch(targetTrack)
        if (normCandTrack.isBlank() || normTargetTrack.isBlank()) return false

        val trackMatches = normCandTrack.contains(normTargetTrack) ||
            normTargetTrack.contains(normCandTrack) ||
            hasSignificantTokenOverlap(normCandTrack, normTargetTrack)
        if (!trackMatches) return false

        val normCandArtist = normalizeForMatch(candArtist)
        val normTargetArtist = normalizeForMatch(targetArtist)
        if (normTargetArtist.isNotBlank() && normCandArtist.isNotBlank()) {
            val artistMatches = normCandArtist.contains(normTargetArtist) ||
                normTargetArtist.contains(normCandArtist) ||
                hasSignificantTokenOverlap(normCandArtist, normTargetArtist)
            if (!artistMatches) return false
        }

        return true
    }

    private fun httpGetString(url: String, userAgent: String = USER_AGENT): String? {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .build()
            PlaybackHttpClient.client.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body.string() else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchFromLrclibGet(title: String, artist: String, durationSec: Long?): LyricsData? {
        val queryParams = StringBuilder()
        queryParams.append("track_name=").append(URLEncoder.encode(title, "UTF-8"))
        if (artist.isNotBlank()) {
            queryParams.append("&artist_name=").append(URLEncoder.encode(artist, "UTF-8"))
        }
        if (durationSec != null && durationSec > 0) {
            queryParams.append("&duration=").append(durationSec)
        }
        val jsonStr = httpGetString("$LRCLIB_BASE_URL/get?$queryParams") ?: return null
        return parseLrclibResponse(jsonStr, title, artist)
    }

    private fun fetchFromLrclibSearch(title: String, artist: String, durationSec: Long? = null): LyricsData? {
        val query = if (artist.isNotBlank()) "$artist $title" else title
        val jsonStr = httpGetString("$LRCLIB_BASE_URL/search?q=" + URLEncoder.encode(query, "UTF-8")) ?: return null
        return runCatching {
            val array = JSONArray(jsonStr)
            var fallbackPlain: LyricsData? = null

            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                if (item.optBoolean("instrumental", false)) continue

                val candTrack = item.optString("trackName", "")
                val candArtist = item.optString("artistName", "")
                if (!matchesTrackAndArtist(candTrack, candArtist, title, artist)) continue

                val candDuration = item.optLong("duration", 0L)
                if (durationSec != null && durationSec > 0 && candDuration > 0) {
                    if (abs(candDuration - durationSec) > 20) continue
                }

                val synced = item.optString("syncedLyrics", "").takeIf { it.isNotBlank() }
                val plain = item.optString("plainLyrics", "").takeIf { it.isNotBlank() }
                if (synced != null) {
                    val lines = LrcParser.parse(synced)
                    if (lines.isNotEmpty()) {
                        return@runCatching LyricsData(
                            title = title,
                            artist = artist,
                            lines = lines,
                            plainLyrics = plain ?: synced,
                            isSynced = true,
                            source = "LRCLIB"
                        )
                    }
                }
                if (fallbackPlain == null && plain != null) {
                    fallbackPlain = LyricsData(
                        title = title,
                        artist = artist,
                        lines = emptyList(),
                        plainLyrics = plain,
                        isSynced = false,
                        source = "LRCLIB"
                    )
                }
            }
            fallbackPlain
        }.getOrNull()
    }

    private fun parseLrclibResponse(jsonStr: String, defaultTitle: String, defaultArtist: String): LyricsData? {
        return runCatching {
            val json = JSONObject(jsonStr)
            val synced = json.optString("syncedLyrics", "").takeIf { it.isNotBlank() }
            val plain = json.optString("plainLyrics", "").takeIf { it.isNotBlank() }
            if (synced.isNullOrBlank() && plain.isNullOrBlank()) return null

            val lines = synced?.let { LrcParser.parse(it) } ?: emptyList()
            LyricsData(
                title = defaultTitle,
                artist = defaultArtist,
                lines = lines,
                plainLyrics = plain ?: synced,
                isSynced = lines.isNotEmpty(),
                source = "LRCLIB"
            )
        }.getOrNull()
    }

    // ── Musixmatch API ──

    private fun getMusixmatchToken(forceRefresh: Boolean = false): String? {
        if (!forceRefresh) {
            cachedMusixmatchToken?.let { return it }
            val prefs = appContext.getSharedPreferences("lyrics_prefs", Context.MODE_PRIVATE)
            val savedToken = SecurePrefsHelper.getSecret(prefs, "musixmatch_token")
            if (!savedToken.isNullOrBlank()) {
                cachedMusixmatchToken = savedToken
                return savedToken
            }
        }

        val jsonStr = httpGetString(
            "$MUSIXMATCH_BASE_URL/token.get?app_id=$MUSIXMATCH_APP_ID",
            userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64)"
        ) ?: return null

        return runCatching {
            val json = JSONObject(jsonStr)
            val token = json.optJSONObject("message")
                ?.optJSONObject("body")
                ?.optString("user_token")
                ?.takeIf { it.isNotBlank() && it != "UpgradeOnly" }
            if (!token.isNullOrBlank()) {
                val prefs = appContext.getSharedPreferences("lyrics_prefs", Context.MODE_PRIVATE)
                SecurePrefsHelper.putSecret(prefs, "musixmatch_token", token)
                cachedMusixmatchToken = token
                token
            } else null
        }.getOrNull()
    }

    private data class MusixmatchResult(
        val synced: LyricsData?,
        val plainText: String?
    )

    private fun fetchMusixmatch(title: String, artist: String, retriedToken: Boolean = false): MusixmatchResult? {
        val token = getMusixmatchToken() ?: return null
        val searchUrl = "$MUSIXMATCH_BASE_URL/track.search?q_track=" +
            URLEncoder.encode(title, "UTF-8") +
            "&q_artist=" + URLEncoder.encode(artist, "UTF-8") +
            "&page_size=1&page=1&s_track_rating=desc&app_id=$MUSIXMATCH_APP_ID&usertoken=$token"

        val searchJsonStr = httpGetString(searchUrl, "Mozilla/5.0 (Windows NT 10.0; Win64; x64)") ?: return null
        return runCatching {
            val searchJson = JSONObject(searchJsonStr)
            val statusCode = searchJson.optJSONObject("message")?.optJSONObject("header")?.optInt("status_code", 200) ?: 200
            if ((statusCode == 401 || statusCode == 402) && !retriedToken) {
                cachedMusixmatchToken = null
                val prefs = appContext.getSharedPreferences("lyrics_prefs", Context.MODE_PRIVATE)
                SecurePrefsHelper.putSecret(prefs, "musixmatch_token", null)
                getMusixmatchToken(forceRefresh = true)
                return@runCatching fetchMusixmatch(title, artist, retriedToken = true)
            }

            val trackList = searchJson.optJSONObject("message")
                ?.optJSONObject("body")
                ?.optJSONArray("track_list") ?: return@runCatching null
            if (trackList.length() == 0) return@runCatching null

            val trackObj = trackList.getJSONObject(0).optJSONObject("track") ?: return@runCatching null
            val candTrack = trackObj.optString("track_name", "")
            val candArtist = trackObj.optString("artist_name", "")
            if (!matchesTrackAndArtist(candTrack, candArtist, title, artist)) return@runCatching null

            val trackId = trackObj.optLong("track_id", 0L)
            if (trackId == 0L) return@runCatching null
            val hasSubtitles = trackObj.optInt("has_subtitles", 0) == 1

            var syncedData: LyricsData? = null
            if (hasSubtitles) {
                val subUrl = "$MUSIXMATCH_BASE_URL/track.subtitle.get?track_id=$trackId&subtitle_format=lrc&app_id=$MUSIXMATCH_APP_ID&usertoken=$token"
                val subJsonStr = httpGetString(subUrl, "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                if (subJsonStr != null) {
                    val lrcBody = JSONObject(subJsonStr).optJSONObject("message")
                        ?.optJSONObject("body")
                        ?.optJSONObject("subtitle")
                        ?.optString("subtitle_body", "")
                    if (!lrcBody.isNullOrBlank()) {
                        val lines = LrcParser.parse(lrcBody)
                        if (lines.isNotEmpty()) {
                            syncedData = LyricsData(
                                title = title,
                                artist = artist,
                                lines = lines,
                                plainLyrics = lrcBody,
                                isSynced = true,
                                source = "Musixmatch"
                            )
                        }
                    }
                }
            }

            if (syncedData != null) {
                return@runCatching MusixmatchResult(synced = syncedData, plainText = syncedData.plainLyrics)
            }

            val lyricsUrl = "$MUSIXMATCH_BASE_URL/track.lyrics.get?track_id=$trackId&app_id=$MUSIXMATCH_APP_ID&usertoken=$token"
            val lyrJsonStr = httpGetString(lyricsUrl, "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            val plain = lyrJsonStr?.let {
                JSONObject(it).optJSONObject("message")?.optJSONObject("body")?.optJSONObject("lyrics")
                    ?.optString("lyrics_body", "")?.takeIf { text -> text.isNotBlank() }
            }
            MusixmatchResult(synced = null, plainText = plain)
        }.getOrNull()
    }

    // ── Caché en disco ──

    private fun getFromDiskCache(cacheKey: String, title: String, artist: String): LyricsData? {
        return runCatching {
            val file = File(getCacheDir(), "$cacheKey.json")
            if (!file.exists() || !file.canRead()) return null

            val json = JSONObject(file.readText())
            val synced = json.optString("syncedLrc", "").takeIf { it.isNotBlank() }
            val plain = json.optString("plainLyrics", "").takeIf { it.isNotBlank() }
            val source = json.optString("source", "LRCLIB").ifBlank { "LRCLIB" }
            val lines = synced?.let { LrcParser.parse(it) } ?: emptyList()

            if (lines.isEmpty() && plain.isNullOrBlank()) return null

            LyricsData(
                title = title,
                artist = artist,
                lines = lines,
                plainLyrics = plain,
                isSynced = lines.isNotEmpty(),
                source = source
            )
        }.getOrNull()
    }

    private fun formatLinesToLrc(lines: List<LyricLine>): String {
        val sb = StringBuilder()
        lines.forEach { line ->
            val min = line.timestampMs / 60000
            val sec = (line.timestampMs % 60000) / 1000
            val hundredths = (line.timestampMs % 1000) / 10
            sb.append(String.format(Locale.US, "[%02d:%02d.%02d]%s\n", min, sec, hundredths, line.text))
        }
        return sb.toString()
    }

    private fun saveToDiskCache(cacheKey: String, data: LyricsData, localFilePath: String? = null) {
        if (data.lines.isEmpty() && data.plainLyrics.isNullOrBlank()) return
        val syncedText = if (data.lines.isNotEmpty()) formatLinesToLrc(data.lines) else ""
        val roomPayload = syncedText.ifBlank { data.plainLyrics.orEmpty() }
        if (roomPayload.isNotBlank()) {
            runCatching {
                kotlinx.coroutines.runBlocking {
                    com.frito.music.data.local.FritoDatabase.getInstance(appContext).lyricsCacheDao().upsert(
                        com.frito.music.data.local.LyricsCacheEntity(
                            cacheKey = cacheKey,
                            title = data.title,
                            artist = data.artist,
                            lyricsText = roomPayload,
                            isSynced = syncedText.isNotBlank(),
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            }
        }
        runCatching {
            val file = File(getCacheDir(), "$cacheKey.json")
            val json = JSONObject().apply {
                put("title", data.title)
                put("artist", data.artist)
                put("plainLyrics", data.plainLyrics ?: "")
                put("source", data.source)
                if (syncedText.isNotBlank()) {
                    put("syncedLrc", syncedText)
                }
            }
            file.writeText(json.toString())
        }

        // Solo guardar .lrc junto al archivo local cuando las líneas están realmente sincronizadas
        if (data.isSynced && data.lines.isNotEmpty() && !localFilePath.isNullOrBlank() && !localFilePath.startsWith("http")) {
            runCatching {
                val dotIndex = localFilePath.lastIndexOf('.')
                if (dotIndex > 0) {
                    val lrcFile = File(localFilePath.substring(0, dotIndex) + ".lrc")
                    val lrcText = formatLinesToLrc(data.lines)
                    if (lrcText.isNotBlank()) {
                        lrcFile.writeText(lrcText)
                        Log.d(TAG, "Letra sincronizada guardada en archivo local: ${lrcFile.absolutePath}")
                    }
                }
            }
        }
    }

    private fun cleanMetadata(title: String, artist: String): Pair<String, String> {
        var cleanTitle = title
            .replace(TRACK_NUM_REGEX, "")
            .replace(TITLE_NOISE_REGEX, "")
            .replace(FEAT_REGEX, "")
            .trim()

        var cleanArtist = artist
            .replace(TOPIC_SUFFIX_REGEX, "")
            .replace(VEVO_SUFFIX_REGEX, "")
            .trim()

        if (cleanArtist.equals("Artista Desconocido", ignoreCase = true) ||
            cleanArtist.equals("<unknown>", ignoreCase = true) ||
            cleanArtist.equals("Unknown Artist", ignoreCase = true)
        ) {
            cleanArtist = ""
        }

        if (cleanTitle.contains(" - ")) {
            val parts = cleanTitle.split(" - ", limit = 2)
            if (cleanArtist.isBlank() || parts[0].trim().equals(cleanArtist, ignoreCase = true)) {
                cleanArtist = parts[0].trim()
                cleanTitle = parts[1].trim()
            }
        }

        return Pair(cleanTitle, cleanArtist)
    }

    private fun getCacheDir(): File {
        val dir = File(appContext.cacheDir, "synced_lyrics")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun generateCacheKey(artist: String, title: String): String {
        val raw = "${artist.lowercase(Locale.US)}_${title.lowercase(Locale.US)}"
        val md = MessageDigest.getInstance("MD5")
        val digest = md.digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
