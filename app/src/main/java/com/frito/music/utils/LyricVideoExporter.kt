package com.frito.music.utils

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.util.Log
import androidx.core.content.FileProvider
import com.frito.music.data.network.yt.PlaybackHttpClient
import com.frito.music.data.network.yt.YouTubeRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer

/**
 * Segmento de letra cronometrado (con traducción opcional) para exportar en video karaoke MP4.
 */
data class TimedLyricSegment(
    val text: String,
    val translatedText: String? = null,
    val startMs: Long,
    val endMs: Long
)

/**
 * Exportador nativo de Videos de Letra en MP4 (720×1280 9:16, 30fps, H.264 + AAC 192 kbps):
 * - Dibuja la tarjeta translúcida centrada estilo Apple Music con degradado de la carátula,
 *   barrido karaoke progresivo sincronizado tanto en la letra original como en la traducción,
 *   y pie con carátula + título + artista + Frito Music.
 * - Extrae el fragmento exacto de audio de la canción (local MP3/FLAC/M4A/OGG/WAV o stream online),
 *   lo remuxa o transcodifica a AAC-LC y lo sincroniza cuadro a cuadro en un MP4 listo para
 *   guardar en Galería o compartir en WhatsApp, Instagram Stories y TikTok.
 */
object LyricVideoExporter {

    private const val TAG = "LyricVideoExporter"
    private const val VIDEO_WIDTH = 720
    private const val VIDEO_HEIGHT = 1280
    private const val VIDEO_FPS = 30
    private const val VIDEO_BITRATE = 4_200_000
    private const val FRAME_DURATION_US = 1_000_000L / VIDEO_FPS
    private const val MAX_CLIP_DURATION_MS = 30_000L
    private const val MIN_CLIP_DURATION_MS = 2_500L

    private data class EncodedAudioPacket(
        val data: ByteArray,
        val ptsUs: Long,
        val flags: Int
    )

    private data class PreparedAudioTrack(
        val format: MediaFormat,
        val packets: List<EncodedAudioPacket>
    )

    suspend fun exportLyricVideo(
        context: Context,
        title: String,
        artist: String,
        albumArtUri: String?,
        audioPath: String,
        videoId: String?,
        segments: List<TimedLyricSegment>,
        accentColorInt: Int,
        onProgress: (Float) -> Unit = {}
    ): File? = withContext(Dispatchers.IO) {
        val cleanSegments = segments.take(LyricCardShareHelper.MAX_LINES).filter { it.text.isNotBlank() }
        if (cleanSegments.isEmpty()) return@withContext null

        val clipStartMs = cleanSegments.first().startMs.coerceAtLeast(0L)
        val rawEndMs = cleanSegments.last().endMs + 400L
        val clipEndMs = rawEndMs
            .coerceAtLeast(clipStartMs + MIN_CLIP_DURATION_MS)
            .coerceAtMost(clipStartMs + MAX_CLIP_DURATION_MS)
        val clipDurationMs = (clipEndMs - clipStartMs).coerceAtLeast(MIN_CLIP_DURATION_MS)
        val totalFrames = ((clipDurationMs * VIDEO_FPS) / 1000L).toInt().coerceIn(VIDEO_FPS * 2, VIDEO_FPS * 32)

        val shareDir = File(context.cacheDir, "shared_cards").apply { mkdirs() }
        // Limpiar videos temporales viejos
        shareDir.listFiles()
            ?.filter { it.name.startsWith("frito_lyric_video_") && it.extension == "mp4" }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(3)
            ?.forEach { it.delete() }

        val outFile = File(shareDir, "frito_lyric_video_${System.currentTimeMillis()}.mp4")
        var tempDownloadedAudio: File? = null
        var coverBitmap: Bitmap? = null
        var scaledCover: Bitmap? = null
        var videoEncoder: MediaCodec? = null
        var inputSurface: android.view.Surface? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            onProgress(0.04f)
            coverBitmap = LyricCardShareHelper.loadCoverBitmap(context, albumArtUri)
            val (topColor, bottomColor) = LyricCardShareHelper.extractCardGradient(coverBitmap, accentColorInt)

            // 1. Preparar el fragmento exacto de audio AAC [clipStartMs, clipEndMs]
            onProgress(0.08f)
            val resolvedAudio = resolveLocalOrTempAudioFile(context, audioPath, videoId, shareDir)
            tempDownloadedAudio = resolvedAudio.second
            val preparedAudio = resolvedAudio.first?.let { source ->
                extractOrTranscodeAudioClip(
                    context = context,
                    source = source,
                    clipStartUs = clipStartMs * 1000L,
                    clipEndUs = clipEndMs * 1000L
                )
            }
            onProgress(0.20f)
            currentCoroutineContext().ensureActive()

            // 2. Precalcular diseño de tarjeta y tipografía (1 sola vez antes del bucle de cuadros)
            val cardRect = RectF(50f, 118f, VIDEO_WIDTH - 50f, VIDEO_HEIGHT - 118f)
            val padX = 44f
            val contentWidth = (cardRect.width() - padX * 2f).toInt().coerceAtLeast(220)
            val footerHeight = 112f
            val bodyTopLimit = cardRect.top + 48f
            val bodyBottomLimit = cardRect.bottom - footerHeight - 32f
            val maxBodyHeight = (bodyBottomLimit - bodyTopLimit).coerceAtLeast(240f)

            val hasAnyTranslation = cleanSegments.any { !it.translatedText.isNullOrBlank() }
            var origTextSize = when {
                cleanSegments.size >= 6 -> if (hasAnyTranslation) 26f else 30f
                cleanSegments.size >= 4 -> if (hasAnyTranslation) 31f else 36f
                else -> if (hasAnyTranslation) 36f else 42f
            }

            var blockGap = 20f
            var measuredHeights: List<Triple<Int, Int, Int>> = emptyList() // (origH, transH, totalH)
            var totalBlockHeight = 0f

            for (attempt in 0 until 8) {
                val transTextSize = (origTextSize * 0.62f).coerceAtLeast(16f)
                blockGap = (origTextSize * 0.54f).coerceIn(10f, 24f)
                val measureOrigPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = origTextSize
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val measureTransPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = transTextSize
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                }
                val heights = cleanSegments.map { seg ->
                    val oH = StaticLayout.Builder.obtain(seg.text, 0, seg.text.length, measureOrigPaint, contentWidth)
                        .setLineSpacing(3f, 1.03f)
                        .build().height
                    val tr = seg.translatedText?.trim().orEmpty()
                    val tH = if (tr.isNotBlank() && !tr.equals(seg.text, ignoreCase = true)) {
                        StaticLayout.Builder.obtain(tr, 0, tr.length, measureTransPaint, contentWidth)
                            .setLineSpacing(2f, 1.03f)
                            .build().height
                    } else 0
                    Triple(oH, tH, oH + if (tH > 0) tH + 6 else 0)
                }
                val sum = heights.sumOf { it.third }.toFloat() + (heights.size - 1).coerceAtLeast(0) * blockGap
                measuredHeights = heights
                totalBlockHeight = sum
                if (sum <= maxBodyHeight || origTextSize <= 18f) break
                origTextSize -= 3f
            }
            val transTextSize = (origTextSize * 0.62f).coerceAtLeast(16f)

            val coverSize = 84f
            val coverLeft = cardRect.left + padX
            val coverTop = cardRect.bottom - 38f - coverSize
            val coverRect = RectF(coverLeft, coverTop, coverLeft + coverSize, coverTop + coverSize)
            if (coverBitmap != null) {
                scaledCover = Bitmap.createScaledBitmap(coverBitmap, coverSize.toInt(), coverSize.toInt(), true)
            }
            val coverClipPath = Path().apply {
                addRoundRect(coverRect, 16f, 16f, Path.Direction.CW)
            }

            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, VIDEO_WIDTH * 0.35f, VIDEO_HEIGHT.toFloat(),
                    topColor, bottomColor, Shader.TileMode.CLAMP
                )
            }
            val cardScrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(92, 12, 10, 14) }
            val cardGlassPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(42, 255, 255, 255) }
            val cardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                color = Color.argb(40, 255, 255, 255)
            }
            val coverPlaceholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(65, 255, 255, 255) }
            val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

            val metaStartX = coverRect.right + 18f
            val metaMaxWidth = (cardRect.right - padX - metaStartX - 120f).toInt().coerceAtLeast(120)
            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 25f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(192, 255, 255, 255)
                textSize = 19.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }
            val titleLayout = StaticLayout.Builder.obtain(title, 0, title.length, titlePaint, metaMaxWidth)
                .setMaxLines(1)
                .setEllipsize(android.text.TextUtils.TruncateAt.END)
                .build()
            val artistLayout = StaticLayout.Builder.obtain(artist, 0, artist.length, artistPaint, metaMaxWidth)
                .setMaxLines(1)
                .setEllipsize(android.text.TextUtils.TruncateAt.END)
                .build()
            val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(170, 255, 255, 255)
                textSize = 18f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.RIGHT
            }
            val origDrawPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = origTextSize
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val transDrawPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = transTextSize
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }

            // 3. Configurar codificador H.264 + MediaMuxer
            val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, VIDEO_WIDTH, VIDEO_HEIGHT).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, VIDEO_BITRATE)
                setInteger(MediaFormat.KEY_FRAME_RATE, VIDEO_FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                }
            }
            videoEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
            inputSurface = videoEncoder.createInputSurface()
            videoEncoder.start()

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var videoTrackIndex = -1
            var audioTrackIndex = -1
            var writtenVideoFrames = 0L
            val bufferInfo = MediaCodec.BufferInfo()

            fun drainVideoEncoder(endOfStream: Boolean) {
                val enc = videoEncoder ?: return
                val mx = muxer ?: return
                if (endOfStream) {
                    enc.signalEndOfInputStream()
                }
                while (true) {
                    val outIdx = enc.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                videoTrackIndex = mx.addTrack(enc.outputFormat)
                                if (preparedAudio != null) {
                                    audioTrackIndex = mx.addTrack(preparedAudio.format)
                                }
                                mx.start()
                                muxerStarted = true
                            }
                        }
                        outIdx >= 0 -> {
                            val encodedData = enc.getOutputBuffer(outIdx)
                            if (encodedData != null) {
                                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                                    bufferInfo.size = 0
                                }
                                if (bufferInfo.size > 0 && muxerStarted && videoTrackIndex >= 0) {
                                    encodedData.position(bufferInfo.offset)
                                    encodedData.limit(bufferInfo.offset + bufferInfo.size)
                                    // Sello determinista exacto a 30fps para sincronía 1.00x perfecta con el audio
                                    bufferInfo.presentationTimeUs = writtenVideoFrames * FRAME_DURATION_US
                                    mx.writeSampleData(videoTrackIndex, encodedData, bufferInfo)
                                    writtenVideoFrames++
                                }
                            }
                            enc.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            // 4. Renderizar cada cuadro a 30fps con barrido karaoke bilingüe
            val textStartX = cardRect.left + padX
            val blockStartY = bodyTopLimit + ((maxBodyHeight - totalBlockHeight) / 2f).coerceAtLeast(0f)

            for (frameIdx in 0 until totalFrames) {
                if (frameIdx % 10 == 0) currentCoroutineContext().ensureActive()
                val timeMs = clipStartMs + (frameIdx * 1000L) / VIDEO_FPS

                val canvas = inputSurface.lockCanvas(null)
                try {
                    // Fondo degradado + tarjeta translúcida
                    canvas.drawRect(0f, 0f, VIDEO_WIDTH.toFloat(), VIDEO_HEIGHT.toFloat(), bgPaint)
                    canvas.drawRoundRect(cardRect, 36f, 36f, cardScrimPaint)
                    canvas.drawRoundRect(cardRect, 36f, 36f, cardGlassPaint)
                    canvas.drawRoundRect(cardRect, 36f, 36f, cardBorderPaint)

                    // Dibujar todas las líneas con barrido progresivo en la línea activa
                    var drawY = blockStartY
                    cleanSegments.forEachIndexed { idx, seg ->
                        val (oH, tH, _) = measuredHeights[idx]
                        val isActive = timeMs in seg.startMs..seg.endMs
                        val isPast = timeMs > seg.endMs

                        if (drawY + oH <= bodyBottomLimit + 18f) {
                            val origSpannable = buildKaraokeSpannable(
                                text = seg.text,
                                isActive = isActive,
                                isPast = isPast,
                                progress = computeLineProgress(timeMs, seg.startMs, seg.endMs),
                                activeLitAlpha = 255,
                                activeUnlitAlpha = 112,
                                pastAlpha = 104,
                                futureAlpha = 80
                            )
                            val origLayout = StaticLayout.Builder.obtain(
                                origSpannable, 0, origSpannable.length, origDrawPaint, contentWidth
                            ).setLineSpacing(3f, 1.03f).build()
                            canvas.save()
                            canvas.translate(textStartX, drawY)
                            origLayout.draw(canvas)
                            canvas.restore()
                            drawY += oH

                            val tr = seg.translatedText?.trim().orEmpty()
                            if (tH > 0 && tr.isNotBlank()) {
                                drawY += 6f
                                val transSpannable = buildKaraokeSpannable(
                                    text = tr,
                                    isActive = isActive,
                                    isPast = isPast,
                                    progress = computeLineProgress(timeMs, seg.startMs, seg.endMs),
                                    activeLitAlpha = 220,
                                    activeUnlitAlpha = 86,
                                    pastAlpha = 74,
                                    futureAlpha = 56
                                )
                                val transLayout = StaticLayout.Builder.obtain(
                                    transSpannable, 0, transSpannable.length, transDrawPaint, contentWidth
                                ).setLineSpacing(2f, 1.03f).build()
                                canvas.save()
                                canvas.translate(textStartX, drawY)
                                transLayout.draw(canvas)
                                canvas.restore()
                                drawY += tH
                            }
                            if (idx < cleanSegments.lastIndex) drawY += blockGap
                        }
                    }

                    // Pie inferior dentro de la tarjeta (carátula + título + artista + Frito Music)
                    if (scaledCover != null) {
                        val save = canvas.save()
                        canvas.clipPath(coverClipPath)
                        canvas.drawBitmap(scaledCover, coverLeft, coverTop, bmpPaint)
                        canvas.restoreToCount(save)
                    } else {
                        canvas.drawRoundRect(coverRect, 16f, 16f, coverPlaceholderPaint)
                    }

                    val metaBlockH = titleLayout.height + 4f + artistLayout.height
                    val metaTop = coverTop + (coverSize - metaBlockH) / 2f
                    canvas.save()
                    canvas.translate(metaStartX, metaTop)
                    titleLayout.draw(canvas)
                    canvas.restore()
                    canvas.save()
                    canvas.translate(metaStartX, metaTop + titleLayout.height + 4f)
                    artistLayout.draw(canvas)
                    canvas.restore()
                    canvas.drawText("Frito Music", cardRect.right - padX, coverRect.centerY() + 6f, brandPaint)
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                drainVideoEncoder(endOfStream = false)
                if (frameIdx % 3 == 0) {
                    onProgress(0.20f + 0.70f * (frameIdx.toFloat() / totalFrames.toFloat()))
                }
            }

            drainVideoEncoder(endOfStream = true)

            // 5. Escribir todos los paquetes de audio AAC sincronizados [0 .. clipDurationUs]
            if (muxerStarted && audioTrackIndex >= 0 && preparedAudio != null) {
                val audioInfo = MediaCodec.BufferInfo()
                val maxVideoPtsUs = writtenVideoFrames * FRAME_DURATION_US
                for (pkt in preparedAudio.packets) {
                    if (pkt.ptsUs > maxVideoPtsUs + 200_000L) break
                    val buf = ByteBuffer.wrap(pkt.data)
                    audioInfo.set(0, pkt.data.size, pkt.ptsUs, pkt.flags)
                    muxer.writeSampleData(audioTrackIndex, buf, audioInfo)
                }
            }

            onProgress(1.0f)
            if (muxerStarted) {
                muxer.stop()
                muxerStarted = false
            }
            if (outFile.exists() && outFile.length() > 1024L) outFile else null
        } catch (err: Exception) {
            Log.e(TAG, "Error exportando video de letra", err)
            runCatching { outFile.delete() }
            null
        } finally {
            runCatching { if (muxerStarted) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { videoEncoder?.stop() }
            runCatching { videoEncoder?.release() }
            runCatching { inputSurface?.release() }
            runCatching { scaledCover?.recycle() }
            runCatching { coverBitmap?.recycle() }
            runCatching { tempDownloadedAudio?.delete() }
        }
    }

    private fun computeLineProgress(timeMs: Long, startMs: Long, endMs: Long): Float {
        val dur = (endMs - startMs).coerceAtLeast(300L)
        return ((timeMs - startMs).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
    }

    private fun buildKaraokeSpannable(
        text: String,
        isActive: Boolean,
        isPast: Boolean,
        progress: Float,
        activeLitAlpha: Int,
        activeUnlitAlpha: Int,
        pastAlpha: Int,
        futureAlpha: Int
    ): SpannableStringBuilder {
        val sb = SpannableStringBuilder(text)
        if (text.isEmpty()) return sb
        if (!isActive) {
            val alpha = if (isPast) pastAlpha else futureAlpha
            sb.setSpan(
                ForegroundColorSpan(Color.argb(alpha, 255, 255, 255)),
                0,
                text.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            return sb
        }
        val exactChars = text.length * progress
        val litCount = exactChars.toInt().coerceIn(0, text.length)
        val frac = (exactChars - litCount).coerceIn(0f, 1f)
        if (litCount > 0) {
            sb.setSpan(
                ForegroundColorSpan(Color.argb(activeLitAlpha, 255, 255, 255)),
                0,
                litCount,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        if (litCount < text.length) {
            val leadAlpha = (activeUnlitAlpha + ((activeLitAlpha - activeUnlitAlpha) * frac).toInt()).coerceIn(0, 255)
            sb.setSpan(
                ForegroundColorSpan(Color.argb(leadAlpha, 255, 255, 255)),
                litCount,
                litCount + 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            if (litCount + 1 < text.length) {
                sb.setSpan(
                    ForegroundColorSpan(Color.argb(activeUnlitAlpha, 255, 255, 255)),
                    litCount + 1,
                    text.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }
        return sb
    }

    /**
     * Resuelve el origen de audio: archivo local / content:// directo, o descarga temporal rápida
     * cuando se trata de una canción en streaming online.
     * Devuelve (dataSource: String?, tempFileToDelete: File?).
     */
    private fun resolveLocalOrTempAudioFile(
        context: Context,
        audioPath: String,
        videoId: String?,
        cacheDir: File
    ): Pair<String?, File?> {
        if (audioPath.isBlank()) return null to null
        if (!audioPath.startsWith("http://") && !audioPath.startsWith("https://")) {
            return audioPath to null
        }
        val resolvedUrl = videoId?.let { YouTubeRepository.getLastResolvedUrl(it) } ?: audioPath
        val tempFile = File(cacheDir, "tmp_lyric_audio_${System.currentTimeMillis()}.dat")
        return runCatching {
            val req = Request.Builder().url(resolvedUrl).build()
            PlaybackHttpClient.client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null to null
                val body = resp.body
                FileOutputStream(tempFile).use { fos ->
                    body.byteStream().use { input ->
                        input.copyTo(fos)
                    }
                }
            }
            if (tempFile.exists() && tempFile.length() > 4096L) {
                tempFile.absolutePath to tempFile
            } else {
                tempFile.delete()
                null to null
            }
        }.getOrElse { err ->
            Log.w(TAG, "No se pudo descargar el audio online para el video de letra: ${err.message}")
            runCatching { tempFile.delete() }
            null to null
        }
    }

    /**
     * Extrae el tramo exacto [clipStartUs, clipEndUs] de cualquier formato de audio:
     * - Si el archivo ya es AAC (M4A/MP4): copia directa en <50ms sin pérdida.
     * - Si es MP3, FLAC, Opus, Vorbis o WAV: decodifica a PCM y recodifica a AAC-LC 192 kbps
     *   para máxima compatibilidad con WhatsApp, Instagram y Galería Android.
     */
    private fun extractOrTranscodeAudioClip(
        context: Context,
        source: String,
        clipStartUs: Long,
        clipEndUs: Long
    ): PreparedAudioTrack? {
        val extractor = MediaExtractor()
        return try {
            if (source.startsWith("content://")) {
                extractor.setDataSource(context, Uri.parse(source), null)
            } else if (source.startsWith("file://")) {
                extractor.setDataSource(Uri.parse(source).path ?: source)
            } else {
                extractor.setDataSource(source)
            }

            var audioTrackIdx = -1
            var srcFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    srcFormat = fmt
                    break
                }
            }
            if (audioTrackIdx < 0 || srcFormat == null) return null
            extractor.selectTrack(audioTrackIdx)

            val srcMime = srcFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            if (srcMime == MediaFormat.MIMETYPE_AUDIO_AAC) {
                // Camino rápido: remux directo de paquetes AAC
                extractor.seekTo(clipStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                val packets = mutableListOf<EncodedAudioPacket>()
                val buf = ByteBuffer.allocate(256 * 1024)
                var firstPtsUs = -1L
                while (true) {
                    buf.clear()
                    val size = extractor.readSampleData(buf, 0)
                    if (size < 0) break
                    val sampleTime = extractor.sampleTime
                    if (sampleTime > clipEndUs) break
                    if (sampleTime >= clipStartUs) {
                        if (firstPtsUs < 0L) firstPtsUs = sampleTime
                        val bytes = ByteArray(size)
                        buf.position(0)
                        buf.get(bytes)
                        val flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else 0
                        packets.add(EncodedAudioPacket(bytes, (sampleTime - firstPtsUs).coerceAtLeast(0L), flags))
                    }
                    if (!extractor.advance()) break
                }
                if (packets.isNotEmpty()) PreparedAudioTrack(srcFormat, packets) else null
            } else {
                transcodeToAacClip(extractor, srcFormat, srcMime, clipStartUs, clipEndUs)
            }
        } catch (err: Exception) {
            Log.w(TAG, "No se pudo preparar la pista de audio: ${err.message}")
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun transcodeToAacClip(
        extractor: MediaExtractor,
        srcFormat: MediaFormat,
        srcMime: String,
        clipStartUs: Long,
        clipEndUs: Long
    ): PreparedAudioTrack? {
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        return try {
            val sampleRate = srcFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channelCount = srcFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)

            decoder = MediaCodec.createDecoderByType(srcMime).apply {
                configure(srcFormat, null, null, 0)
                start()
            }

            val aacFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channelCount).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 128 * 1024)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(aacFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }

            // Buscar ligeramente antes del inicio del clip para que el decodificador estabilice
            extractor.seekTo((clipStartUs - 200_000L).coerceAtLeast(0L), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            val packets = mutableListOf<EncodedAudioPacket>()
            var encoderOutputFormat: MediaFormat? = null
            var extractorDone = false
            var decoderDone = false
            var encoderInputEosSent = false
            var encoderDone = false
            var totalPcmFramesFed = 0L
            val bytesPerFrame = (channelCount * 2).coerceAtLeast(2)

            fun drainAacEncoder() {
                while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(encInfo, 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> break
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            encoderOutputFormat = encoder.outputFormat
                        }
                        outIdx >= 0 -> {
                            val outBuf = encoder.getOutputBuffer(outIdx)
                            if (outBuf != null) {
                                if ((encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                                    encInfo.size = 0
                                }
                                if (encInfo.size > 0) {
                                    outBuf.position(encInfo.offset)
                                    outBuf.limit(encInfo.offset + encInfo.size)
                                    val bytes = ByteArray(encInfo.size)
                                    outBuf.get(bytes)
                                    packets.add(EncodedAudioPacket(bytes, encInfo.presentationTimeUs.coerceAtLeast(0L), 0))
                                }
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                encoderDone = true
                                break
                            }
                        }
                    }
                }
            }

            fun feedPcmToEncoder(pcmBytes: ByteArray) {
                var offset = 0
                while (offset < pcmBytes.size) {
                    val inIdx = encoder.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = encoder.getInputBuffer(inIdx) ?: break
                        inBuf.clear()
                        val chunk = minOf(inBuf.remaining(), pcmBytes.size - offset)
                        inBuf.put(pcmBytes, offset, chunk)
                        val ptsUs = (totalPcmFramesFed * 1_000_000L) / sampleRate
                        encoder.queueInputBuffer(inIdx, 0, chunk, ptsUs, 0)
                        totalPcmFramesFed += (chunk / bytesPerFrame).toLong()
                        offset += chunk
                    }
                    drainAacEncoder()
                }
            }

            while (!encoderDone) {
                // 1. Alimentar el decodificador desde MediaExtractor
                if (!extractorDone) {
                    val inIdx = decoder.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            val sampleTime = extractor.sampleTime
                            if (sampleSize < 0 || sampleTime > clipEndUs + 250_000L) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                extractorDone = true
                            } else {
                                decoder.queueInputBuffer(inIdx, 0, sampleSize, sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                // 2. Recoger PCM decodificado dentro de [clipStartUs, clipEndUs] y pasarlo al codificador AAC
                if (!decoderDone) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 5_000L)
                    if (outIdx >= 0) {
                        val outBuf = decoder.getOutputBuffer(outIdx)
                        if (outBuf != null && decInfo.size > 0) {
                            val pts = decInfo.presentationTimeUs
                            if (pts >= clipStartUs && pts <= clipEndUs) {
                                outBuf.position(decInfo.offset)
                                outBuf.limit(decInfo.offset + decInfo.size)
                                val pcm = ByteArray(decInfo.size)
                                outBuf.get(pcm)
                                feedPcmToEncoder(pcm)
                            }
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            decoderDone = true
                        }
                    }
                } else if (!encoderInputEosSent) {
                    val inIdx = encoder.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val ptsUs = (totalPcmFramesFed * 1_000_000L) / sampleRate
                        encoder.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        encoderInputEosSent = true
                    }
                }

                drainAacEncoder()
            }

            val finalFmt = encoderOutputFormat
            if (finalFmt != null && packets.isNotEmpty()) PreparedAudioTrack(finalFmt, packets) else null
        } catch (err: Exception) {
            Log.w(TAG, "Error transcodificando audio a AAC: ${err.message}")
            null
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
        }
    }

    /**
     * Guarda el video MP4 en la Galería del dispositivo (Movies/FritoMusic).
     */
    suspend fun saveVideoToGallery(
        context: Context,
        videoFile: File,
        title: String
    ): Boolean = withContext(Dispatchers.IO) {
        val safeName = LyricCardShareHelper.sanitizeFilename(title).ifBlank { "FritoLyricVideo" }
        val fileName = "${safeName}_${System.currentTimeMillis()}.mp4"
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/FritoMusic")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@runCatching false
                resolver.openOutputStream(uri)?.use { out ->
                    videoFile.inputStream().use { it.copyTo(out) }
                } ?: return@runCatching false
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "FritoMusic")
                dir.mkdirs()
                val dest = File(dir, fileName)
                videoFile.copyTo(dest, overwrite = true)
                MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf("video/mp4"), null)
                true
            }
        }.onFailure { err ->
            Log.e(TAG, "Error guardando video en galería", err)
        }.getOrDefault(false)
    }

    /**
     * Comparte el video MP4 hacia WhatsApp, Instagram Stories, TikTok o cualquier app instalada.
     */
    suspend fun shareVideoFile(
        context: Context,
        videoFile: File,
        title: String,
        artist: String
    ): Boolean = withContext(Dispatchers.Main) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", videoFile)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "video/mp4"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, "$title — $artist • Compartido desde Frito Music")
                clipData = android.content.ClipData.newRawUri("Video de letra", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Compartir video de letra").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }
}
