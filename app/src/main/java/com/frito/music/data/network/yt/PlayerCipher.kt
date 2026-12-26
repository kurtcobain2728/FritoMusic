package com.frito.music.data.network.yt

import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import meow.nyx.quackjs.PlayerProgram
import okhttp3.Request

/**
 * Descifrado de `signatureCipher` y transformación del parámetro `n` usando QuackJS
 * (implementación Kotlin del player de YouTube, sin motor JS).
 *
 * Reemplaza al parser de NewPipeExtractor, que con el base.js actual falla con
 * "Could not parse deobfuscation function".
 */
object PlayerCipher {
    private const val TAG = "PlayerCipher"
    private const val IFRAME_API = "https://www.youtube.com/iframe_api"
    private const val PLAYER_JS_TEMPLATE = "https://www.youtube.com/s/player/%s/player_ias.vflset/en_GB/base.js"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val mutex = Mutex()

    @Volatile
    private var program: PlayerProgram? = null

    @Volatile
    private var playerHash: String? = null

    private suspend fun ensureProgram(): PlayerProgram? {
        program?.let { return it }
        return mutex.withLock {
            program?.let { return@withLock it }
            try {
                val hash = fetchPlayerHash() ?: return@withLock null
                val js = fetchPlayerJs(hash) ?: return@withLock null
                val compiled = withContext(Dispatchers.Default) { PlayerProgram.compile(js) }
                playerHash = hash
                program = compiled
                Log.i(TAG, "PlayerProgram compilado (hash=$hash, ts=${compiled.signatureTimestamp})")
                compiled
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo compilar el player: ${e.message}")
                null
            }
        }
    }

    private fun fetchPlayerHash(): String? {
        val req = Request.Builder().url(IFRAME_API).header("User-Agent", UA).build()
        PlaybackHttpClient.client.newCall(req).execute().use { resp ->
            Log.i(TAG, "iframe_api -> HTTP ${resp.code}")
            if (!resp.isSuccessful) return null
            val body = resp.body.string()
            // El iframe_api devuelve las barras escapadas (\/s\/player\/HASH\/...)
            val hash = Regex("""player\\?/([0-9a-f]{8})""").find(body)?.groupValues?.get(1)
            Log.i(TAG, "iframe_api hash=$hash")
            return hash
        }
    }

    private fun fetchPlayerJs(hash: String): String? {
        val url = PLAYER_JS_TEMPLATE.format(hash)
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        PlaybackHttpClient.client.newCall(req).execute().use { resp ->
            Log.i(TAG, "player js -> HTTP ${resp.code}")
            if (!resp.isSuccessful) return null
            return resp.body.string()
        }
    }

    /** Descifra la firma de un `signatureCipher`. Devuelve null si no se puede. */
    suspend fun decipherSignature(signature: String): String? {
        val p = ensureProgram() ?: return null
        return try {
            withContext(Dispatchers.Default) { p.decipherSignature(signature) }
        } catch (e: Exception) {
            Log.w(TAG, "decipherSignature falló: ${e.message}")
            null
        }
    }

    /** Transforma el parámetro `n` de una URL de googlevideo (evita throttling/403). */
    suspend fun transformN(url: String): String {
        val m = Regex("[?&]n=([^&]+)").find(url) ?: return url
        val p = ensureProgram() ?: return url
        return try {
            val n = Uri.decode(m.groupValues[1])
            val transformed = withContext(Dispatchers.Default) { p.transformN(n) }
            url.replaceFirst(Regex("([?&])n=[^&]+"), "$1n=${Uri.encode(transformed)}")
        } catch (e: Exception) {
            Log.w(TAG, "transformN falló: ${e.message}")
            url
        }
    }

    /** signatureTimestamp del player actual (para clientes que lo requieren). */
    suspend fun signatureTimestamp(): Int? = ensureProgram()?.signatureTimestamp

    /** Hash del player en uso (diagnóstico). */
    fun currentHash(): String? = playerHash
}
