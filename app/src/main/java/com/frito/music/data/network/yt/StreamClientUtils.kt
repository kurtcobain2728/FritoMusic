package com.frito.music.data.network.yt

import androidx.media3.datasource.DataSpec
import com.music.innertube.models.YouTubeClient
import java.net.URI
import java.util.Locale

/**
 * Portado de FridaMusic (StreamClientUtils): mantiene las peticiones de stream
 * (pruebas de reproducibilidad y reproducción en Media3) en el MISMO perfil de
 * cliente que emitió la URL.
 */
object StreamClientUtils {

    private val CVER_REGEX = Regex("cver=[^&]+")
    private val YOUTUBE_MEDIA_DOMAINS = setOf(
        "googlevideo.com",
        "googleusercontent.com",
        "youtube.com",
        "youtube-nocookie.com",
        "ytimg.com"
    )

    data class StreamRequestProfile(
        val requestedClientName: String,
        val requestedClientVersion: String,
        val resolvedClientFamily: String,
        val resolvedClientVersion: String,
        val userAgent: String,
        val origin: String?,
        val referer: String?,
        val requiresPlaybackProbeRanges: Boolean,
    ) {
        val clientKey: String
            get() = normalizeClientKey("$resolvedClientFamily@$resolvedClientVersion")

        /** Cabeceras HTTP que deben acompañar a toda petición de esta URL. */
        val headers: Map<String, String>
            get() = buildMap {
                put("User-Agent", userAgent)
                origin?.let { put("Origin", it) }
                referer?.let { put("Referer", it) }
            }
    }

    fun isYouTubeMediaHost(host: String): Boolean {
        val clean = host.trim().lowercase(Locale.US)
        if (clean.isEmpty()) return false
        return YOUTUBE_MEDIA_DOMAINS.any { domain ->
            clean == domain || clean.endsWith(".$domain")
        }
    }

    /**
     * Ajusta el DataSpec de los streams de YouTube antes de llegar a la red:
     * limita la longitud al `clen` restante para enviar cabecera `Range` acotada.
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun boundRemoteStreamLength(dataSpec: DataSpec): DataSpec {
        if (dataSpec.length >= 0) return dataSpec
        val host = dataSpec.uri.host ?: return dataSpec
        if (!isYouTubeMediaHost(host)) return dataSpec
        val totalLength = dataSpec.uri.getQueryParameter("clen")?.toLongOrNull()?.takeIf { it > 0 }
            ?: return dataSpec
        val remaining = totalLength - dataSpec.position
        if (remaining <= 0) return dataSpec
        return dataSpec.buildUpon().setLength(remaining).build()
    }

    private fun parseQueryParams(url: String): Map<String, String> {
        val rawQuery = runCatching { URI(url).rawQuery }.getOrNull() ?: return emptyMap()
        if (rawQuery.isBlank()) return emptyMap()
        val result = HashMap<String, String>()
        rawQuery.split('&').forEach { pair ->
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val key = pair.substring(0, idx)
                val value = pair.substring(idx + 1)
                result[key] = value
            }
        }
        return result
    }

    fun resolveRequestProfile(url: String): StreamRequestProfile {
        val params = parseQueryParams(url)
        return resolveRequestProfile(
            clientName = params["c"],
            clientVersion = params["cver"],
        )
    }

    fun resolveRequestProfile(
        clientName: String?,
        clientVersion: String? = null,
    ): StreamRequestProfile {
        val requestedName = clientName?.trim()?.uppercase(Locale.US).orEmpty()
        val requestedVersion = clientVersion?.trim().orEmpty()
        val client = resolveClient(requestedName, requestedVersion)
        val isTv = isTvClient(client)
        val isWebMusic = client.clientName.equals("WEB_REMIX", ignoreCase = true)
        val isStandardWeb = isStandardWebClient(client)

        return StreamRequestProfile(
            requestedClientName = requestedName.ifEmpty { client.clientName },
            requestedClientVersion = requestedVersion.ifEmpty { client.clientVersion },
            resolvedClientFamily = client.clientName,
            resolvedClientVersion = client.clientVersion,
            userAgent = client.userAgent,
            origin = when {
                isTv -> YouTubeClient.ORIGIN_YOUTUBE
                isWebMusic -> YouTubeClient.ORIGIN_YOUTUBE_MUSIC
                isStandardWeb -> YouTubeClient.ORIGIN_YOUTUBE
                else -> null
            },
            referer = when {
                isTv -> YouTubeClient.REFERER_YOUTUBE_TV
                isWebMusic -> YouTubeClient.REFERER_YOUTUBE_MUSIC
                isStandardWeb -> "${YouTubeClient.ORIGIN_YOUTUBE}/"
                else -> null
            },
            requiresPlaybackProbeRanges = isTv || isWebMusic || isStandardWeb,
        )
    }

    private fun resolveClient(clientName: String, clientVersion: String): YouTubeClient =
        when {
            clientName == "WEB_REMIX" -> YouTubeClient.WEB_REMIX
            clientName == "WEB" -> YouTubeClient.WEB
            clientName == "WEB_CREATOR" -> YouTubeClient.WEB_CREATOR
            clientName == "MWEB" -> YouTubeClient.MWEB
            clientName == "WEB_EMBEDDED_PLAYER" || clientName == "WEB_EMBEDDED" -> YouTubeClient.WEB_EMBEDDED
            clientName == "TVHTML5" -> YouTubeClient.TVHTML5
            clientName == "TVHTML5_SIMPLY_EMBEDDED_PLAYER" || clientName == "TVHTML5_SIMPLY" ->
                YouTubeClient.TVHTML5_SIMPLY_EMBEDDED_PLAYER
            clientName == "IOS_MUSIC" -> YouTubeClient.IOS_MUSIC
            clientName.startsWith("IOS") ->
                if (clientVersion == YouTubeClient.IPADOS.clientVersion) YouTubeClient.IPADOS else YouTubeClient.IOS
            clientName == "ANDROID_MUSIC" -> YouTubeClient.ANDROID_MUSIC
            clientName == "ANDROID_TESTSUITE" -> YouTubeClient.ANDROID_TESTSUITE
            clientName == "ANDROID_UNPLUGGED" -> YouTubeClient.ANDROID_UNPLUGGED
            clientName.startsWith("ANDROID_CREATOR") -> YouTubeClient.ANDROID_CREATOR
            clientName.startsWith("ANDROID_VR") ->
                when (clientVersion) {
                    YouTubeClient.ANDROID_VR_1_61_48.clientVersion -> YouTubeClient.ANDROID_VR_1_61_48
                    YouTubeClient.ANDROID_VR_1_43_32.clientVersion -> YouTubeClient.ANDROID_VR_1_43_32
                    else -> YouTubeClient.ANDROID_VR_NO_AUTH
                }
            clientName.startsWith("ANDROID") -> YouTubeClient.MOBILE
            clientName.startsWith("VISIONOS") -> YouTubeClient.VISIONOS
            else -> YouTubeClient.ANDROID_VR_NO_AUTH
        }

    private fun isTvClient(client: YouTubeClient): Boolean =
        client.clientName.uppercase(Locale.US) in
            setOf("TVHTML5", "TVHTML5_SIMPLY_EMBEDDED_PLAYER", "TVHTML5_SIMPLY")

    private fun isStandardWebClient(client: YouTubeClient): Boolean =
        client.clientName.uppercase(Locale.US) in
            setOf("WEB", "WEB_CREATOR", "MWEB", "WEB_EMBEDDED_PLAYER")

    fun patchClientVersion(url: String, clientVersion: String): String {
        if (!url.contains("cver=")) return url
        return url.replace(CVER_REGEX, "cver=$clientVersion")
    }

    fun appendPoToken(url: String, poToken: String): String {
        if (url.contains("pot=")) return url
        val separator = if (url.contains("?")) "&" else "?"
        return "$url${separator}pot=$poToken"
    }

    fun buildClientKey(client: YouTubeClient): String =
        normalizeClientKey("${client.clientName}@${client.clientVersion}")

    fun normalizeClientKey(clientKey: String?): String =
        clientKey?.trim()?.takeIf { it.isNotBlank() }?.uppercase(Locale.US).orEmpty()
}
