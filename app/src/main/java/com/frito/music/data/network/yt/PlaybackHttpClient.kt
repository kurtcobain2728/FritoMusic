package com.frito.music.data.network.yt

import com.music.innertube.YouTube
import com.music.innertube.models.IpVersion
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Cliente OkHttp ÚNICO del reproductor, validaciones y descargas de YouTube.
 *
 * El INTERCEPTOR aplica a cada petición a un host de YouTube (googlevideo,
 * etc.) el User-Agent/Origin/Referer EXACTOS del cliente que emitió la URL
 * (leídos de sus parámetros c=/cver=). Además respeta la configuración
 * dinámica de proxy e ipVersion de YouTube.
 */
object PlaybackHttpClient {

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    val addresses = Dns.SYSTEM.lookup(hostname)
                    return when (YouTube.ipVersion) {
                        IpVersion.IPV4 -> addresses.filter { it is Inet4Address }.ifEmpty { addresses }
                        IpVersion.IPV6 -> addresses.filter { it is Inet6Address }.ifEmpty { addresses }
                        IpVersion.AUTO -> addresses
                    }
                }
            })
            .proxySelector(object : ProxySelector() {
                override fun select(uri: URI?): List<Proxy> = listOfNotNull(YouTube.proxy ?: Proxy.NO_PROXY)
                override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {}
            })
            .proxyAuthenticator { _, response ->
                if (response.request.header("Proxy-Authorization") != null) return@proxyAuthenticator null
                YouTube.proxyAuth?.let { auth ->
                    response.request.newBuilder()
                        .header("Proxy-Authorization", auth)
                        .build()
                }
            }
            .addInterceptor { chain ->
                val request = chain.request()
                val host = request.url.host
                if (!StreamClientUtils.isYouTubeMediaHost(host)) {
                    return@addInterceptor chain.proceed(request)
                }
                val profile = StreamClientUtils.resolveRequestProfile(request.url.toString())
                android.util.Log.i(
                    "RemotePlayback",
                    "open host=$host client=${profile.requestedClientName}@${profile.requestedClientVersion} range=${request.header("Range") ?: "none"}"
                )
                val profiled = request.newBuilder().apply {
                    header("User-Agent", profile.userAgent)
                    profile.origin?.let { header("Origin", it) } ?: removeHeader("Origin")
                    profile.referer?.let { header("Referer", it) } ?: removeHeader("Referer")
                }.build()
                val response = chain.proceed(profiled)
                if (!response.isSuccessful) {
                    val snippet = runCatching { response.peekBody(1024).string() }.getOrNull()
                    android.util.Log.w(
                        "RemotePlayback",
                        "HTTP ${response.code} host=$host clen=${profiled.url.queryParameter("clen")} dur=${profiled.url.queryParameter("dur")} pot=${profiled.url.queryParameter("pot") != null} range=${profiled.header("Range") ?: "none"} body=${snippet?.replace('\n', ' ')?.take(300)}"
                    )
                }
                response
            }
            .build()
    }

    /** Cliente rápido para sondas `Range: bytes=0-0` (no hereda el readTimeout largo de streaming). */
    val probeClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
    }
}
