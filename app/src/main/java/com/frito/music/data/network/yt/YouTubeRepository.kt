package com.frito.music.data.network.yt

import com.frito.music.data.models.StreamableTrack
import com.frito.music.utils.potoken.PoTokenGenerator
import com.frito.music.utils.potoken.PoTokenResult
import com.music.innertube.NewPipeExtractor
import com.music.innertube.YouTube
import com.music.innertube.models.AlbumItem
import com.music.innertube.models.Artist
import com.music.innertube.models.ArtistItem
import com.music.innertube.models.PlaylistItem
import com.music.innertube.models.SongItem
import com.music.innertube.models.WatchEndpoint
import com.music.innertube.models.YouTubeClient
import com.music.innertube.models.YouTubeClient.Companion.ANDROID_CREATOR
import com.music.innertube.models.YouTubeClient.Companion.ANDROID_MUSIC
import com.music.innertube.models.YouTubeClient.Companion.ANDROID_TESTSUITE
import com.music.innertube.models.YouTubeClient.Companion.ANDROID_UNPLUGGED
import com.music.innertube.models.YouTubeClient.Companion.ANDROID_VR_1_43_32
import com.music.innertube.models.YouTubeClient.Companion.ANDROID_VR_1_61_48
import com.music.innertube.models.YouTubeClient.Companion.ANDROID_VR_NO_AUTH
import com.music.innertube.models.YouTubeClient.Companion.IOS
import com.music.innertube.models.YouTubeClient.Companion.IOS_MUSIC
import com.music.innertube.models.YouTubeClient.Companion.IPADOS
import com.music.innertube.models.YouTubeClient.Companion.MOBILE
import com.music.innertube.models.YouTubeClient.Companion.TVHTML5
import com.music.innertube.models.YouTubeClient.Companion.VISIONOS
import com.music.innertube.models.YouTubeClient.Companion.WEB
import com.music.innertube.models.YouTubeClient.Companion.WEB_REMIX
import com.music.innertube.models.response.PlayerResponse
import com.music.innertube.pages.AlbumPage
import com.music.innertube.pages.ArtistPage
import com.music.innertube.pages.ExplorePage
import com.music.innertube.pages.HomePage
import com.music.innertube.pages.PlaylistPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

object YouTubeRepository {

    private val poTokenGenerator = PoTokenGenerator()
    private val CODECS_REGEX = Regex("""codecs="([^"]+)"""")

    private data class CachedUrl(val url: String, val expiresAtMs: Long)
    private val streamUrlCache = ConcurrentHashMap<String, CachedUrl>()
    private val mirroredVideoIds = ConcurrentHashMap<String, String>()
    private const val STREAM_URL_TTL_MS = 4 * 60 * 60 * 1000L
    private const val STS_TTL_MS = 6 * 60 * 60 * 1000L
    private const val MAX_CACHE_ENTRIES = 250

    data class ResolvedFormatDetails(
        val videoId: String,
        val codec: String,
        val container: String,
        val bitrate: Int,
        val sampleRate: Int,
        val itag: Int?,
        val mimeType: String
    )
    private val lastResolvedFormatDetails = ConcurrentHashMap<String, ResolvedFormatDetails>()
    private val lastResolvedUrls = ConcurrentHashMap<String, String>()

    fun getResolvedFormatDetails(videoId: String): ResolvedFormatDetails? {
        return lastResolvedFormatDetails[videoId]
    }

    fun getLastResolvedUrl(videoId: String): String? {
        return lastResolvedUrls[videoId]
    }

    private fun <V> putBounded(map: ConcurrentHashMap<String, V>, key: String, value: V) {
        if (map.size >= MAX_CACHE_ENTRIES && !map.containsKey(key)) {
            val iterator = map.keys.iterator()
            var removed = 0
            while (iterator.hasNext() && removed < 32) {
                iterator.next()
                iterator.remove()
                removed++
            }
        }
        map[key] = value
    }

    /**
     * signatureTimestamp global de la sesión (viene del player JS de YouTube y
     * cambia con poca frecuencia). Se renueva cada 6 horas.
     */
    @Volatile
    private var signatureTimestampCache: Int? = null
    @Volatile
    private var signatureTimestampAtMs: Long = 0L

    private suspend fun getSignatureTimestamp(videoId: String): Int? {
        val now = System.currentTimeMillis()
        val cached = signatureTimestampCache
        if (cached != null && now - signatureTimestampAtMs < STS_TTL_MS) {
            return cached
        }
        return try {
            (PlayerCipher.signatureTimestamp() ?: NewPipeExtractor.getSignatureTimestamp(videoId).getOrNull())?.also {
                signatureTimestampCache = it
                signatureTimestampAtMs = now
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun getStreamQualityKey(): String {
        val q = appContext?.let { com.frito.music.data.preferences.StreamQualityPreferences.getQuality(it).key } ?: "high"
        val c = appContext?.let { com.frito.music.data.preferences.StreamQualityPreferences.getCodecPreference(it).key } ?: "auto"
        return "${c}_$q"
    }

    private fun getCachedStreamUrl(videoId: String): String? {
        val key = "${videoId}_${getStreamQualityKey()}"
        val entry = streamUrlCache[key] ?: streamUrlCache[videoId] ?: return null
        return if (System.currentTimeMillis() < entry.expiresAtMs) entry.url
        else {
            streamUrlCache.remove(key)
            streamUrlCache.remove(videoId)
            null
        }
    }

    /**
     * Invalida la URL cacheada de un video. Se llama cuando ExoPlayer da un
     * error de playback (p. ej. HTTP 403): la URL guardada puede estar
     * "envenenada" (bloqueada por bot-detection) y no debe reutilizarse.
     */
    fun invalidateStreamUrl(videoId: String) {
        val key = "${videoId}_${getStreamQualityKey()}"
        streamUrlCache.remove(key)
        streamUrlCache.remove(videoId)
        lastResolvedUrls.remove(videoId)
        mirroredVideoIds.remove(videoId)?.let { mirrorId ->
            if (mirrorId != videoId) {
                streamUrlCache.remove("${mirrorId}_${getStreamQualityKey()}")
                streamUrlCache.remove(mirrorId)
                lastResolvedUrls.remove(mirrorId)
            }
        }
    }

    fun clearStreamUrlCache() {
        streamUrlCache.clear()
        videoStreamUrlCache.clear()
        lastResolvedUrls.clear()
        mirroredVideoIds.clear()
        android.util.Log.i("YouTubeRepository", "Caché de URLs de streaming limpiada por cambio de calidad")
    }

    internal fun buildPlaybackProbeRange(url: String): String {
        val parsed = url.toHttpUrlOrNull() ?: return "bytes=0-0"
        val isYouTubeHost = StreamClientUtils.isYouTubeMediaHost(parsed.host)
        val clen = parsed.queryParameter("clen")?.toLongOrNull()?.takeIf { it > 0L }
        return if (isYouTubeHost && clen != null && clen > 1_100_000L) {
            "bytes=${clen - 1}-${clen - 1}"
        } else {
            "bytes=0-0"
        }
    }

    /**
     * Comprueba que una URL de stream es realmente reproducible desde este
     * dispositivo usando PlaybackHttpClient (mismo pool HTTP/2, proxy e ipVersion).
     */
    suspend fun isStreamUrlPlayable(url: String): Boolean = withContext(Dispatchers.IO) {
        val host = url.toHttpUrlOrNull()?.host.orEmpty()
        val isYouTubeHost = StreamClientUtils.isYouTubeMediaHost(host)
        val profile = StreamClientUtils.resolveRequestProfile(url)
        val probeRange = buildPlaybackProbeRange(url)
        try {
            val request = Request.Builder()
                .url(url)
                .get()
                .header("Range", probeRange)
                .build()
            PlaybackHttpClient.probeClient.newCall(request).execute().use { response ->
                val code = response.code
                android.util.Log.d(
                    "YouTubeRepository",
                    "  validación rápida host=$host client=${if (isYouTubeHost) profile.requestedClientName else "n/a"} range=$probeRange -> HTTP $code"
                )
                code in 200..299
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.d("YouTubeRepository", "  validación excepción: ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }

    // ─── Resolución de streams estilo FridaMusic ───
    private val PREFERRED_STREAM_CLIENT: YouTubeClient = IOS

    private fun isIosClient(client: YouTubeClient): Boolean =
        client == IOS || client == IOS_MUSIC || client == IPADOS || client == VISIONOS

    /**
     * Pool de clientes ordenado dinámicamente según el códec preferido del usuario.
     */
    private fun getClientsForCodec(preferredCodec: com.frito.music.data.preferences.AudioCodecPreference): List<YouTubeClient> {
        return when (preferredCodec) {
            com.frito.music.data.preferences.AudioCodecPreference.OPUS -> listOf(
                WEB_REMIX, MOBILE, ANDROID_MUSIC, ANDROID_VR_1_61_48, ANDROID_VR_NO_AUTH,
                ANDROID_VR_1_43_32, WEB, ANDROID_CREATOR, TVHTML5,
                ANDROID_UNPLUGGED, IOS_MUSIC, IOS, IPADOS, ANDROID_TESTSUITE, VISIONOS
            )
            com.frito.music.data.preferences.AudioCodecPreference.AAC -> listOf(
                WEB_REMIX, MOBILE, ANDROID_MUSIC, ANDROID_VR_1_61_48, ANDROID_VR_NO_AUTH,
                WEB, ANDROID_CREATOR, TVHTML5, IOS_MUSIC, IOS, IPADOS,
                ANDROID_VR_1_43_32, ANDROID_UNPLUGGED, ANDROID_TESTSUITE, VISIONOS
            )
            com.frito.music.data.preferences.AudioCodecPreference.AUTO -> listOf(
                WEB_REMIX, MOBILE, ANDROID_MUSIC, ANDROID_VR_1_61_48, ANDROID_VR_NO_AUTH,
                ANDROID_VR_1_43_32, WEB, ANDROID_CREATOR, TVHTML5,
                ANDROID_UNPLUGGED, IOS_MUSIC, IOS, IPADOS, ANDROID_TESTSUITE, VISIONOS
            )
        }
    }

    /** Backoff por (videoId, cliente) tras un HTTP 403: 10 minutos. */
    private const val FAILED_CLIENT_BACKOFF_MS = 10 * 60 * 1000L
    private val failedStreamClientsUntil = ConcurrentHashMap<String, Long>()

    /** Último cliente que produjo un stream reproducible (se prueba primero). */
    @Volatile
    private var lastSuccessfulClientKey: String? = null

    /** true si YouTube respondió con el desafío anti-bot ("no eres un bot") en el último intento. */
    @Volatile
    private var botCheckDetected = false

    /** Expuesto para la UI: el último fallo de resolución fue por verificación anti-bot. */
    @Volatile
    var lastFailureWasBotCheck: Boolean = false
        private set

    // Persistencia del último cliente exitoso entre sesiones: la primera
    // canción de cada sesión ya no paga la cola de clientes que fallan.
    private const val PREFS_NAME = "frito_stream_client"
    private const val KEY_LAST_CLIENT = "last_successful_client"
    private var streamPrefs: android.content.SharedPreferences? = null

    @Volatile
    private var appContext: android.content.Context? = null

    /** Carga el último cliente exitoso guardado (llamar desde Application). */
    fun init(context: android.content.Context) {
        appContext = context.applicationContext
        streamPrefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val saved = streamPrefs?.getString(KEY_LAST_CLIENT, null)
        if (!saved.isNullOrBlank() && lastSuccessfulClientKey == null) {
            val normalized = StreamClientUtils.normalizeClientKey(saved)
            if (normalized.isNotEmpty() &&
                !normalized.startsWith("ANDROID_TESTSUITE") &&
                !normalized.startsWith("IOS@") &&
                !normalized.startsWith("VISIONOS")
            ) {
                lastSuccessfulClientKey = normalized
            }
        }
    }

    /**
     * Marca un cliente como fallido (403/416) para ese video durante 10 minutos.
     * Se llama desde el manejador de errores del reproductor.
     */
    fun markStreamClientFailed(videoId: String, clientKey: String?, httpStatusCode: Int?) {
        if (httpStatusCode != 403 && httpStatusCode != 416) return
        val normalized = StreamClientUtils.normalizeClientKey(clientKey)
        if (normalized.isEmpty()) return
        putBounded(
            failedStreamClientsUntil,
            "$videoId:$normalized",
            System.currentTimeMillis() + FAILED_CLIENT_BACKOFF_MS
        )
    }

    private fun isClientTemporarilyBlocked(videoId: String, client: YouTubeClient): Boolean {
        val keys = listOf(client.clientName, StreamClientUtils.buildClientKey(client))
        return keys.any { key ->
            val mapKey = "$videoId:${StreamClientUtils.normalizeClientKey(key)}"
            val until = failedStreamClientsUntil[mapKey] ?: return@any false
            if (until <= System.currentTimeMillis()) {
                failedStreamClientsUntil.remove(mapKey)
                false
            } else {
                true
            }
        }
    }

    private suspend fun signatureTimestampFor(client: YouTubeClient, videoId: String): Int? {
        if (!client.useSignatureTimestamp) return null
        return getSignatureTimestamp(videoId)
    }

    private suspend fun poTokenFor(client: YouTubeClient, videoId: String): PoTokenResult? {
        if (!client.useWebPoTokens) return null
        // El PoToken de sesion se liga al visitorData (identidad que viaja en el
        // context del request), no al dataSyncId de la cuenta.
        val visitorData = YouTube.visitorData?.takeIf { it.isNotBlank() }
            ?: YouTube.refreshVisitorData().getOrNull()?.takeIf { it.isNotBlank() }
            ?: return null
        if (YouTube.cookie != null) {
            runCatching {
                com.frito.music.data.repository.YouTubeLoginManager.saveVisitorData(visitorData)
            }
        }
        return runCatching { poTokenGenerator.getWebClientPoToken(videoId, visitorData) }.getOrNull()
    }

    /** Ordena formatos de audio según calidad y códec seleccionados por el usuario (Alta, Normal, Baja / OPUS, AAC, Auto). */
    private fun selectAudioFormatCandidates(
        response: PlayerResponse,
    ): List<PlayerResponse.StreamingData.Format> {
        val preferredQuality = appContext?.let { com.frito.music.data.preferences.StreamQualityPreferences.getQuality(it) }
            ?: com.frito.music.data.preferences.StreamQuality.HIGH
        val preferredCodec = appContext?.let { com.frito.music.data.preferences.StreamQualityPreferences.getCodecPreference(it) }
            ?: com.frito.music.data.preferences.AudioCodecPreference.AUTO

        val formats = response.streamingData?.adaptiveFormats
            ?.asSequence()
            ?.filter { it.mimeType.startsWith("audio/") && it.bitrate > 0 }
            ?.filter { it.url != null || it.signatureCipher != null || it.cipher != null }
            ?: return emptyList()

        val comparator = when (preferredQuality) {
            com.frito.music.data.preferences.StreamQuality.HIGH -> {
                compareByDescending<PlayerResponse.StreamingData.Format> { codecRank(extractCodec(it.mimeType), it.mimeType, preferredCodec) }
                    .thenByDescending { it.bitrate }
                    .thenByDescending { it.audioSampleRate ?: 0 }
            }
            com.frito.music.data.preferences.StreamQuality.NORMAL -> {
                // Balance estándar (~128 kbps)
                compareByDescending<PlayerResponse.StreamingData.Format> { codecRank(extractCodec(it.mimeType), it.mimeType, preferredCodec) }
                    .thenBy { kotlin.math.abs(it.bitrate - 128_000) }
            }
            com.frito.music.data.preferences.StreamQuality.LOW -> {
                // Modo ahorro (~48-64 kbps Opus/AAC)
                compareByDescending<PlayerResponse.StreamingData.Format> { codecRank(extractCodec(it.mimeType), it.mimeType, preferredCodec) }
                    .thenBy { it.bitrate }
            }
        }

        val result = formats.sortedWith(comparator).toList()
        android.util.Log.i(
            "YouTubeRepository",
            "selectAudioFormatCandidates codec=$preferredCodec calidad=$preferredQuality formato=${result.firstOrNull()?.mimeType} bitrate=${result.firstOrNull()?.bitrate}"
        )
        return result
    }

    private suspend fun findUrlOrNull(
        format: PlayerResponse.StreamingData.Format,
        videoId: String,
        client: YouTubeClient,
    ): String? {
        // 1) URL directa (clientes móviles / VISIONOS)
        format.url?.let { return StreamClientUtils.patchClientVersion(it, client.clientVersion) }

        // 2) signatureCipher: descifrar con QuackJS (el parser de NewPipe ya no reconoce el player actual)
        val cipher = format.signatureCipher ?: format.cipher
        if (!cipher.isNullOrBlank()) {
            val params = parseCipherParams(cipher)
            val s = params["s"]
            val sp = params["sp"] ?: "signature"
            val url = params["url"]
            android.util.Log.i("YouTubeRepository", "cipher itag=${format.itag}: s=${!s.isNullOrBlank()} sp=$sp url=${!url.isNullOrBlank()}")
            if (!s.isNullOrBlank() && !url.isNullOrBlank()) {
                val sig = PlayerCipher.decipherSignature(s)
                if (!sig.isNullOrBlank()) {
                    val withSig = appendQueryParam(url, sp, sig)
                    val withN = PlayerCipher.transformN(withSig)
                    return StreamClientUtils.patchClientVersion(withN, client.clientVersion)
                }
            }
        }

        // 3) Fallback: NewPipeExtractor
        val np = NewPipeExtractor.getStreamUrl(format, videoId) ?: return null
        return StreamClientUtils.patchClientVersion(np, client.clientVersion)
    }

    private fun parseCipherParams(cipher: String): Map<String, String> {
        val out = HashMap<String, String>()
        cipher.split('&').forEach { pair ->
            val i = pair.indexOf('=')
            if (i > 0) {
                out[android.net.Uri.decode(pair.substring(0, i))] =
                    android.net.Uri.decode(pair.substring(i + 1))
            }
        }
        return out
    }

    private fun appendQueryParam(url: String, key: String, value: String): String {
        val sep = if (url.contains('?')) "&" else "?"
        return "$url$sep$key=${android.net.Uri.encode(value)}"
    }

    private fun extractCodec(mimeType: String): String? =
        CODECS_REGEX
            .find(mimeType)
            ?.groupValues
            ?.getOrNull(1)
            ?.substringBefore(',')
            ?.trim()

    private fun codecRank(codec: String?, mimeType: String, preferredCodec: com.frito.music.data.preferences.AudioCodecPreference): Int {
        val isOpus = (codec != null && codec.contains("opus", ignoreCase = true)) || mimeType.contains("opus", ignoreCase = true) || mimeType.contains("webm", ignoreCase = true)
        val isAac = (codec != null && (codec.contains("mp4a", ignoreCase = true) || codec.contains("aac", ignoreCase = true))) || mimeType.contains("mp4", ignoreCase = true)

        return when (preferredCodec) {
            com.frito.music.data.preferences.AudioCodecPreference.AAC -> {
                when {
                    isAac -> 20
                    isOpus -> 5
                    else -> 1
                }
            }
            com.frito.music.data.preferences.AudioCodecPreference.OPUS -> {
                when {
                    isOpus -> 20
                    isAac -> 5
                    else -> 1
                }
            }
            com.frito.music.data.preferences.AudioCodecPreference.AUTO -> {
                when {
                    isOpus -> 10
                    isAac -> 9
                    else -> 1
                }
            }
        }
    }

    /** Descarta formatos de vista previa (duración muy inferior a la esperada). */
    private fun isLikelyPreview(
        format: PlayerResponse.StreamingData.Format,
        expectedDurationMs: Long,
    ): Boolean {
        val approximate = format.approxDurationMs?.toLongOrNull() ?: return false
        if (expectedDurationMs < 90_000L) return false
        return approximate in 1L..minOf(90_000L, expectedDurationMs * 9L / 10L)
    }

    /**
     * Descarta previews/samples cortos (p. ej. los ~7 s que YouTube devuelve
     * para contenido con restricción de edad): compara la duración real de la
     * URL (dur) o su tamaño (clen) contra la duración esperada del video. Sin
     * esto, una preview pasa la validación de 1 byte, suena unos segundos y
     * luego revienta con 416/EOF.
     */
    private fun isPreviewByLength(
        url: String,
        format: PlayerResponse.StreamingData.Format,
        expectedDurationMs: Long?,
    ): Boolean {
        if (expectedDurationMs == null || expectedDurationMs < 90_000L) return false
        val threshold = minOf(90_000L, expectedDurationMs * 9L / 10L)
        val uri = runCatching { android.net.Uri.parse(url) }.getOrNull() ?: return false
        val urlDurationSeconds = uri.getQueryParameter("dur")?.toDoubleOrNull()
        if (urlDurationSeconds != null && urlDurationSeconds > 0) {
            return urlDurationSeconds * 1000.0 < threshold
        }
        val contentLength = uri.getQueryParameter("clen")?.toLongOrNull()?.takeIf { it > 0 } ?: return false
        if (format.bitrate <= 0) return false
        val impliedDurationMs = contentLength * 8000L / format.bitrate
        return impliedDurationMs < threshold
    }

    suspend fun search(query: String): Result<List<StreamableTrack>> = runCatching {
        val result = YouTube.search(query, YouTube.SearchFilter.FILTER_SONG)
        result.getOrThrow().items.filterIsInstance<SongItem>().map { song ->
            registerVideoType(song.id, song.musicVideoType)
            StreamableTrack(
                videoId = song.id,
                title = song.title,
                artist = song.artists.joinToString(", ") { it.name },
                album = song.album?.name,
                durationMs = song.duration?.times(1000L) ?: 0L,
                thumbnailUrl = song.thumbnail
            )
        }
    }

    suspend fun searchArtists(query: String): Result<List<ArtistItem>> = runCatching {
        val result = YouTube.search(query, YouTube.SearchFilter.FILTER_ARTIST)
        result.getOrThrow().items.filterIsInstance<ArtistItem>()
    }

    suspend fun searchPlaylists(query: String): Result<List<PlaylistItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val featured = YouTube.search(query, YouTube.SearchFilter.FILTER_FEATURED_PLAYLIST)
                .getOrNull()?.items?.filterIsInstance<PlaylistItem>().orEmpty()
            val community = YouTube.search(query, YouTube.SearchFilter.FILTER_COMMUNITY_PLAYLIST)
                .getOrNull()?.items?.filterIsInstance<PlaylistItem>().orEmpty()
            (featured + community).distinctBy { it.id }
        }
    }

    suspend fun getArtistDetails(browseId: String): Result<ArtistPage> = runCatching {
        YouTube.artist(browseId).getOrThrow()
    }

    suspend fun getAlbumDetails(browseId: String): Result<AlbumPage> = runCatching {
        val album = YouTube.album(browseId).getOrThrow()
        album.songs.forEach { registerVideoType(it.id, it.musicVideoType) }
        album
    }

    suspend fun getHome(): Result<HomePage> = runCatching {
        YouTube.home().getOrThrow()
    }

    suspend fun getExplore(): Result<ExplorePage> = runCatching {
        YouTube.explore().getOrThrow()
    }

    suspend fun getArtistVideos(artistName: String): Result<List<SongItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val result = YouTube.search("$artistName official music video", YouTube.SearchFilter.FILTER_VIDEO).getOrNull()
            val songs = result?.items?.filterIsInstance<SongItem>().orEmpty()
            songs.forEach { registerVideoType(it.id, "MUSIC_VIDEO_TYPE_OMV") }
            songs.take(15)
        }
    }

    /**
     * Obtiene álbumes y singles de los artistas preferidos del usuario en base a su historial y favoritos.
     */
    suspend fun getPersonalizedAlbums(
        artistNames: List<String>,
        artistIds: Map<String, String> = emptyMap()
    ): Result<List<AlbumItem>> = withContext(Dispatchers.IO) {
        runCatching {
            coroutineScope {
                artistNames.take(5).map { artistName ->
                    async {
                        val artistId = artistIds[artistName.lowercase()]
                        if (!artistId.isNullOrBlank()) {
                            YouTube.artist(artistId).getOrNull()?.sections
                                ?.filter { s ->
                                    val t = s.title.lowercase()
                                    t.contains("álbum") || t.contains("album") || t.contains("single") || t.contains("sencillo")
                                }
                                ?.flatMap { it.items }
                                ?.filterIsInstance<AlbumItem>()
                                ?.take(2)
                                .orEmpty()
                        } else {
                            YouTube.search(artistName, YouTube.SearchFilter.FILTER_ALBUM).getOrNull()
                                ?.items?.filterIsInstance<AlbumItem>()?.take(2).orEmpty()
                        }
                    }
                }.awaitAll().flatten().distinctBy { it.browseId }
            }
        }
    }

    /**
     * Obtiene videos musicales oficiales de los artistas preferidos del usuario.
     */
    suspend fun getPersonalizedVideos(artistNames: List<String>): Result<List<SongItem>> = withContext(Dispatchers.IO) {
        runCatching {
            coroutineScope {
                artistNames.take(5).map { artistName ->
                    async {
                        getArtistVideos(artistName).getOrDefault(emptyList()).take(3)
                    }
                }.awaitAll().flatten().distinctBy { it.id }.also { videos ->
                    videos.forEach { registerVideoType(it.id, "MUSIC_VIDEO_TYPE_OMV") }
                }
            }
        }
    }

    suspend fun getNewMusicVideos(): Result<List<SongItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val result = YouTube.search("videos musicales nuevos oficiales", YouTube.SearchFilter.FILTER_VIDEO).getOrNull()
            val songs = result?.items?.filterIsInstance<SongItem>().orEmpty()
            songs.forEach { registerVideoType(it.id, "MUSIC_VIDEO_TYPE_OMV") }
            songs.take(20)
        }
    }

    suspend fun searchMusicVideos(query: String): Result<List<SongItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val result = YouTube.search(query, YouTube.SearchFilter.FILTER_VIDEO).getOrNull()
            val songs = result?.items?.filterIsInstance<SongItem>().orEmpty()
            songs.forEach { registerVideoType(it.id, "MUSIC_VIDEO_TYPE_OMV") }
            songs
        }
    }


    /**
     * Historial de reproducción de la cuenta (requiere sesión).
     * Devuelve las canciones escuchadas recientemente, aplanadas y sin duplicados.
     * Es la base de la sección "Escuchado recientemente" del home de Stream.
     */
    suspend fun getMusicHistory(): Result<List<SongItem>> = runCatching {
        val page = YouTube.musicHistory().getOrThrow()
        val songs = page.sections.orEmpty()
            .flatMap { it.songs }
            .distinctBy { it.id }
        songs.forEach { registerVideoType(it.id, it.musicVideoType) }
        songs
    }

    /**
     * Identifica la entrada "Música que te gustó" / "Liked songs" dentro de la
     * librería. Es una playlist AUTOGENERADA (no una playlist del usuario).
     *
     * Señales (cualquiera de ellas vale):
     *  - id empieza por "RDCLAK5uy" (prefijo estándar de la playlist de likes)
     *  - id == "FEmusic_liked_songs"
     *  - título contiene "gustó" / "liked" / "likes"
     *  - subtítulo dice "Playlist autogenerada" / "Auto-generated playlist"
     */
    private fun isLikedSongsEntry(item: PlaylistItem): Boolean {
        val cleanId = item.id.removePrefix("VL")
        // Las playlists del usuario (PL...) y playlists editoriales/mix (RDCLAK5uy...) NUNCA son Me Gusta
        if (cleanId.startsWith("PL") || cleanId.startsWith("RDCLAK5uy")) {
            return false
        }
        val byId = item.id == "FEmusic_liked_songs" || cleanId == "LM" || cleanId == "LL"
        val byTitle = item.title.contains("gustó", ignoreCase = true) ||
            item.title.contains("liked", ignoreCase = true) ||
            item.title.contains("likes", ignoreCase = true)
        val bySubtitle = item.songCountText?.contains("autogenerada", ignoreCase = true) == true ||
            item.songCountText?.contains("auto-generated", ignoreCase = true) == true
        return byId || byTitle || bySubtitle
    }

    /**
     * Canciones "Me gusta" de la cuenta de YouTube Music.
     *
     * NO usamos el browseId "FEmusic_liked_songs" directamente: con el cliente
     * WEB_REMIX devuelve HTTP 400 INVALID_ARGUMENT. En su lugar localizamos la
     * entrada "Música que te gustó" dentro de la librería (FEmusic_liked_playlists)
     * y abrimos su playlistId real con YouTube.playlist(), que sí funciona.
     */
    suspend fun getLikedSongs(): Result<List<SongItem>> = runCatching {
        val page = YouTube.library("FEmusic_liked_playlists").getOrThrow()
        val playlistItems = page.items.filterIsInstance<PlaylistItem>()
        android.util.Log.d("FritoLikes", "Entradas de librería: ${playlistItems.map { "id=${it.id} | titulo=${it.title} | sub=${it.songCountText}" }}")

        val likedEntry = playlistItems.firstOrNull { isLikedSongsEntry(it) }
        android.util.Log.d("FritoLikes", "Entrada de likes detectada: ${likedEntry?.id} (play=${likedEntry?.playEndpoint?.playlistId}, shuffle=${likedEntry?.shuffleEndpoint?.playlistId})")

        // Cadena de fallback para obtener el playlistId real de los likes
        val likedPlaylistId = likedEntry?.playEndpoint?.playlistId
            ?: likedEntry?.shuffleEndpoint?.playlistId
            ?: likedEntry?.id?.takeIf { !it.startsWith("FEmusic_") }
        if (likedPlaylistId.isNullOrEmpty()) {
            throw Exception("No se encontró tu lista de Me gusta")
        }
        android.util.Log.d("FritoLikes", "Abriendo playlist de likes: $likedPlaylistId")
        YouTube.playlist(likedPlaylistId).getOrThrow().songs
    }

    /**
     * Playlists guardadas de la cuenta de YouTube Music.
     * Se excluye la entrada "Música que te gustó" (autogenerada): no es una
     * playlist real, son los favoritos y tienen su propia sección.
     */
    suspend fun getLikedPlaylists(): Result<List<PlaylistItem>> = runCatching {
        val page = YouTube.library("FEmusic_liked_playlists").getOrThrow()
        val remote = page.items
            .filterIsInstance<PlaylistItem>()
            .filterNot { isLikedSongsEntry(it) }
        remote.forEach { pl ->
            if (pl.id.removePrefix("VL").startsWith("PL")) {
                com.frito.music.data.repository.MigratedPlaylistsManager.save(pl)
            }
        }
        val localMigrated = com.frito.music.data.repository.MigratedPlaylistsManager.getAll()
        (localMigrated + remote).distinctBy { it.id.removePrefix("VL") }
    }

    /**
     * Resolución secuencial estilo FridaMusic:
     *  · Empieza por el último cliente exitoso (memoria de sesión).
     *  · Salta clientes con backoff activo (403 reciente para ese video).
     *  · PoToken y signatureTimestamp POR CLIENTE.
     *  · Selección de formato: URL directa > bitrate > códec, sin previews.
     *  · Valida CADA URL con su perfil real (UA/Origin/Referer) antes de
     *    entregarla al reproductor — así nunca llega una URL muerta.
     */
    private data class ResolvedRemoteResult(val url: String, val expiresAtMs: Long)

    private data class ClientResolutionMatch(
        val client: YouTubeClient,
        val format: PlayerResponse.StreamingData.Format,
        val url: String,
        val expiresInSeconds: Int
    )

    private suspend fun tryResolveWithClient(
        videoId: String,
        client: YouTubeClient
    ): ClientResolutionMatch? {
        // WEB_REMIX: PoToken de la pagina real (PagePoToken) con SU visitorData y version de cliente.
        val pageToken = if (client.clientName == "WEB_REMIX") {
            com.frito.music.utils.potoken.PagePoToken.forClient("WEB_REMIX")?.mint(videoId)
        } else null
        val effectiveClient = client
        val poToken = if (pageToken != null) {
            PoTokenResult(pageToken.token, pageToken.token)
        } else {
            poTokenFor(client, videoId)
        }
        val response = YouTube.player(
            videoId = videoId,
            playlistId = null,
            client = effectiveClient,
            signatureTimestamp = signatureTimestampFor(effectiveClient, videoId),
            poToken = poToken?.playerRequestPoToken,
            visitorDataOverride = pageToken?.visitorData
        ).getOrNull()
        if (response == null) {
            android.util.Log.d("YouTubeRepository", "  ${client.clientName}@${client.clientVersion}: sin respuesta /player")
            return null
        }

        if (response.playabilityStatus.status != "OK") {
            val reason = response.playabilityStatus.reason.orEmpty()
            if (reason.contains("no eres un bot", ignoreCase = true) ||
                reason.contains("not a bot", ignoreCase = true)
            ) {
                botCheckDetected = true
            }
            android.util.Log.d(
                "YouTubeRepository",
                "  ${client.clientName}: status=${response.playabilityStatus.status} reason=$reason"
            )
            return null
        }
        val expiresInSeconds = response.streamingData?.expiresInSeconds
        if (expiresInSeconds == null) {
            android.util.Log.d("YouTubeRepository", "  ${client.clientName}: sin streamingData")
            return null
        }

        // Registrar tipo de video para auto-priorización inteligente
        response.videoDetails?.musicVideoType?.let { registerVideoType(videoId, it) }

        val expectedDurationMs = response.videoDetails?.lengthSeconds?.toLongOrNull()?.times(1000L)
        for (format in selectAudioFormatCandidates(response).take(3)) {
            if (expectedDurationMs != null && isLikelyPreview(format, expectedDurationMs)) continue

            val baseUrl = findUrlOrNull(format, videoId, client)
            if (baseUrl == null) {
                android.util.Log.d("YouTubeRepository", "  ${client.clientName} itag=${format.itag}: sin URL (cipher falló)")
                continue
            }
            var candidateUrl: String = baseUrl
            poToken?.streamingDataPoToken?.takeIf { client.useWebPoTokens }?.let {
                candidateUrl = StreamClientUtils.appendPoToken(candidateUrl, it)
            }

            if (isPreviewByLength(candidateUrl, format, expectedDurationMs)) {
                android.util.Log.d(
                    "YouTubeRepository",
                    "  ${client.clientName} itag=${format.itag}: descartada (preview por duración/tamaño)"
                )
                continue
            }

            if (!isStreamUrlPlayable(candidateUrl)) {
                android.util.Log.d("YouTubeRepository", "  ${client.clientName} itag=${format.itag}: URL rechazada en validación")
                continue
            }

            return ClientResolutionMatch(client, format, candidateUrl, expiresInSeconds)
        }
        return null
    }

    private fun commitResolvedMatch(videoId: String, match: ClientResolutionMatch): ResolvedRemoteResult {
        val client = match.client
        val format = match.format
        val candidateUrl = match.url

        lastSuccessfulClientKey = StreamClientUtils.buildClientKey(client)
        streamPrefs?.edit()?.putString(KEY_LAST_CLIENT, lastSuccessfulClientKey)?.apply()
        val rawCodec = extractCodec(format.mimeType)?.uppercase() ?: ""
        val cleanCodec = when {
            rawCodec.contains("OPUS") || format.mimeType.contains("opus", ignoreCase = true) -> "OPUS"
            rawCodec.contains("MP4A") || rawCodec.contains("AAC") || format.mimeType.contains("mp4", ignoreCase = true) -> "AAC"
            else -> rawCodec.ifBlank { "AUDIO" }
        }
        val container = if (format.mimeType.contains("webm", ignoreCase = true)) "WebM" else "M4A"
        putBounded(
            lastResolvedFormatDetails,
            videoId,
            ResolvedFormatDetails(
                videoId = videoId,
                codec = cleanCodec,
                container = container,
                bitrate = format.bitrate,
                sampleRate = format.audioSampleRate ?: 44100,
                itag = format.itag,
                mimeType = format.mimeType
            )
        )
        putBounded(lastResolvedUrls, videoId, candidateUrl)
        val ttlMs = (match.expiresInSeconds.toLong() * 1000L - 120_000L).coerceIn(60_000L, STREAM_URL_TTL_MS)
        android.util.Log.i(
            "YouTubeRepository",
            "resolved videoId=$videoId client=${client.clientName}@${client.clientVersion} itag=${format.itag} codec=$cleanCodec bitrate=${format.bitrate}"
        )
        return ResolvedRemoteResult(candidateUrl, System.currentTimeMillis() + ttlMs)
    }

    internal suspend fun <T : Any> raceHedged(
        hedgeDelayMs: Long = 450L,
        primary: suspend () -> T?,
        hedges: List<suspend () -> T?>
    ): T? {
        if (hedges.isEmpty()) {
            return try {
                primary()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        return coroutineScope {
            val totalTasks = 1 + hedges.size
            val resultChannel = Channel<T?>(capacity = totalTasks)
            val primaryFailed = CompletableDeferred<Unit>()

            val primaryJob = launch {
                val match = try {
                    primary()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (match == null) {
                    primaryFailed.complete(Unit)
                }
                resultChannel.trySend(match)
            }

            val hedgeJob = launch {
                withTimeoutOrNull(hedgeDelayMs) {
                    primaryFailed.await()
                }
                for (hedge in hedges) {
                    launch {
                        val match = try {
                            hedge()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        resultChannel.trySend(match)
                    }
                }
            }

            var winner: T? = null
            try {
                for (i in 0 until totalTasks) {
                    val candidate = resultChannel.receive()
                    if (candidate != null) {
                        winner = candidate
                        primaryJob.cancel()
                        hedgeJob.cancel()
                        break
                    }
                }
            } finally {
                primaryJob.cancel()
                hedgeJob.cancel()
                resultChannel.close()
            }
            winner
        }
    }

    private suspend fun resolveRemote(videoId: String): ResolvedRemoteResult? {
        botCheckDetected = false
        val isLoggedIn = !YouTube.cookie.isNullOrBlank()
        val preferredCodec = appContext?.let { com.frito.music.data.preferences.StreamQualityPreferences.getCodecPreference(it) }
            ?: com.frito.music.data.preferences.AudioCodecPreference.AUTO

        val ordered = getClientsForCodec(preferredCodec)
        val available = ordered.filterNot { isClientTemporarilyBlocked(videoId, it) }

        val remembered = lastSuccessfulClientKey
        // Si el usuario configuró OPUS, no empezar con un cliente iOS que no soporta Opus
        val initialClient = available.firstOrNull { client ->
            (!client.loginRequired || isLoggedIn) &&
                StreamClientUtils.buildClientKey(client) == remembered &&
                (preferredCodec != com.frito.music.data.preferences.AudioCodecPreference.OPUS || !isIosClient(client))
        } ?: available.firstOrNull { client ->
            (!client.loginRequired || isLoggedIn) &&
                (preferredCodec != com.frito.music.data.preferences.AudioCodecPreference.OPUS || !isIosClient(client))
        } ?: available.firstOrNull { !it.loginRequired || isLoggedIn } ?: ordered.first()

        val eligibleClients = buildList {
            add(initialClient)
            addAll(available)
        }.distinct().filter { !it.loginRequired || isLoggedIn }

        android.util.Log.i(
            "YouTubeRepository",
            "resolveRemote videoId=$videoId codec=$preferredCodec loggedIn=$isLoggedIn clientes=${eligibleClients.size} inicial=${initialClient.clientName} recordado=$remembered"
        )

        if (eligibleClients.isEmpty()) return null

        val primary = eligibleClients.first()
        val hedges = eligibleClients.drop(1).take(2)

        val hedgedWinner = raceHedged(
            hedgeDelayMs = 450L,
            primary = { tryResolveWithClient(videoId, primary) },
            hedges = hedges.map { hedgeClient ->
                { tryResolveWithClient(videoId, hedgeClient) }
            }
        )

        if (hedgedWinner != null) {
            return commitResolvedMatch(videoId, hedgedWinner)
        }

        // Si YouTube ya pidió verificación anti-bot, no gastar los 12 clientes restantes:
        // el llamador rota el visitorData y reintenta.
        if (botCheckDetected) {
            android.util.Log.w("YouTubeRepository", "resolveRemote: bot-check detectado; corto la cascada para rotar visitorData ($videoId)")
            return null
        }

        for (client in eligibleClients.drop(1 + hedges.size)) {
            tryResolveWithClient(videoId, client)?.let {
                return commitResolvedMatch(videoId, it)
            }
            if (botCheckDetected) {
                android.util.Log.w("YouTubeRepository", "resolveRemote: bot-check detectado a mitad de cascada; corto ($videoId)")
                return null
            }
        }

        android.util.Log.w("YouTubeRepository", "resolveRemote SIN ÉXITO videoId=$videoId (${eligibleClients.size} clientes probados)")
        return null
    }

    suspend fun getStreamUrl(videoId: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            lastFailureWasBotCheck = false
            val mirrorId = mirroredVideoIds[videoId]
            if (!mirrorId.isNullOrBlank() && mirrorId != videoId) {
                getCachedStreamUrl(mirrorId)?.let { return@runCatching it }
                val mirrorResolved = resolveRemote(mirrorId)
                if (mirrorResolved != null) {
                    val mirrorKey = "${mirrorId}_${getStreamQualityKey()}"
                    putBounded(streamUrlCache, mirrorKey, CachedUrl(mirrorResolved.url, mirrorResolved.expiresAtMs))
                    return@runCatching mirrorResolved.url
                }
                mirroredVideoIds.remove(videoId, mirrorId)
            }

            getCachedStreamUrl(videoId)?.let { return@runCatching it }

            var resolved = resolveRemote(videoId)

            // Anti bot-check: si la cascada falla (con o sin sesion), rotar el
            // visitorData (identidad con la que YouTube evalua la sesion),
            // persistirlo en el perfil activo y reintentar una vez.
            if (resolved == null) {
                val rotated = YouTube.refreshVisitorData().getOrNull()
                if (!rotated.isNullOrBlank()) {
                    lastSuccessfulClientKey = null
                    if (YouTube.cookie != null) {
                        runCatching {
                            com.frito.music.data.repository.YouTubeLoginManager.saveVisitorData(rotated)
                        }
                    }
                    android.util.Log.i(
                        "YouTubeRepository",
                        "visitorData rotado (conSesion=${YouTube.cookie != null}); reintentando $videoId"
                    )
                    resolved = resolveRemote(videoId)
                }
            }

            if (resolved != null) {
                val cacheKey = "${videoId}_${getStreamQualityKey()}"
                putBounded(streamUrlCache, cacheKey, CachedUrl(resolved.url, resolved.expiresAtMs))
                return@runCatching resolved.url
            }

            // Fallback final NewPipe directo
            resolvePlayableNewPipeUrl(videoId)?.let { return@runCatching it }

            lastFailureWasBotCheck = botCheckDetected
            throw Exception("No se pudo resolver el stream con ningún cliente")
        }
    }

    private suspend fun resolvePlayableNewPipeUrl(videoId: String): String? {
        for ((_, candidateUrl) in NewPipeExtractor.newPipePlayer(videoId).take(6)) {
            if (candidateUrl.isNotBlank() && isStreamUrlPlayable(candidateUrl)) {
                val cacheKey = "${videoId}_${getStreamQualityKey()}"
                putBounded(lastResolvedUrls, videoId, candidateUrl)
                putBounded(streamUrlCache, cacheKey, CachedUrl(candidateUrl, System.currentTimeMillis() + STREAM_URL_TTL_MS))
                return candidateUrl
            }
        }
        return null
    }

    private val MIRROR_DIACRITICS_REGEX = Regex("""\p{InCombiningDiacriticalMarks}+""")
    private val MIRROR_NON_ALNUM_REGEX = Regex("""[^\p{L}\p{Nd}\s]""")
    private val MIRROR_WHITESPACE_REGEX = Regex("""\s+""")
    private val MIRROR_BRACKETS_REGEX = Regex("""\(.*?\)|\[.*?\]""")
    private val MIRROR_REJECT_TERMS = listOf(
        "karaoke", "instrumental", "slowed", "nightcore", "sped up", "8d",
        "tutorial", "reaction", "tribute", "piano cover", "guitar cover", "bass cover", "drum cover"
    )
    private val MIRROR_SECONDARY_PENALTY_TERMS = listOf(
        "live", "concert", "en vivo", "acoustic", "acustico", "acústico", "remix", "cover"
    )
    private val MIRROR_ARTIST_STOP_WORDS = setOf(
        "the", "and", "los", "las", "del", "con", "feat", "for", "featuring"
    )

    private fun normalizeMirrorText(text: String): String {
        val folded = Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(MIRROR_DIACRITICS_REGEX, "")
        return folded.lowercase(Locale.US)
            .replace(MIRROR_BRACKETS_REGEX, " ")
            .replace(MIRROR_NON_ALNUM_REGEX, " ")
            .replace(MIRROR_WHITESPACE_REGEX, " ")
            .trim()
    }

    internal fun rankMirrorCandidates(
        originalVideoId: String,
        title: String,
        artist: String,
        expectedDurationMs: Long,
        candidates: List<StreamableTrack>
    ): List<StreamableTrack> {
        val targetTitleNorm = normalizeMirrorText(title)
        val targetArtistNorm = normalizeMirrorText(artist)
        if (targetTitleNorm.isBlank()) return emptyList()

        val targetRawLower = title.lowercase(Locale.US)
        val artistTokens = targetArtistNorm.split(" ")
            .filter { it.length > 2 && it !in MIRROR_ARTIST_STOP_WORDS }

        val minDurationMs = if (expectedDurationMs >= 45_000L) {
            maxOf(45_000L, expectedDurationMs * 65L / 100L)
        } else 0L
        val maxDurationMs = if (expectedDurationMs >= 45_000L) {
            maxOf(expectedDurationMs * 145L / 100L, expectedDurationMs + 90_000L)
        } else Long.MAX_VALUE

        return candidates
            .asSequence()
            .filter { it.videoId.isNotBlank() && it.videoId != originalVideoId }
            .distinctBy { it.videoId }
            .mapNotNull { cand ->
                val rawCandLower = "${cand.title} ${cand.artist}".lowercase(Locale.US)
                if (MIRROR_REJECT_TERMS.any { term -> rawCandLower.contains(term) && !targetRawLower.contains(term) }) {
                    return@mapNotNull null
                }

                if (expectedDurationMs >= 45_000L && cand.durationMs > 0L) {
                    if (cand.durationMs < minDurationMs || cand.durationMs > maxDurationMs) {
                        return@mapNotNull null
                    }
                }

                val strictMatch = com.frito.music.downloader.OnlineQualityResolver.isStrictCandidateMatch(
                    cand.title,
                    cand.artist,
                    title,
                    artist
                )

                val candTitleNorm = normalizeMirrorText(cand.title)
                val candArtistNorm = normalizeMirrorText(cand.artist)
                val videoTitleArtistMatch = if (strictMatch) {
                    false
                } else {
                    val titleMatches = targetTitleNorm.length >= 4 && candTitleNorm.contains(targetTitleNorm)
                    val artistMatches = when {
                        targetArtistNorm.isBlank() -> true
                        artistTokens.isNotEmpty() -> artistTokens.any { token ->
                            candArtistNorm.contains(token) || candTitleNorm.contains(token)
                        }
                        else -> candArtistNorm.contains(targetArtistNorm) || candTitleNorm.contains(targetArtistNorm)
                    }
                    titleMatches && artistMatches
                }

                if (!strictMatch && !videoTitleArtistMatch) {
                    return@mapNotNull null
                }

                var score = if (strictMatch) 40 else 20
                var hasSecondaryFlag = false
                for (term in MIRROR_SECONDARY_PENALTY_TERMS) {
                    if (rawCandLower.contains(term) && !targetRawLower.contains(term)) {
                        score -= 25
                        hasSecondaryFlag = true
                    }
                }
                if (!hasSecondaryFlag) {
                    score += 20
                    if (rawCandLower.contains("official") ||
                        rawCandLower.contains("remaster") ||
                        cand.artist.endsWith("- Topic", ignoreCase = true)
                    ) {
                        score += 10
                    }
                }
                if (expectedDurationMs > 0L && cand.durationMs > 0L) {
                    val diffSec = kotlin.math.abs(cand.durationMs - expectedDurationMs) / 1000L
                    score += (15 - (diffSec / 5L).toInt()).coerceAtLeast(0)
                }

                cand to score
            }
            .sortedByDescending { it.second }
            .map { it.first }
            .toList()
    }

    /**
     * Rescate por `videoId` espejo en YouTube cuando el `videoId` original falla (403/UNPLAYABLE):
     * busca copias oficiales, remasters o videos equivalentes por título/artista/duración y
     * reproduce la primera fuente válida encontrada.
     */
    suspend fun resolveAlternateYouTubeStream(
        originalVideoId: String,
        title: String,
        artist: String,
        expectedDurationMs: Long = 0L
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            if (title.isBlank()) {
                throw IllegalArgumentException("Título vacío para rescate espejo")
            }

            val query = "$title $artist".trim()
            val triedIds = HashSet<String>().apply { add(originalVideoId) }

            suspend fun tryMirrorList(candidates: List<StreamableTrack>): String? {
                for (candidate in candidates.take(3)) {
                    if (!triedIds.add(candidate.videoId)) continue
                    val url = getStreamUrl(candidate.videoId).getOrNull()
                        ?: getStreamUrlNewPipeFirst(candidate.videoId).getOrNull()
                    if (!url.isNullOrBlank()) {
                        lastResolvedFormatDetails[candidate.videoId]?.let { details ->
                            putBounded(lastResolvedFormatDetails, originalVideoId, details.copy(videoId = originalVideoId))
                        }
                        val cacheKey = "${originalVideoId}_${getStreamQualityKey()}"
                        putBounded(lastResolvedUrls, originalVideoId, url)
                        putBounded(streamUrlCache, cacheKey, CachedUrl(url, System.currentTimeMillis() + STREAM_URL_TTL_MS))
                        putBounded(mirroredVideoIds, originalVideoId, candidate.videoId)
                        android.util.Log.i(
                            "YouTubeRepository",
                            "Rescate espejo YouTube OK: $originalVideoId -> ${candidate.videoId} (${candidate.title})"
                        )
                        return url
                    }
                }
                return null
            }

            val songCandidates = search(query).getOrDefault(emptyList())
            val rankedSongs = rankMirrorCandidates(originalVideoId, title, artist, expectedDurationMs, songCandidates)
            tryMirrorList(rankedSongs)?.let { return@runCatching it }

            val videoTracks = searchMusicVideos(query).getOrDefault(emptyList()).map { song ->
                StreamableTrack(
                    videoId = song.id,
                    title = song.title,
                    artist = song.artists.joinToString(", ") { it.name },
                    album = song.album?.name,
                    durationMs = song.duration?.times(1000L) ?: 0L,
                    thumbnailUrl = song.thumbnail
                )
            }
            val rankedVideos = rankMirrorCandidates(originalVideoId, title, artist, expectedDurationMs, videoTracks)
            tryMirrorList(rankedVideos)?.let { return@runCatching it }

            throw Exception("Sin stream espejo disponible para $originalVideoId ($title)")
        }
    }

    /**
     * Reintento para cuando una URL ya resuelta falla al reproducir (403).
     * Prueba PRIMERO NewPipe (otra vía de extracción) y valida la URL ANTES de cachearla.
     */
    suspend fun getStreamUrlNewPipeFirst(videoId: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            invalidateStreamUrl(videoId)

            resolvePlayableNewPipeUrl(videoId)?.let { return@runCatching it }

            getStreamUrl(videoId).getOrThrow()
        }
    }

    private val videoStreamUrlCache = ConcurrentHashMap<String, CachedUrl>()
    private val videoTypeCache = ConcurrentHashMap<String, String>()

    fun registerVideoType(videoId: String, musicVideoType: String?) {
        if (!musicVideoType.isNullOrBlank()) {
            putBounded(videoTypeCache, videoId, musicVideoType)
        }
    }

    /**
     * Determina si la pista corresponde a un video musical real (videoclip oficial OMV,
     * contenido generado UGC/concierto/letra) o si es un video puramente estático (ATV / Topic Video)
     * que solo muestra la portada del álbum inmóvil.
     */
    suspend fun isRealMusicVideo(videoId: String): Boolean = withContext(Dispatchers.IO) {
        val cached = videoTypeCache[videoId]
        if (cached != null) {
            return@withContext cached != WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.MUSIC_VIDEO_TYPE_ATV
        }

        val response = runCatching {
            YouTube.player(videoId = videoId, client = ANDROID_TESTSUITE).getOrNull()
        }.getOrNull()

        val type = response?.videoDetails?.musicVideoType
        if (!type.isNullOrBlank()) {
            putBounded(videoTypeCache, videoId, type)
            return@withContext type != WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.MUSIC_VIDEO_TYPE_ATV
        }

        val author = response?.videoDetails?.author.orEmpty()
        val title = response?.videoDetails?.title.orEmpty()
        if (author.endsWith("- Topic", ignoreCase = true) || title.contains("- Topic", ignoreCase = true)) {
            putBounded(videoTypeCache, videoId, WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.MUSIC_VIDEO_TYPE_ATV)
            return@withContext false
        }

        true
    }

    fun invalidateVideoStreamCache(videoId: String) {
        videoStreamUrlCache.keys.removeAll { it == videoId || it.startsWith("${videoId}_") }
    }

    suspend fun hasVideoTrack(videoId: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val effectiveMaxHeight = appContext?.let {
                com.frito.music.data.preferences.AppBehaviorPreferences.resolveEffectiveVideoMaxHeight(it)
            } ?: 1080
            val cacheKey = "${videoId}_$effectiveMaxHeight"
            videoStreamUrlCache[cacheKey]?.let { cached ->
                if (System.currentTimeMillis() < cached.expiresAtMs) return@withContext true
                videoStreamUrlCache.remove(cacheKey)
            }
            val res = getVideoStreamUrl(videoId, maxHeightOverride = effectiveMaxHeight)
            res.isSuccess && !res.getOrNull().isNullOrBlank()
        }.getOrDefault(false)
    }

    /**
     * Resuelve la URL directa del stream de video (.mp4/.webm) respetando la calidad configurada
     * por el usuario (480p / 720p / 1080p / Automático según red).
     */
    suspend fun getVideoStreamUrl(
        videoId: String,
        maxHeightOverride: Int? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val effectiveMaxHeight = (maxHeightOverride ?: appContext?.let {
                com.frito.music.data.preferences.AppBehaviorPreferences.resolveEffectiveVideoMaxHeight(it)
            } ?: 1080).coerceIn(360, 1080)
            val cacheKey = "${videoId}_$effectiveMaxHeight"

            videoStreamUrlCache[cacheKey]?.let { cached ->
                if (System.currentTimeMillis() < cached.expiresAtMs) {
                    return@runCatching cached.url
                } else {
                    videoStreamUrlCache.remove(cacheKey)
                }
            }

            // 1. Extraer directo vía NewPipeExtractor respetando el tope de resolución
            val directVideoUrl = NewPipeExtractor.getVideoStreamUrl(videoId, maxHeight = effectiveMaxHeight)
            if (!directVideoUrl.isNullOrBlank() && isStreamUrlPlayable(directVideoUrl)) {
                val host = directVideoUrl.toHttpUrlOrNull()?.host.orEmpty()
                android.util.Log.i("YouTubeRepository", "Stream de video ${effectiveMaxHeight}p validado vía NewPipeExtractor host=$host")
                putBounded(videoStreamUrlCache, cacheKey, CachedUrl(directVideoUrl, System.currentTimeMillis() + STREAM_URL_TTL_MS))
                return@runCatching directVideoUrl
            }

            // 2. Fallback a clientes YouTube con soporte MP4
            val clientsToTry = listOf(
                ANDROID_TESTSUITE,
                PREFERRED_STREAM_CLIENT, // IOS
                WEB,
                WEB_REMIX,
                ANDROID_VR_NO_AUTH
            )
            for (client in clientsToTry) {
                val poToken = poTokenFor(client, videoId)
                val response = YouTube.player(
                    videoId = videoId,
                    client = client,
                    signatureTimestamp = signatureTimestampFor(client, videoId),
                    poToken = poToken?.playerRequestPoToken
                ).getOrNull()

                if (response == null || response.playabilityStatus.status != "OK") {
                    continue
                }

                response.videoDetails?.musicVideoType?.let { registerVideoType(videoId, it) }

                val formats = response.streamingData?.adaptiveFormats.orEmpty() + response.streamingData?.formats.orEmpty()
                val allVideoFormats = formats.filter {
                    (it.mimeType.startsWith("video/mp4") || it.mimeType.startsWith("video/webm")) &&
                        (it.width ?: 0) > 0
                }
                val cappedVideoFormats = allVideoFormats.filter { (it.height ?: 0) in 1..effectiveMaxHeight }
                    .ifEmpty { allVideoFormats }
                val videoFormat = cappedVideoFormats.minWithOrNull(
                    compareBy<com.music.innertube.models.response.PlayerResponse.StreamingData.Format>(
                        { kotlin.math.abs((it.height ?: 720) - effectiveMaxHeight) },
                        { if (it.mimeType.contains("av01", ignoreCase = true)) 1 else 0 },
                        { if (it.mimeType.startsWith("video/mp4")) 0 else 1 },
                        { -it.bitrate }
                    )
                )

                if (videoFormat != null) {
                    val rawCandidate = findUrlOrNull(videoFormat, videoId, client) ?: videoFormat.url
                    if (!rawCandidate.isNullOrBlank()) {
                        val candidateUrl: String = poToken?.streamingDataPoToken?.takeIf { client.useWebPoTokens }?.let {
                            StreamClientUtils.appendPoToken(rawCandidate, it)
                        } ?: rawCandidate

                        if (isStreamUrlPlayable(candidateUrl)) {
                            android.util.Log.i("YouTubeRepository", "Stream de video ${effectiveMaxHeight}p validado vía ${client.clientName} itag=${videoFormat.itag}")
                            val expiresSec = response.streamingData?.expiresInSeconds?.toLong() ?: (STREAM_URL_TTL_MS / 1000L)
                            val ttlMs = (expiresSec * 1000L - 120_000L).coerceIn(60_000L, STREAM_URL_TTL_MS)
                            putBounded(videoStreamUrlCache, cacheKey, CachedUrl(candidateUrl, System.currentTimeMillis() + ttlMs))
                            return@runCatching candidateUrl
                        } else {
                            android.util.Log.d("YouTubeRepository", "Stream de video vía ${client.clientName} rechazado en verificación de red")
                        }
                    }
                }
            }

            throw Exception("No se encontró stream de video reproducible para $videoId")
        }
    }

    suspend fun getLyrics(videoId: String): Result<String?> = runCatching {
        val nextResult = YouTube.next(
            WatchEndpoint(videoId = videoId)
        ).getOrThrow()

        nextResult.lyricsEndpoint?.let { endpoint ->
            YouTube.lyrics(endpoint).getOrThrow()
        }
    }

    suspend fun getUserPlaylists(): Result<List<PlaylistItem>> = getLikedPlaylists()

    suspend fun getFeaturedPlaylists(): Result<List<PlaylistItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val queries = listOf("Top 50 Éxitos", "Tendencias Música", "Pop Latino Hits", "Rock Clásico")
            val lists = coroutineScope {
                queries.map { query ->
                    async {
                        try {
                            YouTube.search(query, YouTube.SearchFilter.FILTER_FEATURED_PLAYLIST)
                                .getOrNull()?.items?.filterIsInstance<PlaylistItem>().orEmpty()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            emptyList()
                        }
                    }
                }.awaitAll()
            }
            lists.flatten()
                .filter { it.id.isNotBlank() }
                .distinctBy { it.id }
        }
    }

    suspend fun deletePlaylist(playlistId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanId = playlistId.removePrefix("VL")
        com.frito.music.data.repository.MigratedPlaylistsManager.delete(cleanId)
        com.frito.music.data.repository.MigratedPlaylistsManager.delete("VL$cleanId")
        YouTube.deletePlaylist(cleanId).map { }
    }

    suspend fun subscribeChannel(channelId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        val res = YouTube.subscribeChannel(channelId)
        if (res.isSuccess) Result.success(true) else Result.failure(res.exceptionOrNull() ?: Exception("Subscription failed"))
    }

    suspend fun unsubscribeChannel(channelId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        val res = YouTube.unsubscribeChannel(channelId)
        if (res.isSuccess) Result.success(true) else Result.failure(res.exceptionOrNull() ?: Exception("Unsubscription failed"))
    }

    suspend fun getSubscribedArtists(): Result<List<ArtistItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val result = YouTube.library("FEmusic_library_corpus_artists").getOrThrow()
            result.items.filterIsInstance<ArtistItem>()
        }
    }

    suspend fun getPlaylistSongs(playlistId: String): Result<PlaylistPage> = runCatching {
        YouTube.playlist(playlistId).getOrThrow()
    }

    suspend fun createYouTubePlaylist(title: String, videoIds: List<String>? = null): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val playlistId = YouTube.createPlaylist(title, videoIds)
                    ?: throw Exception("Failed to create playlist")
                val cleanId = playlistId.removePrefix("VL")
                runCatching { YouTube.likePlaylist(cleanId, true).getOrThrow() }
                playlistId
            }
        }

    suspend fun registerPlayback(videoId: String, playlistId: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        YouTube.registerPlaybackForVideo(videoId, playlistId)
    }

    suspend fun addToPlaylist(playlistId: String, videoId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            YouTube.addToPlaylist(playlistId, videoId).getOrThrow()
            Unit
        }
    }

    /**
     * Obtiene canciones de la radio/automix basada en una canción semilla.
     * Es la fuente directa de recomendaciones contextuales de YouTube Music.
     */
    suspend fun getSongRadio(videoId: String): Result<List<SongItem>> = runCatching {
        val nextResult = YouTube.next(WatchEndpoint(videoId = videoId)).getOrThrow()
        nextResult.items.filter { it.id != videoId }
    }

    /**
     * Obtiene los artistas relacionados a partir de las secciones de un artista.
     */
    suspend fun getRelatedArtists(browseId: String): Result<List<ArtistItem>> = runCatching {
        val artistPage = YouTube.artist(browseId).getOrThrow()
        artistPage.sections
            .flatMap { it.items }
            .filterIsInstance<ArtistItem>()
            .filter { it.id.isNotBlank() && it.id != browseId }
            .distinctBy { it.id }
    }

    /**
     * Busca álbumes en YouTube Music por término de búsqueda.
     */
    suspend fun searchAlbums(query: String): Result<List<AlbumItem>> = runCatching {
        val result = YouTube.search(query, YouTube.SearchFilter.FILTER_ALBUM)
        result.getOrThrow().items.filterIsInstance<AlbumItem>()
    }

    /**
     * Obtiene las secciones oficiales de Estados de ánimo, Momentos y Géneros de YouTube Music.
     */
    suspend fun getMoodsAndGenres(): Result<List<com.music.innertube.pages.MoodAndGenres>> =
        withContext(Dispatchers.IO) {
            YouTube.moodAndGenres()
        }

    /**
     * Explora el contenido temático (estantes de playlists, álbumes y canciones) de una categoría
     * usando su endpoint oficial de YouTube Music.
     */
    suspend fun browseCategory(
        browseId: String,
        params: String?
    ): Result<com.music.innertube.pages.BrowseResult> = withContext(Dispatchers.IO) {
        YouTube.browse(browseId, params)
    }

    /**
     * Busca listas de reproducción destacadas / curadas por temática (respaldo y enriquecimiento
     * para portadas y sub-géneros en Explorar).
     */
    suspend fun searchFeaturedPlaylists(query: String): Result<List<PlaylistItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val featured = YouTube.search(query, YouTube.SearchFilter.FILTER_FEATURED_PLAYLIST)
                    .getOrNull()?.items?.filterIsInstance<PlaylistItem>().orEmpty()
                if (featured.size >= 4) {
                    featured.distinctBy { it.id }
                } else {
                    val community = YouTube.search(query, YouTube.SearchFilter.FILTER_COMMUNITY_PLAYLIST)
                        .getOrNull()?.items?.filterIsInstance<PlaylistItem>().orEmpty()
                    (featured + community).distinctBy { it.id }
                }
            }
        }
}

