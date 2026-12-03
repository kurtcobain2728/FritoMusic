package com.frito.music.utils

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.frito.music.data.models.LyricLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.sqrt

enum class BestPartSource {
    LYRICS_CHORUS,
    LOCAL_ACOUSTIC_PEAK,
    MUSICAL_HEURISTIC
}

data class BestPartResult(
    val timestampMs: Long,
    val source: BestPartSource
)

/**
 * Detecta automáticamente la "Mejor Parte" (estribillo / coro / drop principal)
 * tanto para canciones online como offline:
 *
 * 1. Análisis de letras sincronizadas (offline y online): identifica el bloque repetido
 *    (coro/estribillo), coincidencias con el título y densidad vocal, aterrizando en el
 *    inicio exacto del estribillo.
 * 2. Análisis acústico real para archivos locales (MP3/FLAC/M4A/Opus/WAV):
 *    - Vía rápida por perfil energético de tramas VBR/FLAC/AAC/Opus (< 25 ms).
 *    - Decodificación RMS PCM muestreada para CBR MP3 / WAV detectando el salto de energía (drop).
 * 3. Heurística musical instantánea (~31% de la duración) mientras cargan los metadatos.
 */
object BestPartDetector {

    private val cache = ConcurrentHashMap<String, BestPartResult>()

    private val nonAlnumRegex = Regex("[^a-z0-9\\s]")
    private val multiSpaceRegex = Regex("\\s+")
    private val titleNoiseRegex = Regex(
        "\\s*([\\(\\[].*?[\\)\\]]|-\\s*(official|lyric|audio|video|remaster|feat\\.?|ft\\.?|live|version).*)$",
        RegexOption.IGNORE_CASE
    )

    fun getCached(cacheKey: String): BestPartResult? = cache[cacheKey]

    fun clearCache() {
        cache.clear()
    }

    /**
     * Calcula o devuelve en caché la mejor parte para una canción.
     */
    suspend fun detect(
        cacheKey: String,
        songTitle: String,
        durationMs: Long,
        syncedLines: List<LyricLine> = emptyList(),
        localFilePath: String? = null
    ): BestPartResult {
        val existing = cache[cacheKey]
        // Si ya tenemos un resultado de alta precisión (coro o pico acústico), reusar caché.
        if (existing != null && (existing.source == BestPartSource.LYRICS_CHORUS ||
                (existing.source == BestPartSource.LOCAL_ACOUSTIC_PEAK && syncedLines.isEmpty()))
        ) {
            return existing
        }

        // 1. Prioridad máxima: detección de estribillo/coro en letras sincronizadas
        if (syncedLines.size >= 6) {
            val fromLyrics = detectFromLyrics(
                lines = syncedLines,
                songTitle = songTitle,
                durationMs = durationMs
            )
            if (fromLyrics != null) {
                cache[cacheKey] = fromLyrics
                return fromLyrics
            }
        }

        // 2. Prioridad local offline: análisis acústico de energía / drop real en el archivo
        if (!localFilePath.isNullOrBlank()) {
            val fromAudio = withContext(Dispatchers.IO) {
                detectFromLocalAudio(localFilePath, durationMs)
            }
            if (fromAudio != null) {
                cache[cacheKey] = fromAudio
                return fromAudio
            }
        }

        // 3. Fallback musical inteligente (no se guarda como definitivo si luego llegan letras)
        return existing ?: musicalHeuristic(durationMs)
    }

    /**
     * Analiza líneas sincronizadas para localizar el inicio exacto del estribillo principal.
     * Función pura (sin dependencias de Android) para pruebas unitarias determinísticas.
     */
    fun detectFromLyrics(
        lines: List<LyricLine>,
        songTitle: String,
        durationMs: Long
    ): BestPartResult? {
        val cleanLines = lines.filter { it.text.isNotBlank() && it.timestampMs >= 0L }
        if (cleanLines.size < 6) return null

        val lastTs = cleanLines.last().timestampMs
        val effectiveDuration = if (durationMs > 15_000L) durationMs else (lastTs + 8_000L)
        if (effectiveDuration < 15_000L) return null

        val normalizedLines = cleanLines.map { normalizeText(it.text) }
        val cleanTitle = normalizeText(songTitle.replace(titleNoiseRegex, ""))
        val titleWords = cleanTitle.split(" ").filter { it.length >= 3 }

        // Frecuencia de líneas individuales y pares consecutivos (huella del estribillo)
        val lineFreq = HashMap<String, Int>()
        val pairFreq = HashMap<String, Int>()
        for (i in normalizedLines.indices) {
            val cur = normalizedLines[i]
            if (cur.length >= 5) {
                lineFreq[cur] = (lineFreq[cur] ?: 0) + 1
            }
            if (i + 1 < normalizedLines.size) {
                val next = normalizedLines[i + 1]
                if (cur.length >= 4 && next.length >= 4) {
                    val pairKey = "$cur|$next"
                    pairFreq[pairKey] = (pairFreq[pairKey] ?: 0) + 1
                }
            }
        }

        val minMs = (effectiveDuration * 0.14).toLong().coerceAtLeast(8_000L)
        val maxMs = (effectiveDuration * 0.78).toLong().coerceAtLeast(minMs + 4_000L)

        var bestIdx = -1
        var bestScore = 0.0
        var bestHasStrongSignal = false

        for (i in cleanLines.indices) {
            val ts = cleanLines[i].timestampMs
            if (ts !in minMs..maxMs) continue

            val endIdx = (i + 3).coerceAtMost(cleanLines.lastIndex)
            var repScore = 0.0
            var pairScore = 0.0
            var titleBonus = 0.0
            var gapSum = 0L
            var gapCount = 0

            for (j in i..endIdx) {
                val norm = normalizedLines[j]
                val freq = lineFreq[norm] ?: 0
                if (freq >= 2) {
                    repScore += (freq - 1).coerceAtMost(4) * 3.2
                }
                if (j < endIdx) {
                    val nextNorm = normalizedLines[j + 1]
                    val pFreq = pairFreq["$norm|$nextNorm"] ?: 0
                    if (pFreq >= 2) {
                        pairScore += (pFreq - 1).coerceAtMost(4) * 5.5
                    }
                    val gap = (cleanLines[j + 1].timestampMs - cleanLines[j].timestampMs).coerceAtLeast(0L)
                    gapSum += gap
                    gapCount++
                }
                if (titleBonus == 0.0 && matchesTitle(norm, cleanTitle, titleWords)) {
                    titleBonus = 6.5
                }
            }

            val strongSignal = repScore > 0.0 || pairScore > 0.0 || titleBonus > 0.0
            if (!strongSignal) continue

            val avgGap = if (gapCount > 0) gapSum / gapCount else 3_000L
            val cadenceBonus = if (avgGap in 900L..4_500L) 1.6 else 0.0

            val prevGap = if (i > 0) cleanLines[i].timestampMs - cleanLines[i - 1].timestampMs else 3_000L
            val stanzaStartBonus = if (i == 0 || prevGap >= 2_000L) 2.5 else 0.0

            val frac = ts.toDouble() / effectiveDuration.toDouble()
            val positionWeight = when {
                frac in 0.22..0.52 -> 1.28 // Primer estribillo principal / clímax clásico
                frac in 0.52..0.68 -> 1.08 // Segundo estribillo / clímax alto
                frac < 0.22 -> 0.88
                else -> 0.84
            }

            val totalScore = (repScore + pairScore + titleBonus + cadenceBonus + stanzaStartBonus) * positionWeight
            if (totalScore > bestScore) {
                bestScore = totalScore
                bestIdx = i
                bestHasStrongSignal = true
            }
        }

        if (!bestHasStrongSignal || bestIdx < 0) return null

        // Retroceder hasta 2 líneas si el estribillo en realidad empezó justo 1 o 2 líneas antes
        var startIdx = bestIdx
        var stepsBack = 0
        while (startIdx > 0 && stepsBack < 2) {
            val prevIdx = startIdx - 1
            val gap = cleanLines[startIdx].timestampMs - cleanLines[prevIdx].timestampMs
            val prevNorm = normalizedLines[prevIdx]
            val prevRepeats = (lineFreq[prevNorm] ?: 0) >= 2 || matchesTitle(prevNorm, cleanTitle, titleWords)
            if (gap in 0L..4_200L && prevRepeats && cleanLines[prevIdx].timestampMs >= minMs) {
                startIdx = prevIdx
                stepsBack++
            } else {
                break
            }
        }

        // Pequeño margen de 350ms antes de la primera palabra para entrar limpio en el compás
        val targetMs = (cleanLines[startIdx].timestampMs - 350L)
            .coerceIn(0L, (effectiveDuration - 5_000L).coerceAtLeast(0L))

        return BestPartResult(
            timestampMs = targetMs,
            source = BestPartSource.LYRICS_CHORUS
        )
    }

    /**
     * Analiza la energía acústica de un archivo local para localizar el pico/drop principal.
     */
    fun detectFromLocalAudio(filePath: String, fallbackDurationMs: Long): BestPartResult? {
        val file = File(filePath)
        if (!file.exists() || !file.isFile || !file.canRead()) return null

        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            var audioTrackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val trackFormat = extractor.getTrackFormat(i)
                val mime = trackFormat.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = trackFormat
                    break
                }
            }
            if (audioTrackIndex < 0 || format == null) return null
            extractor.selectTrack(audioTrackIndex)

            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else {
                fallbackDurationMs * 1_000L
            }
            if (durationUs <= 0L) return null
            val durationMs = (durationUs / 1_000L).coerceAtLeast(fallbackDurationMs)
            if (durationMs < 20_000L) return null

            // Pasada A: Perfil rápido de densidad de bytes por trama (funciona en VBR MP3, AAC, M4A, Opus, FLAC)
            val buckets = 26
            val startUs = (durationUs * 0.18).toLong()
            val endUs = (durationUs * 0.74).toLong()
            val stepUs = ((endUs - startUs) / buckets).coerceAtLeast(500_000L)

            val frameEnergies = DoubleArray(buckets)
            val bucketTimesMs = LongArray(buckets)

            for (b in 0 until buckets) {
                val seekUs = startUs + b * stepUs
                bucketTimesMs[b] = seekUs / 1_000L
                extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                var totalBytes = 0L
                var count = 0
                while (count < 12) {
                    val sz = extractor.sampleSize
                    if (sz <= 0) break
                    totalBytes += sz
                    count++
                    if (!extractor.advance()) break
                }
                frameEnergies[b] = if (count > 0) totalBytes.toDouble() / count.toDouble() else 0.0
            }

            val minE = frameEnergies.minOrNull() ?: 0.0
            val maxE = frameEnergies.maxOrNull() ?: 0.0
            val avgE = frameEnergies.average().coerceAtLeast(1.0)
            val relativeSpread = (maxE - minE) / avgE

            if (relativeSpread > 0.14) {
                val bestBucket = findPeakDropBucket(frameEnergies)
                val targetMs = (bucketTimesMs[bestBucket] - 1_000L)
                    .coerceIn(0L, (durationMs - 6_000L).coerceAtLeast(0L))
                return BestPartResult(
                    timestampMs = targetMs,
                    source = BestPartSource.LOCAL_ACOUSTIC_PEAK
                )
            }

            // Pasada B: Si el bitrate es constante (CBR MP3 / WAV), muestrear RMS real con MediaCodec
            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            val pcmPeakMs = detectPcmRmsPeakMs(extractor, format, mime, durationUs, durationMs)
            if (pcmPeakMs != null) {
                return BestPartResult(
                    timestampMs = pcmPeakMs,
                    source = BestPartSource.LOCAL_ACOUSTIC_PEAK
                )
            }

            null
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun detectPcmRmsPeakMs(
        extractor: MediaExtractor,
        format: MediaFormat,
        mime: String,
        durationUs: Long,
        durationMs: Long
    ): Long? {
        if (mime.isBlank()) return null
        var codec: MediaCodec? = null
        return try {
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val checkpoints = 14
            val startUs = (durationUs * 0.18).toLong()
            val endUs = (durationUs * 0.72).toLong()
            val stepUs = ((endUs - startUs) / checkpoints).coerceAtLeast(1_000_000L)

            val rmsValues = DoubleArray(checkpoints)
            val timesMs = LongArray(checkpoints)
            val bufferInfo = MediaCodec.BufferInfo()

            for (c in 0 until checkpoints) {
                val seekUs = startUs + c * stepUs
                timesMs[c] = seekUs / 1_000L
                extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                codec.flush()

                var sumSq = 0.0
                var sampleCount = 0L
                var fedPackets = 0
                var decodedBuffers = 0

                while (decodedBuffers < 5 && fedPackets < 16) {
                    val inIdx = codec.dequeueInputBuffer(8_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val readSize = extractor.readSampleData(inBuf, 0)
                            if (readSize > 0) {
                                codec.queueInputBuffer(inIdx, 0, readSize, extractor.sampleTime.coerceAtLeast(0L), 0)
                                extractor.advance()
                                fedPackets++
                            } else {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                break
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 8_000L)
                    if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val shorts = outBuf.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            // Muestrear 1 de cada 4 muestras para velocidad máxima sin perder precisión RMS
                            var p = 0
                            val limit = shorts.remaining()
                            while (p < limit) {
                                val s = shorts.get(p).toDouble() / 32768.0
                                sumSq += s * s
                                sampleCount++
                                p += 4
                            }
                            decodedBuffers++
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                    }
                }

                rmsValues[c] = if (sampleCount > 0L) sqrt(sumSq / sampleCount.toDouble()) else 0.0
            }

            val maxRms = rmsValues.maxOrNull() ?: 0.0
            if (maxRms <= 0.01) return null

            val bestIdx = findPeakDropBucket(rmsValues)
            (timesMs[bestIdx] - 1_200L).coerceIn(0L, (durationMs - 6_000L).coerceAtLeast(0L))
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
        }
    }

    /**
     * Combina energía sostenida (suavizada 3 puntos) + subida brusca de energía (drop/entrada de coro)
     * para elegir el punto más emocionante de la pista.
     */
    private fun findPeakDropBucket(raw: DoubleArray): Int {
        if (raw.isEmpty()) return 0
        val smoothed = DoubleArray(raw.size) { i ->
            val prev = raw.getOrElse(i - 1) { raw[i] }
            val next = raw.getOrElse(i + 1) { raw[i] }
            (prev * 0.25) + (raw[i] * 0.50) + (next * 0.25)
        }
        val minVal = smoothed.minOrNull() ?: 0.0
        val range = ((smoothed.maxOrNull() ?: 1.0) - minVal).coerceAtLeast(1e-6)

        var bestIdx = 0
        var bestScore = Double.NEGATIVE_INFINITY
        for (i in smoothed.indices) {
            val normEnergy = (smoothed[i] - minVal) / range
            val prevNorm = if (i > 0) (smoothed[i - 1] - minVal) / range else normEnergy
            val positiveRise = (normEnergy - prevNorm).coerceAtLeast(0.0)
            // Preferir ligeramente la primera mitad-media del tramo analizado (primer gran drop/coro)
            val positionBias = 1.0 - (abs(i.toDouble() / smoothed.size - 0.38) * 0.22)
            val score = (normEnergy * 0.72 + positiveRise * 0.45) * positionBias
            if (score > bestScore) {
                bestScore = score
                bestIdx = i
            }
        }
        return bestIdx
    }

    fun musicalHeuristic(durationMs: Long): BestPartResult {
        val safeDur = durationMs.coerceAtLeast(0L)
        val ts = when {
            safeDur <= 15_000L -> (safeDur * 0.25).toLong()
            safeDur <= 60_000L -> (safeDur * 0.28).toLong()
            else -> (safeDur * 0.31).toLong()
        }.coerceIn(0L, (safeDur - 4_000L).coerceAtLeast(0L))
        return BestPartResult(
            timestampMs = ts,
            source = BestPartSource.MUSICAL_HEURISTIC
        )
    }

    private fun normalizeText(raw: String): String {
        val decomposed = Normalizer.normalize(raw.lowercase(), Normalizer.Form.NFD)
        val noDiacritics = decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        return noDiacritics
            .replace(nonAlnumRegex, " ")
            .replace(multiSpaceRegex, " ")
            .trim()
    }

    private fun matchesTitle(normLine: String, cleanTitle: String, titleWords: List<String>): Boolean {
        if (cleanTitle.length < 4 || normLine.length < 4) return false
        if (normLine.contains(cleanTitle)) return true
        if (titleWords.size >= 2) {
            val matched = titleWords.count { normLine.contains(it) }
            return matched.toDouble() / titleWords.size.toDouble() >= 0.75
        }
        return false
    }
}
