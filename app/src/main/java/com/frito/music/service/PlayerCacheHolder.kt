package com.frito.music.service

import androidx.media3.datasource.cache.SimpleCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Acceso compartido a la caché de streams del reproductor (Media3 SimpleCache).
 * Permite eliminar entradas corruptas o antiguas (p. ej. al cambiar calidad/códec).
 */
object PlayerCacheHolder {

    @Volatile
    var cache: SimpleCache? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Elimina todas las entradas de caché asociadas a un videoId de forma asíncrona. */
    fun removeForVideo(videoId: String) {
        if (videoId.isBlank()) return
        scope.launch {
            removeForVideoSync(videoId)
        }
    }

    /** Elimina todas las entradas de caché asociadas a un videoId esperando a que termine en IO. */
    suspend fun removeForVideoSync(videoId: String) = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) return@withContext
        val c = cache ?: return@withContext
        runCatching {
            val targets = c.keys.filter { key -> key.contains(videoId) }
            targets.forEach { key -> c.removeResource(key) }
            android.util.Log.i(
                "PlayerCacheHolder",
                "Caché limpiada para $videoId (${targets.size} entradas)"
            )
        }.onFailure {
            android.util.Log.w(
                "PlayerCacheHolder",
                "No se pudo limpiar la caché de $videoId: ${it.message}"
            )
        }
    }

    /** Elimina todas las entradas de la caché de música (SimpleCache) de forma síncrona. */
    suspend fun clearEntireCache() = withContext(Dispatchers.IO) {
        val c = cache ?: return@withContext
        runCatching {
            val targets = c.keys.toList()
            targets.forEach { key -> c.removeResource(key) }
            android.util.Log.i(
                "PlayerCacheHolder",
                "Caché completa de música limpiada (${targets.size} entradas)"
            )
        }.onFailure {
            android.util.Log.w(
                "PlayerCacheHolder",
                "No se pudo limpiar la caché completa: ${it.message}"
            )
        }
    }
}
