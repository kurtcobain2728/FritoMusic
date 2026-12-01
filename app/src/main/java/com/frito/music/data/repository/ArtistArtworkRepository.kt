package com.frito.music.data.repository

import android.content.Context
import coil.imageLoader
import coil.request.ImageRequest
import com.frito.music.data.local.ArtistArtworkCacheEntity
import com.frito.music.data.local.FritoDatabase
import com.frito.music.data.preferences.AppBehaviorPreferences
import com.music.innertube.YouTube
import com.music.innertube.models.ArtistItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Caché persistente en Room + precarga paralela rápida de fotos reales de artistas
 * para la Biblioteca Offline.
 */
object ArtistArtworkRepository {
    private const val CACHE_TTL_MS = 14L * 24L * 60L * 60L * 1000L
    // 8 búsquedas en paralelo (antes era secuencial 1 a 1) -> hasta 8x más rápido
    private val fetchSemaphore = Semaphore(8)
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    fun normalizeArtistKey(raw: String): String {
        return raw.trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("""\s+"""), " ")
    }

    /**
     * Extrae el artista principal limpio para agrupar pistas sin duplicar entradas por
     * colaboraciones con comas, "feat.", "ft.", "&" o diferencias de mayúsculas.
     */
    fun extractPrimaryArtistName(raw: String): String {
        val cleaned = raw.trim()
        if (cleaned.isBlank() || cleaned.equals("<unknown>", ignoreCase = true)) {
            return "Artista desconocido"
        }
        val primary = cleaned
            .split(Regex("""(?i)\s*(?:,|;|/|feat\.|ft\.|featuring|&| x )\s*"""), limit = 2)
            .firstOrNull()
            ?.trim()
            .orEmpty()
        return primary.ifBlank { cleaned }
    }

    fun observeArtworkMap(context: Context): Flow<Map<String, String?>> {
        return FritoDatabase.getInstance(context).artistArtworkDao().observeAll().map { list ->
            list.associate { it.normalizedName to it.imageUrl }
        }
    }

    /**
     * Precarga en paralelo las fotos de artistas que aún no están cacheadas en Room,
     * en oleadas de 24 para que los primeros artistas visibles aparezcan en ~1 segundo
     * y además precalienta la caché de imágenes de Coil.
     */
    suspend fun prefetchMissingArtworks(context: Context, artistNames: List<String>) = withContext(Dispatchers.IO) {
        if (!AppBehaviorPreferences.hasInternetConnection(context)) return@withContext
        val appContext = context.applicationContext
        val dao = FritoDatabase.getInstance(appContext).artistArtworkDao()
        val now = System.currentTimeMillis()

        // Una sola consulta a Room para conocer todo lo ya cacheado (en vez de N consultas individuales)
        val existingByKey = dao.getAll().associateBy { it.normalizedName }

        val pending = artistNames
            .asSequence()
            .map { it.trim() }
            .filter {
                it.isNotBlank() &&
                    !it.equals("Artista desconocido", ignoreCase = true) &&
                    !it.equals("<unknown>", ignoreCase = true)
            }
            .distinctBy { normalizeArtistKey(it) }
            .filter { name ->
                val key = normalizeArtistKey(name)
                val cached = existingByKey[key]
                cached == null || (now - cached.updatedAt) >= CACHE_TTL_MS
            }
            .toList()

        if (pending.isEmpty()) return@withContext

        // Procesar en oleadas de 24 en paralelo (8 concurrentes)
        for (wave in pending.chunked(24)) {
            coroutineScope {
                wave.map { clean ->
                    async {
                        val key = normalizeArtistKey(clean)
                        if (!inFlight.add(key)) return@async
                        try {
                            fetchSemaphore.withPermit {
                                val result = YouTube.search(clean, YouTube.SearchFilter.FILTER_ARTIST).getOrNull()
                                val bestArtist = result?.items
                                    ?.filterIsInstance<ArtistItem>()
                                    ?.firstOrNull { !it.thumbnail.isNullOrBlank() }

                                val thumbUrl = bestArtist?.thumbnail?.let { rawThumb ->
                                    if (rawThumb.contains("=w")) {
                                        rawThumb.substringBefore("=w") + "=w300-h300-l85-rj"
                                    } else if (rawThumb.contains("=s")) {
                                        rawThumb.substringBefore("=s") + "=s300"
                                    } else {
                                        rawThumb
                                    }
                                }

                                dao.upsert(
                                    ArtistArtworkCacheEntity(
                                        normalizedName = key,
                                        displayName = clean,
                                        imageUrl = thumbUrl,
                                        browseId = bestArtist?.id,
                                        updatedAt = System.currentTimeMillis()
                                    )
                                )

                                // Precalentar caché de Coil para visualización instantánea
                                if (!thumbUrl.isNullOrBlank()) {
                                    appContext.imageLoader.enqueue(
                                        ImageRequest.Builder(appContext)
                                            .data(thumbUrl)
                                            .size(220)
                                            .allowRgb565(true)
                                            .build()
                                    )
                                }
                            }
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                        } finally {
                            inFlight.remove(key)
                        }
                    }
                }.awaitAll()
            }
        }
    }
}
