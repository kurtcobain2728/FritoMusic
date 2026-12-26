package com.frito.music.utils.potoken

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.MainThread
import androidx.collection.ArrayMap
import com.music.innertube.YouTube
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import android.util.Log
import com.frito.music.data.network.yt.PlaybackHttpClient
import okhttp3.Headers.Companion.toHeaders
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class PoTokenWebView private constructor(
    context: Context,
    private val continuation: Continuation<PoTokenWebView>,
    private val bootstrap: PageBootstrap? = null,
) {
    private val webView = WebView(context)
    private val scope = MainScope()
    private val initResumed = AtomicBoolean(false)

    @Volatile
    private var closed = false

    @Volatile
    var isDead: Boolean = false
        private set

    private val poTokenContinuations =
        Collections.synchronizedMap(ArrayMap<Int, Continuation<String>>())

    private var nextReqId = 0

    @Synchronized
    private fun getNextReqId(): Int = ++nextReqId

    private val exceptionHandler = CoroutineExceptionHandler { _, t ->
        onInitializationErrorCloseAndCancel(t)
    }

    private lateinit var expirationInstant: Instant

    init {
        val webViewSettings = webView.settings
        webViewSettings.javaScriptEnabled = true
        webViewSettings.userAgentString = USER_AGENT
        webViewSettings.blockNetworkLoads = true

        webView.addJavascriptInterface(this, JS_INTERFACE)

        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                val msg = m.message()

                when (m.messageLevel()) {
                    ConsoleMessage.MessageLevel.ERROR -> Log.e(TAG, "JS: $msg")
                    ConsoleMessage.MessageLevel.WARNING -> Log.w(TAG, "JS: $msg")
                    else -> Log.d(TAG, "JS: $msg")
                }

                if (msg.contains("Uncaught")) {
                    val fmt = "\"$msg\", source: ${m.sourceId()} (${m.lineNumber()})"
                    val exception = BadWebViewException(fmt)
                    Log.e(TAG, "This WebView implementation is broken: $fmt")

                    onInitializationErrorCloseAndCancel(exception)
                    popAllPoTokenContinuations().forEach { (_, cont) -> cont.resumeWithException(exception) }
                }
                return super.onConsoleMessage(m)
            }
        }

        webView.webViewClient = object : WebViewClient() {
            @androidx.annotation.RequiresApi(android.os.Build.VERSION_CODES.O)
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                val didCrash = runCatching { detail.didCrash() }.getOrNull()
                Log.e(TAG, "PoToken WebView render process gone (didCrash=$didCrash)")
                isDead = true
                val exception = PoTokenException("WebView render process gone (didCrash=$didCrash)")
                onInitializationErrorCloseAndCancel(exception)
                popAllPoTokenContinuations().forEach { (_, cont) ->
                    runCatching { cont.resumeWithException(exception) }
                }
                return true
            }
        }
    }

    private fun loadHtmlAndObtainBotguard() {
        Log.d(TAG, "loadHtmlAndObtainBotguard() called")

        scope.launch(exceptionHandler) {
            val html = withContext(Dispatchers.IO) {
                webView.context.assets.open("po_token.html").bufferedReader().use { it.readText() }
            }

            val entryPoint = if (bootstrap != null) "runPageChallenge" else "downloadAndRunBotguard"
            val data = html.replaceFirst("</script>", "\n$JS_INTERFACE.$entryPoint()</script>")
            webView.loadDataWithBaseURL(bootstrap?.origin ?: "https://www.youtube.com", data, "text/html", "utf-8", null)
        }
    }

    /**
     * Challenge de la página real de YouTube (PagePoToken): usa el program/globalName/interpreter
     * que trae la home y el EVENT_ID de la página, que es lo que BotGuard lee.
     */
    @JavascriptInterface
    fun runPageChallenge() {
        val boot = bootstrap ?: return
        Log.d(TAG, "runPageChallenge() called (eventId=${boot.eventId}, binding=${boot.binding})")
        scope.launch(exceptionHandler) {
            val interpreter = boot.interpreterJavascript
                ?: withContext(Dispatchers.IO) { downloadInterpreter(requireNotNull(boot.interpreterUrl)) }
            val challengeJson = boot.challengeJson(interpreter)
            val prelude = "window.yt = window.yt || {}; window.yt.config_ = window.yt.config_ || {}; " +
                "window.yt.config_.EVENT_ID = ${JSONObject.quote(boot.eventId)};"
            webView.evaluateJavascript(
                """try {
                    $prelude
                    data = $challengeJson
                    runBotGuard(data).then(function (result) {
                        this.webPoSignalOutput = result.webPoSignalOutput
                        $JS_INTERFACE.onRunBotguardResult(result.botguardResponse)
                    }, function (error) {
                        $JS_INTERFACE.onJsInitializationError(error + "\n" + error.stack)
                    })
                } catch (error) {
                    $JS_INTERFACE.onJsInitializationError(error + "\n" + error.stack)
                }""",
                null
            )
        }
    }

    private fun downloadInterpreter(url: String): String {
        val request = okhttp3.Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        PlaybackHttpClient.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw PoTokenException("BotGuard interpreter answered ${response.code}")
            return response.body.string()
        }
    }

    @JavascriptInterface
    fun downloadAndRunBotguard() {
        Log.d(TAG, "downloadAndRunBotguard() called")

        makeBotguardServiceRequest(
            "https://www.youtube.com/api/jnn/v1/Create",
            "[ \"$REQUEST_KEY\" ]",
        ) { responseBody ->
            val parsedChallengeData = parseChallengeData(responseBody)
            webView.evaluateJavascript(
                """try {
                    data = $parsedChallengeData
                    runBotGuard(data).then(function (result) {
                        this.webPoSignalOutput = result.webPoSignalOutput
                        $JS_INTERFACE.onRunBotguardResult(result.botguardResponse)
                    }, function (error) {
                        $JS_INTERFACE.onJsInitializationError(error + "\n" + error.stack)
                    })
                } catch (error) {
                    $JS_INTERFACE.onJsInitializationError(error + "\n" + error.stack)
                }""",
                null
            )
        }
    }

    @JavascriptInterface
    fun onJsInitializationError(error: String) {
        Log.e(TAG, "Initialization error from JavaScript: $error")
        onInitializationErrorCloseAndCancel(buildExceptionForJsError(error))
    }

    @JavascriptInterface
    fun onRunBotguardResult(botguardResponse: String) {
        Log.d(TAG, "botguardResponse: $botguardResponse")
        val quotedKey = JSONObject.quote(REQUEST_KEY)
        val quotedResp = JSONObject.quote(botguardResponse)
        makeBotguardServiceRequest(
            "https://www.youtube.com/api/jnn/v1/GenerateIT",
            "[ $quotedKey, $quotedResp ]",
        ) { responseBody ->
            Log.d(TAG, "GenerateIT response: $responseBody")
            try {
                val (integrityToken, expirationTimeInSeconds) = parseIntegrityTokenData(responseBody)
                Log.d(TAG, "Parsed integrityToken (${integrityToken.take(50)}...), expires in $expirationTimeInSeconds sec")

                expirationInstant = Instant.now().plusSeconds(expirationTimeInSeconds).minus(10, ChronoUnit.MINUTES)

                Log.d(TAG, "Evaluating createPoTokenMinter JavaScript...")
                webView.evaluateJavascript(
                    """try {
                        console.log('[JS] Setting integrityToken and calling createPoTokenMinter...');
                        this.integrityToken = $integrityToken
                        console.log('[JS] integrityToken set, now calling createPoTokenMinter...');
                        createPoTokenMinter(webPoSignalOutput, integrityToken).then(function() {
                            console.log('[JS] createPoTokenMinter .then() resolved!');
                            $JS_INTERFACE.onMinterCreated()
                        }).catch(function(error) {
                            console.log('[JS] createPoTokenMinter .catch() error: ' + error);
                            $JS_INTERFACE.onJsInitializationError(error + "\n" + (error.stack || ''))
                        })
                    } catch (error) {
                        console.log('[JS] createPoTokenMinter SYNC error: ' + error);
                        $JS_INTERFACE.onJsInitializationError(error + "\n" + error.stack)
                    }""",
                    null
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to parse integrity token data: ${e.message}", e)
                onInitializationErrorCloseAndCancel(PoTokenException("parseIntegrityTokenData failed: ${e.message}"))
            }
        }
    }

    @JavascriptInterface
    fun onMinterCreated() {
        Log.d(TAG, "poToken minter created successfully, initialization complete")
        if (initResumed.compareAndSet(false, true)) {
            continuation.resume(this)
        }
    }

    suspend fun generatePoToken(identifier: String): String {
        if (isDead || closed) {
            throw PoTokenException("PoToken WebView is dead/closed")
        }
        return try {
            withTimeout(GENERATE_TIMEOUT_MS) {
                generatePoTokenInternal(identifier)
            }
        } catch (e: TimeoutCancellationException) {
            isDead = true
            Log.e(TAG, "generatePoToken($identifier) timed out")
            throw PoTokenException("poToken generation timed out")
        }
    }

    private suspend fun generatePoTokenInternal(identifier: String): String {
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                Log.d(TAG, "generatePoToken() called with identifier $identifier")
                val reqId = getNextReqId()
                addPoTokenEmitter(reqId, cont)
                cont.invokeOnCancellation { popPoTokenContinuation(reqId) }

                val quotedId = JSONObject.quote(identifier)
                webView.evaluateJavascript(
                    """try {
                        const identifier = $quotedId;
                        const u8Identifier = ${stringToU8(identifier)};
                        obtainPoToken(u8Identifier).then(function(poTokenU8) {
                            const poTokenU8String = poTokenU8.join(",");
                            $JS_INTERFACE.onObtainPoTokenResult($reqId, identifier, poTokenU8String);
                        }).catch(function(error) {
                            $JS_INTERFACE.onObtainPoTokenError($reqId, identifier, error + "\n" + (error.stack || ''));
                        });
                    } catch (error) {
                        $JS_INTERFACE.onObtainPoTokenError($reqId, $quotedId, error + "\n" + error.stack);
                    }""",
                    null
                )
            }
        }
    }

    @JavascriptInterface
    fun onObtainPoTokenError(reqId: Int, identifier: String, error: String) {
        Log.e(TAG, "obtainPoToken error from JavaScript: $error")
        popPoTokenContinuation(reqId)?.resumeWithException(buildExceptionForJsError(error))
    }

    @JavascriptInterface
    fun onObtainPoTokenResult(reqId: Int, identifier: String, poTokenU8: String) {
        Log.d(TAG, "Generated poToken (before decoding): identifier=$identifier poTokenU8=$poTokenU8")
        val poToken = try {
            u8ToBase64(poTokenU8)
        } catch (t: Throwable) {
            popPoTokenContinuation(reqId)?.resumeWithException(t)
            return
        }

        Log.d(TAG, "Generated poToken: identifier=$identifier poToken=$poToken")
        popPoTokenContinuation(reqId)?.resume(poToken)
    }

    val isExpired: Boolean
        get() = Instant.now().isAfter(expirationInstant)

    private fun addPoTokenEmitter(reqId: Int, continuation: Continuation<String>) {
        poTokenContinuations[reqId] = continuation
    }

    private fun popPoTokenContinuation(reqId: Int): Continuation<String>? {
        return poTokenContinuations.remove(reqId)
    }

    private fun popAllPoTokenContinuations(): Map<Int, Continuation<String>> =
        synchronized(poTokenContinuations) {
            val result = poTokenContinuations.toMap()
            poTokenContinuations.clear()
            result
        }

    private fun makeBotguardServiceRequest(
        url: String,
        data: String,
        handleResponseBody: (String) -> Unit,
    ) {
        scope.launch(exceptionHandler) {
            val requestBuilder = okhttp3.Request.Builder()
                .post(data.toRequestBody())
                .headers(
                    mapOf(
                        "User-Agent" to USER_AGENT,
                        "Accept" to "application/json",
                        "Content-Type" to "application/json+protobuf",
                        "x-goog-api-key" to GOOGLE_API_KEY,
                        "x-user-agent" to "grpc-web-javascript/0.1",
                    ).toHeaders()
                )
                .url(url)
            val bodyResult = withContext(Dispatchers.IO) {
                PlaybackHttpClient.client.newCall(requestBuilder.build()).execute().use { response ->
                    val httpCode = response.code
                    if (httpCode != 200) {
                        Result.failure(PoTokenException("Invalid response code: $httpCode"))
                    } else {
                        Result.success(response.body.string())
                    }
                }
            }
            bodyResult.onSuccess { handleResponseBody(it) }
                .onFailure { onInitializationErrorCloseAndCancel(it) }
        }
    }

    private fun onInitializationErrorCloseAndCancel(error: Throwable) {
        close()
        if (initResumed.compareAndSet(false, true)) {
            runCatching { continuation.resumeWithException(error) }
        }
    }

    fun close() {
        if (closed) return
        closed = true
        scope.cancel()

        val teardown = Runnable {
            runCatching {
                webView.clearHistory()
                webView.clearCache(true)
                webView.loadUrl("about:blank")
                webView.onPause()
                webView.removeAllViews()
                webView.destroy()
            }.onFailure { Log.w(TAG, "WebView teardown threw: $it") }
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            teardown.run()
        } else {
            Handler(Looper.getMainLooper()).post(teardown)
        }
    }

    companion object {
        private const val TAG = "PoTokenWebView"
        private const val GOOGLE_API_KEY = "AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw"
        private const val REQUEST_KEY = "O43z0dpjhgX20SCx4KAo"
        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val JS_INTERFACE = "PoTokenWebView"
        private const val GENERATE_TIMEOUT_MS = 10_000L
        private const val INIT_TIMEOUT_MS = 15_000L

        suspend fun getNewPoTokenGenerator(context: Context, bootstrap: PageBootstrap? = null): PoTokenWebView {
            return withTimeout(INIT_TIMEOUT_MS) {
                withContext(Dispatchers.Main) {
                    suspendCancellableCoroutine { cont ->
                        val potWv = PoTokenWebView(context, cont, bootstrap)
                        cont.invokeOnCancellation {
                            runCatching { potWv.close() }
                        }
                        potWv.loadHtmlAndObtainBotguard()
                    }
                }
            }
        }
    }
}
