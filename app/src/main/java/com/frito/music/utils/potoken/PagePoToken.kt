package com.frito.music.utils.potoken

import android.content.Context
import android.util.Log
import android.webkit.WebSettings
import com.frito.music.data.network.yt.PlaybackHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * PO tokens minteados desde el challenge de la propia página principal de YouTube
 * ([PageBootstrap]), con el visitor y la versión de cliente con los que fue servida.
 *
 * A diferencia del challenge `jnn` (PoTokenGenerator), este token es atestado por GVS para
 * toda la sesión WEB y no queda "pendiente". El WebView y la página se reutilizan hasta que
 * el token de integridad vence.
 */
class PagePoToken private constructor(
    private val surface: Surface,
) {
    enum class Surface(
        val clientName: String,
        val homeUrl: String,
        val cookie: String,
        val watchConfigId: String,
        val origin: String,
    ) {
        WEB(
            "WEB",
            "https://www.youtube.com/?app=desktop&persist_app=1",
            "PREF=hl=en&gl=US&app=desktop",
            "WEB_PLAYER_CONTEXT_CONFIG_ID_KEVLAR_WATCH",
            "https://www.youtube.com",
        ),
        WEB_REMIX(
            "WEB_REMIX",
            "https://www.youtube.com/?app=desktop&persist_app=1",
            "PREF=hl=en&gl=US&app=desktop",
            "WEB_PLAYER_CONTEXT_CONFIG_ID_KEVLAR_WATCH",
            "https://www.youtube.com",
        ),
    }

    data class Minted(
        val token: String,
        val visitorData: String,
        val clientVersion: String,
    )

    private val mutex = Mutex()
    private var webView: PoTokenWebView? = null
    private var page: PageBootstrap? = null

    @Volatile
    private var discarded = false

    /**
     * Un token para [videoId], o null si la página o el WebView no pudieron producirlo.
     * @param fresh reemplaza la página y el WebView: visitor y atestación nuevos.
     */
    suspend fun mint(videoId: String, fresh: Boolean = false): Minted? =
        mutex.withLock {
            try {
                val (minter, boot) = minter(fresh)
                val identifier =
                    when (boot.binding) {
                        PageBootstrap.Binding.CONTENT -> videoId
                        PageBootstrap.Binding.SESSION -> boot.visitorData
                        PageBootstrap.Binding.NONE -> throw PoTokenException("home page binds no PO token")
                    }
                Minted(minter.generatePoToken(identifier), boot.visitorData, boot.clientVersion)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "${surface.clientName} page token unavailable: ${e.javaClass.simpleName}: ${e.message}")
                null
            }
        }

    /** El próximo [mint] arranca de una página nueva (visitor que YouTube bloqueó en /player). */
    fun discard() {
        discarded = true
    }

    private suspend fun minter(fresh: Boolean): Pair<PoTokenWebView, PageBootstrap> {
        val current = webView
        val boot = page
        val reusable = !fresh && !discarded && current != null && boot != null && !current.isDead && !current.isExpired
        if (reusable) return current!! to boot!!
        discarded = false
        current?.let { withContext(NonCancellable + Dispatchers.Main) { it.close() } }
        webView = null
        page = null
        val context = appContext ?: throw PoTokenException("PagePoToken not initialized")
        val userAgent = withContext(Dispatchers.Main) {
            WebSettings.getDefaultUserAgent(context.applicationContext).replace("; wv", "")
        }
        val fetched = withContext(Dispatchers.IO) { fetchHomePage(userAgent) }
        Log.i(TAG, "${surface.clientName} home page challenge: binding=${fetched.binding} client=${fetched.clientVersion}")
        val created = PoTokenWebView.getNewPoTokenGenerator(context, fetched)
        webView = created
        page = fetched
        return created to fetched
    }

    private fun fetchHomePage(userAgent: String): PageBootstrap {
        val request = Request.Builder()
            .url(surface.homeUrl)
            .header("User-Agent", userAgent)
            .header("Accept-Language", "en-US")
            .header("Cookie", surface.cookie)
            .build()
        // Cliente limpio: PlaybackHttpClient reescribe el UA de music.youtube.com (lo trata como
        // host de media) y la home devuelve una pagina distinta sin el challenge.
        val html = okhttp3.OkHttpClient.Builder()
            .connectTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
            .newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw PoTokenException("home page answered ${response.code}")
                response.body.string()
            }
        Log.i(TAG, "home page len=${html.length} ytAtN=${html.contains("window.ytAtN")} ytcfg=${html.contains("ytcfg.set")} consent=${html.contains("consent", ignoreCase = true)}")
        Log.i(TAG, "home page head=" + html.take(260).replace("\n", " "))
        return PageBootstrap.parse(html, "WEB", surface.watchConfigId).copy(origin = surface.origin)
    }

    companion object {
        private const val TAG = "PagePoToken"

        @Volatile
        private var appContext: Context? = null

        private val minters = Surface.entries.associateWith { PagePoToken(it) }

        fun init(context: Context) {
            appContext = context.applicationContext
        }

        fun forClient(clientName: String): PagePoToken? =
            minters.entries.firstOrNull { it.key.clientName == clientName }?.value

        fun discardAll() = minters.values.forEach { it.discard() }
    }
}
