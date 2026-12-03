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
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.util.Log
import androidx.core.content.FileProvider
import com.frito.music.data.network.yt.PlaybackHttpClient
import com.frito.music.data.network.yt.StreamClientUtils
import com.frito.music.data.network.yt.YouTubeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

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
    private const val EXPORT_OVERALL_TIMEOUT_MS = 60_000L
    private const val ENCODE_LOOP_TIMEOUT_MS = 45_000L
    private const val DRAIN_EOS_TIMEOUT_MS = 5_000L
    private const val DRAIN_STEP_TIMEOUT_MS = 1_500L
    private const val DRAIN_EOS_MAX_TRY_AGAIN = 150
    private const val STREAM_URL_RESOLVE_TIMEOUT_MS = 8_000L
    private const val MAX_AUDIO_DOWNLOAD_BYTES = 25L * 1024L * 1024L
    private const val AUDIO_TRANSCODE_TIMEOUT_MS = 18_000L
    private const val AUDIO_TRANSCODE_MAX_IDLE_ITERS = 250

    private val audioDownloadClient by lazy {
        PlaybackHttpClient.client.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(18, TimeUnit.SECONDS)
            .build()
    }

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
        var baseBitmap: Bitmap? = null
        var frameBitmap: Bitmap? = null
        var videoEncoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var writtenVideoFrames = 0L

        suspend fun reportProgress(pct: Float) {
            withContext(Dispatchers.Main.immediate) {
                onProgress(pct.coerceIn(0f, 1f))
            }
        }

        try {
            withTimeoutOrNull(EXPORT_OVERALL_TIMEOUT_MS) {
                reportProgress(0.04f)
                coverBitmap = LyricCardShareHelper.loadCoverBitmap(context, albumArtUri)
                val (topColor, bottomColor) = LyricCardShareHelper.extractCardGradient(coverBitmap, accentColorInt)

                // 1. Preparar el fragmento exacto de audio AAC [clipStartMs, clipEndMs]
                reportProgress(0.08f)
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
                reportProgress(0.20f)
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
                val loadedCover = coverBitmap
                val renderedCover = loadedCover?.let {
                    Bitmap.createScaledBitmap(it, coverSize.toInt(), coverSize.toInt(), true)
                }.also { scaledCover = it }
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

                // Plantilla estática pre-renderizada (fondo + tarjeta + pie + carátula) para evitar
                // redibujar y convertir toda la pantalla en cada frame.
                val renderedBase = Bitmap.createBitmap(VIDEO_WIDTH, VIDEO_HEIGHT, Bitmap.Config.ARGB_8888)
                baseBitmap = renderedBase
                Canvas(renderedBase).apply {
                    drawRect(0f, 0f, VIDEO_WIDTH.toFloat(), VIDEO_HEIGHT.toFloat(), bgPaint)
                    drawRoundRect(cardRect, 36f, 36f, cardScrimPaint)
                    drawRoundRect(cardRect, 36f, 36f, cardGlassPaint)
                    drawRoundRect(cardRect, 36f, 36f, cardBorderPaint)

                    if (renderedCover != null) {
                        val save = save()
                        clipPath(coverClipPath)
                        drawBitmap(renderedCover, coverLeft, coverTop, bmpPaint)
                        restoreToCount(save)
                    } else {
                        drawRoundRect(coverRect, 16f, 16f, coverPlaceholderPaint)
                    }

                    val metaBlockH = titleLayout.height + 4f + artistLayout.height
                    val metaTop = coverTop + (coverSize - metaBlockH) / 2f
                    save()
                    translate(metaStartX, metaTop)
                    titleLayout.draw(this)
                    restore()
                    save()
                    translate(metaStartX, metaTop + titleLayout.height + 4f)
                    artistLayout.draw(this)
                    restore()
                    drawText("Frito Music", cardRect.right - padX, coverRect.centerY() + 6f, brandPaint)
                }

                val workingFrameBitmap = renderedBase.copy(Bitmap.Config.ARGB_8888, true)
                frameBitmap = workingFrameBitmap
                val frameCanvas = Canvas(workingFrameBitmap)

                val lumaSize = VIDEO_WIDTH * VIDEO_HEIGHT
                val chromaSize = (VIDEO_WIDTH / 2) * (VIDEO_HEIGHT / 2)
                val baseY = ByteArray(lumaSize)
                val baseU = ByteArray(chromaSize)
                val baseV = ByteArray(chromaSize)
                run {
                    val fullPixels = IntArray(lumaSize)
                    renderedBase.getPixels(fullPixels, 0, VIDEO_WIDTH, 0, 0, VIDEO_WIDTH, VIDEO_HEIGHT)
                    argbToYuv420DirtyRect(
                        dirtyPixels = fullPixels,
                        dirtyLeft = 0,
                        dirtyTop = 0,
                        dirtyWidth = VIDEO_WIDTH,
                        dirtyHeight = VIDEO_HEIGHT,
                        frameWidth = VIDEO_WIDTH,
                        outY = baseY,
                        outU = baseU,
                        outV = baseV
                    )
                }

                val workY = ByteArray(lumaSize)
                val workU = ByteArray(chromaSize)
                val workV = ByteArray(chromaSize)

                val dirtyLeft = ((cardRect.left + padX - 4f).toInt().coerceAtLeast(0)) and -2
                val dirtyTop = ((bodyTopLimit - 8f).toInt().coerceAtLeast(0)) and -2
                val dirtyRight = (((cardRect.right - padX + 4f).toInt().coerceAtMost(VIDEO_WIDTH) + 1) and -2)
                    .coerceAtMost(VIDEO_WIDTH)
                val dirtyBottom = (((bodyBottomLimit + 24f).toInt().coerceAtMost(VIDEO_HEIGHT) + 1) and -2)
                    .coerceAtMost(VIDEO_HEIGHT)
                val dirtyW = (dirtyRight - dirtyLeft).coerceAtLeast(0)
                val dirtyH = (dirtyBottom - dirtyTop).coerceAtLeast(0)
                val dirtyAndroidRect = Rect(dirtyLeft, dirtyTop, dirtyRight, dirtyBottom)
                val dirtyPixels = IntArray(dirtyW * dirtyH)

                // 3. Configurar codificador H.264 con entrada YUV420Flexible (sin Surface.lockCanvas) + MediaMuxer
                val videoFormat = createAvcVideoFormat()
                val encoderCandidates = findAvcYuvEncoderCandidates()
                var candidateCursor = 0
                fun openNextEncoder(): MediaCodec {
                    while (candidateCursor < encoderCandidates.size) {
                        val name = encoderCandidates[candidateCursor++]
                        val opened = runCatching { configureAndStartAvcEncoder(name, videoFormat) }.getOrNull()
                        if (opened != null) return opened
                    }
                    return configureAndStartAvcEncoder(null, videoFormat)
                }
                videoEncoder = openNextEncoder()

                val activeMuxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    .also { muxer = it }
                var videoTrackIndex = -1
                var audioTrackIndex = -1
                val bufferInfo = MediaCodec.BufferInfo()

                suspend fun drainVideoEncoder(endOfStream: Boolean) {
                    val enc = videoEncoder ?: return
                    val mx = activeMuxer
                    val deadlineMs = SystemClock.elapsedRealtime() + if (endOfStream) DRAIN_EOS_TIMEOUT_MS else DRAIN_STEP_TIMEOUT_MS
                    var consecutiveTryAgain = 0
                    val waitUs = if (endOfStream) 10_000L else 0L

                    while (SystemClock.elapsedRealtime() < deadlineMs) {
                        currentCoroutineContext().ensureActive()
                        val outIdx = enc.dequeueOutputBuffer(bufferInfo, waitUs)
                        when {
                            outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                                if (!endOfStream) break
                                consecutiveTryAgain++
                                if (consecutiveTryAgain >= DRAIN_EOS_MAX_TRY_AGAIN) {
                                    Log.w(TAG, "Timeout esperando EOS del codificador de video")
                                    break
                                }
                            }
                            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                consecutiveTryAgain = 0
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
                                consecutiveTryAgain = 0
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

                // 4. Renderizar cada cuadro en memoria y enviarlo por Image YUV420 al codificador
                val textStartX = cardRect.left + padX
                val blockStartY = bodyTopLimit + ((maxBodyHeight - totalBlockHeight) / 2f).coerceAtLeast(0f)
                val encodeStartMs = SystemClock.elapsedRealtime()

                suspend fun dequeueInputBufferBounded(enc: MediaCodec, allowDrain: Boolean): Int {
                    val waitStart = SystemClock.elapsedRealtime()
                    while (SystemClock.elapsedRealtime() - waitStart < 4_000L &&
                        SystemClock.elapsedRealtime() - encodeStartMs < ENCODE_LOOP_TIMEOUT_MS
                    ) {
                        currentCoroutineContext().ensureActive()
                        val idx = enc.dequeueInputBuffer(10_000L)
                        if (idx >= 0) return idx
                        if (allowDrain) drainVideoEncoder(endOfStream = false)
                    }
                    return -1
                }

                for (frameIdx in 0 until totalFrames) {
                    currentCoroutineContext().ensureActive()
                    if (SystemClock.elapsedRealtime() - encodeStartMs >= ENCODE_LOOP_TIMEOUT_MS) {
                        Log.w(TAG, "Limite de tiempo alcanzado en bucle de codificacion de video")
                        break
                    }
                    val timeMs = clipStartMs + (frameIdx * 1000L) / VIDEO_FPS

                    // Restaurar únicamente la región del texto sobre frameBitmap y dibujar las letras karaoke
                    if (dirtyW > 0 && dirtyH > 0) {
                        frameCanvas.drawBitmap(renderedBase, dirtyAndroidRect, dirtyAndroidRect, null)
                    }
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
                            frameCanvas.save()
                            frameCanvas.translate(textStartX, drawY)
                            origLayout.draw(frameCanvas)
                            frameCanvas.restore()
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
                                frameCanvas.save()
                                frameCanvas.translate(textStartX, drawY)
                                transLayout.draw(frameCanvas)
                                frameCanvas.restore()
                                drawY += tH
                            }
                            if (idx < cleanSegments.lastIndex) drawY += blockGap
                        }
                    }

                    System.arraycopy(baseY, 0, workY, 0, lumaSize)
                    System.arraycopy(baseU, 0, workU, 0, chromaSize)
                    System.arraycopy(baseV, 0, workV, 0, chromaSize)
                    if (dirtyW > 0 && dirtyH > 0) {
                        workingFrameBitmap.getPixels(dirtyPixels, 0, dirtyW, dirtyLeft, dirtyTop, dirtyW, dirtyH)
                        argbToYuv420DirtyRect(
                            dirtyPixels = dirtyPixels,
                            dirtyLeft = dirtyLeft,
                            dirtyTop = dirtyTop,
                            dirtyWidth = dirtyW,
                            dirtyHeight = dirtyH,
                            frameWidth = VIDEO_WIDTH,
                            outY = workY,
                            outU = workU,
                            outV = workV
                        )
                    }

                    var activeEnc = videoEncoder ?: break
                    var inIdx = dequeueInputBufferBounded(activeEnc, allowDrain = true)
                    if (inIdx < 0) {
                        Log.w(TAG, "No se pudo obtener buffer de entrada de video en frame $frameIdx")
                        break
                    }

                    // Consultar capacidad ANTES de llamar getInputImage(inIdx)
                    var maxCap = activeEnc.getInputBuffer(inIdx)?.capacity() ?: (lumaSize + chromaSize * 2)
                    var inputImage = activeEnc.getInputImage(inIdx)

                    // Si un codec hardware devuelve null en el primer frame, reintentar con fallback software
                    if (inputImage == null && frameIdx == 0 && writtenVideoFrames == 0L && !muxerStarted) {
                        while (inputImage == null && candidateCursor < encoderCandidates.size) {
                            Log.w(TAG, "Codec no expuso InputImage; cambiando a siguiente candidato H.264")
                            runCatching { activeEnc.stop() }
                            runCatching { activeEnc.release() }
                            activeEnc = openNextEncoder()
                            videoEncoder = activeEnc
                            inIdx = dequeueInputBufferBounded(activeEnc, allowDrain = false)
                            if (inIdx < 0) break
                            maxCap = activeEnc.getInputBuffer(inIdx)?.capacity() ?: (lumaSize + chromaSize * 2)
                            inputImage = activeEnc.getInputImage(inIdx)
                        }
                    }

                    if (inputImage == null || inIdx < 0) {
                        throw IllegalStateException("MediaCodec no proporciono InputImage YUV420")
                    }

                    try {
                        writeYuv420ToInputImage(inputImage, workY, workU, workV, VIDEO_WIDTH, VIDEO_HEIGHT)
                    } finally {
                        inputImage.close()
                    }

                    val inFmt = runCatching { activeEnc.inputFormat }.getOrNull()
                    val fmtStride = inFmt?.takeIf { it.containsKey(MediaFormat.KEY_STRIDE) }
                        ?.getInteger(MediaFormat.KEY_STRIDE) ?: VIDEO_WIDTH
                    val fmtSliceH = inFmt?.takeIf { it.containsKey(MediaFormat.KEY_SLICE_HEIGHT) }
                        ?.getInteger(MediaFormat.KEY_SLICE_HEIGHT) ?: VIDEO_HEIGHT
                    val stride = fmtStride.coerceAtLeast(VIDEO_WIDTH)
                    val sliceH = fmtSliceH.coerceAtLeast(VIDEO_HEIGHT)
                    val yuvMinSize = stride * sliceH * 3 / 2
                    val expectedYuv = lumaSize + chromaSize * 2
                    val queueSize = minOf(maxOf(yuvMinSize, expectedYuv), maxCap)

                    activeEnc.queueInputBuffer(inIdx, 0, queueSize, frameIdx * FRAME_DURATION_US, 0)
                    drainVideoEncoder(endOfStream = false)

                    if (frameIdx % 3 == 0) {
                        reportProgress(0.20f + 0.70f * (frameIdx.toFloat() / totalFrames.toFloat()))
                    }
                }

                // Señalizar EOS explícito en el buffer de entrada y drenar con timeout acotado
                val finalEnc = videoEncoder
                if (finalEnc != null) {
                    val eosIdx = dequeueInputBufferBounded(finalEnc, allowDrain = true)
                    if (eosIdx >= 0) {
                        finalEnc.queueInputBuffer(
                            eosIdx,
                            0,
                            0,
                            totalFrames * FRAME_DURATION_US,
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM
                        )
                    }
                    drainVideoEncoder(endOfStream = true)
                }

                // 5. Escribir todos los paquetes de audio AAC sincronizados [0 .. clipDurationUs]
                if (muxerStarted && audioTrackIndex >= 0 && preparedAudio != null && writtenVideoFrames > 0L) {
                    val audioInfo = MediaCodec.BufferInfo()
                    val maxVideoPtsUs = writtenVideoFrames * FRAME_DURATION_US
                    var lastWrittenAudioPtsUs = -1L
                    for (pkt in preparedAudio.packets) {
                        if (pkt.ptsUs > maxVideoPtsUs + 200_000L) break
                        val monotonicPts = if (lastWrittenAudioPtsUs >= 0L) {
                            maxOf(lastWrittenAudioPtsUs + 1L, pkt.ptsUs)
                        } else pkt.ptsUs.coerceAtLeast(0L)
                        lastWrittenAudioPtsUs = monotonicPts
                        val buf = ByteBuffer.wrap(pkt.data)
                        audioInfo.set(0, pkt.data.size, monotonicPts, pkt.flags)
                        activeMuxer.writeSampleData(audioTrackIndex, buf, audioInfo)
                    }
                }

                if (muxerStarted && writtenVideoFrames > 0L) {
                    activeMuxer.stop()
                    muxerStarted = false
                }
                reportProgress(1.0f)
                if (writtenVideoFrames > 0L && outFile.exists() && outFile.length() > 1024L) outFile else null
            }.also { timedResult ->
                if (timedResult == null) {
                    Log.w(TAG, "Exportacion de video excedio el tiempo maximo de ${EXPORT_OVERALL_TIMEOUT_MS}ms")
                    runCatching { outFile.delete() }
                }
            }
        } catch (ce: CancellationException) {
            runCatching { outFile.delete() }
            throw ce
        } catch (err: Exception) {
            Log.e(TAG, "Error exportando video de letra", err)
            runCatching { outFile.delete() }
            null
        } finally {
            runCatching { if (muxerStarted && writtenVideoFrames > 0L) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { videoEncoder?.stop() }
            runCatching { videoEncoder?.release() }
            runCatching { frameBitmap?.recycle() }
            runCatching { baseBitmap?.recycle() }
            runCatching { scaledCover?.recycle() }
            runCatching { coverBitmap?.recycle() }
            runCatching { tempDownloadedAudio?.delete() }
        }
    }

    private fun createAvcVideoFormat(): MediaFormat =
        MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, VIDEO_WIDTH, VIDEO_HEIGHT).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, VIDEO_BITRATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, VIDEO_FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            }
        }

    private fun isSoftwareCodecInfo(info: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return info.isSoftwareOnly
        }
        val name = info.name
        return name.startsWith("OMX.google.", ignoreCase = true) ||
            name.startsWith("c2.android.", ignoreCase = true) ||
            name.contains(".sw.", ignoreCase = true)
    }

    private fun findAvcYuvEncoderCandidates(): List<String> {
        val infos = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos }
            .getOrElse { emptyArray() }
        val hw = mutableListOf<String>()
        val aospSw = mutableListOf<String>()
        val otherSw = mutableListOf<String>()

        for (info in infos) {
            if (!info.isEncoder) continue
            val supportsAvc = info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) }
            if (!supportsAvc) continue
            val supportsYuvFlex = runCatching {
                info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                    .colorFormats
                    .contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            }.getOrDefault(false)
            if (!supportsYuvFlex) continue

            val name = info.name
            if (!isSoftwareCodecInfo(info)) {
                hw.add(name)
            } else if (name.equals("c2.android.avc.encoder", ignoreCase = true) ||
                name.equals("OMX.google.h264.encoder", ignoreCase = true)
            ) {
                aospSw.add(name)
            } else {
                otherSw.add(name)
            }
        }
        // Priorizar AOSP software conocidos al frente de los software restantes
        aospSw.sortBy { if (it.startsWith("c2.", ignoreCase = true)) 0 else 1 }
        return hw + aospSw + otherSw
    }

    private fun configureAndStartAvcEncoder(codecName: String?, videoFormat: MediaFormat): MediaCodec =
        (if (codecName != null) {
            MediaCodec.createByCodecName(codecName)
        } else {
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        }).apply {
            configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            start()
        }

    private fun writeYuv420ToInputImage(
        image: Image,
        yBytes: ByteArray,
        uBytes: ByteArray,
        vBytes: ByteArray,
        width: Int,
        height: Int
    ) {
        val planes = image.planes
        if (planes.size < 3) throw IllegalStateException("InputImage YUV420 requiere 3 planos")
        writePlaneData(planes[0], yBytes, width, height)
        writePlaneData(planes[1], uBytes, width / 2, height / 2)
        writePlaneData(planes[2], vBytes, width / 2, height / 2)
    }

    private fun writePlaneData(
        plane: Image.Plane,
        src: ByteArray,
        width: Int,
        height: Int
    ) {
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        if (pixelStride == 1 && rowStride == width) {
            buffer.position(0)
            buffer.put(src, 0, width * height)
            return
        }
        for (row in 0 until height) {
            val srcRowOffset = row * width
            val dstRowOffset = row * rowStride
            if (pixelStride == 1) {
                buffer.position(dstRowOffset)
                buffer.put(src, srcRowOffset, width)
            } else {
                for (col in 0 until width) {
                    buffer.put(dstRowOffset + col * pixelStride, src[srcRowOffset + col])
                }
            }
        }
    }

    internal fun argbToYuv420DirtyRect(
        dirtyPixels: IntArray,
        dirtyLeft: Int,
        dirtyTop: Int,
        dirtyWidth: Int,
        dirtyHeight: Int,
        frameWidth: Int,
        outY: ByteArray,
        outU: ByteArray,
        outV: ByteArray
    ) {
        if (dirtyWidth <= 0 || dirtyHeight <= 0) return
        val chromaStride = frameWidth shr 1
        for (dy in 0 until dirtyHeight) {
            val fy = dirtyTop + dy
            val yRowOffset = fy * frameWidth + dirtyLeft
            val pxRowOffset = dy * dirtyWidth
            val isEvenY = (fy and 1) == 0
            val uvRowOffset = (fy shr 1) * chromaStride
            for (dx in 0 until dirtyWidth) {
                val argb = dirtyPixels[pxRowOffset + dx]
                val r = (argb ushr 16) and 0xFF
                val g = (argb ushr 8) and 0xFF
                val b = argb and 0xFF

                val yVal = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(16, 235)
                outY[yRowOffset + dx] = yVal.toByte()

                val fx = dirtyLeft + dx
                if (isEvenY && (fx and 1) == 0) {
                    val uVal = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(16, 240)
                    val vVal = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(16, 240)
                    val uvIdx = uvRowOffset + (fx shr 1)
                    outU[uvIdx] = uVal.toByte()
                    outV[uvIdx] = vVal.toByte()
                }
            }
        }
    }

    internal fun isRemoteOrVirtualAudioPath(audioPath: String, videoId: String?): Boolean {
        val trimmed = audioPath.trim()
        if (trimmed.isEmpty()) return !videoId.isNullOrBlank()
        return trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("fritostream://", ignoreCase = true)
    }

    internal fun extractVideoIdFromSource(audioPath: String, videoId: String?): String? {
        videoId?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val trimmed = audioPath.trim()
        if (trimmed.startsWith("fritostream://", ignoreCase = true)) {
            return trimmed.substring("fritostream://".length)
                .substringBefore('?')
                .substringBefore('/')
                .trim()
                .takeIf { it.isNotEmpty() }
        }
        return null
    }

    internal fun buildYoutubeBoundedRangeHeader(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val host = uri.host ?: return null
        if (!StreamClientUtils.isYouTubeMediaHost(host)) return null
        val rawQuery = uri.rawQuery ?: return null
        val clen = rawQuery.split('&')
            .firstNotNullOfOrNull { pair ->
                val eq = pair.indexOf('=')
                if (eq > 0 && pair.substring(0, eq) == "clen") {
                    pair.substring(eq + 1).toLongOrNull()
                } else null
            }
            ?.takeIf { it > 0L }
            ?: return null
        return "bytes=0-${clen - 1L}"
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
    private suspend fun resolveLocalOrTempAudioFile(
        context: Context,
        audioPath: String,
        videoId: String?,
        cacheDir: File
    ): Pair<String?, File?> {
        if (!isRemoteOrVirtualAudioPath(audioPath, videoId)) {
            return if (audioPath.isNotBlank()) audioPath to null else null to null
        }
        val effectiveVideoId = extractVideoIdFromSource(audioPath, videoId)
        val cachedUrl = effectiveVideoId?.let { YouTubeRepository.getLastResolvedUrl(it) }
        val resolvedUrl = when {
            !cachedUrl.isNullOrBlank() -> cachedUrl
            audioPath.startsWith("http://", ignoreCase = true) ||
                audioPath.startsWith("https://", ignoreCase = true) -> audioPath
            effectiveVideoId != null -> withTimeoutOrNull(STREAM_URL_RESOLVE_TIMEOUT_MS) {
                YouTubeRepository.getStreamUrl(effectiveVideoId).getOrNull()
            }
            else -> null
        }?.takeIf { it.isNotBlank() } ?: return null to null

        val tempFile = File(cacheDir, "tmp_lyric_audio_${System.currentTimeMillis()}.dat")
        val req = Request.Builder().url(resolvedUrl).apply {
            buildYoutubeBoundedRangeHeader(resolvedUrl)?.let { header("Range", it) }
        }.build()
        val call = audioDownloadClient.newCall(req)
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) return null to null
                val body = resp.body
                FileOutputStream(tempFile).use { fos ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(16 * 1024)
                        var totalWritten = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read == 0) continue
                            if (totalWritten + read > MAX_AUDIO_DOWNLOAD_BYTES) {
                                Log.w(TAG, "Audio temporal excedio $MAX_AUDIO_DOWNLOAD_BYTES bytes; deteniendo descarga")
                                break
                            }
                            fos.write(buffer, 0, read)
                            totalWritten += read
                        }
                    }
                }
            }
            if (tempFile.exists() && tempFile.length() > 4096L) {
                tempFile.absolutePath to tempFile
            } else {
                tempFile.delete()
                null to null
            }
        } catch (ce: CancellationException) {
            call.cancel()
            runCatching { tempFile.delete() }
            throw ce
        } catch (err: Exception) {
            call.cancel()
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
    private suspend fun extractOrTranscodeAudioClip(
        context: Context,
        source: String,
        clipStartUs: Long,
        clipEndUs: Long
    ): PreparedAudioTrack? {
        val extractor = MediaExtractor()
        return try {
            currentCoroutineContext().ensureActive()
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
                    currentCoroutineContext().ensureActive()
                    buf.clear()
                    val size = extractor.readSampleData(buf, 0)
                    if (size < 0) break
                    val sampleTime = extractor.sampleTime
                    if (sampleTime > clipEndUs) break
                    if (sampleTime >= clipStartUs) {
                        if (firstPtsUs < 0L) firstPtsUs = sampleTime
                        val rawPts = (sampleTime - firstPtsUs).coerceAtLeast(0L)
                        val ptsUs = if (packets.isNotEmpty()) {
                            maxOf(packets.last().ptsUs + 1L, rawPts)
                        } else rawPts
                        val bytes = ByteArray(size)
                        buf.position(0)
                        buf.get(bytes)
                        val flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else 0
                        packets.add(EncodedAudioPacket(bytes, ptsUs, flags))
                    }
                    if (!extractor.advance()) break
                }
                if (packets.isNotEmpty()) PreparedAudioTrack(srcFormat, packets) else null
            } else {
                transcodeToAacClip(extractor, srcFormat, srcMime, clipStartUs, clipEndUs)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Exception) {
            Log.w(TAG, "No se pudo preparar la pista de audio: ${err.message}")
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    private suspend fun transcodeToAacClip(
        extractor: MediaExtractor,
        srcFormat: MediaFormat,
        srcMime: String,
        clipStartUs: Long,
        clipEndUs: Long
    ): PreparedAudioTrack? {
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        return try {
            var sampleRate = if (srcFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                srcFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8_000, 192_000)
            } else 44_100
            var channelCount = if (srcFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                srcFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
            } else 2

            val dec = MediaCodec.createDecoderByType(srcMime).apply {
                configure(srcFormat, null, null, 0)
                start()
            }
            decoder = dec

            // Buscar ligeramente antes del inicio del clip para que el decodificador estabilice
            extractor.seekTo((clipStartUs - 200_000L).coerceAtLeast(0L), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            val packets = mutableListOf<EncodedAudioPacket>()
            var encoderOutputFormat: MediaFormat? = null
            var extractorDone = false
            var needDecoderEos = false
            var decoderDone = false
            var encoderInputEosSent = false
            var encoderDone = false
            var totalPcmFramesFed = 0L
            var idleIters = 0
            val deadlineMs = SystemClock.elapsedRealtime() + AUDIO_TRANSCODE_TIMEOUT_MS

            fun ensureEncoderConfigured(): MediaCodec {
                encoder?.let { return it }
                val sr = sampleRate.coerceIn(8_000, 96_000)
                val ch = channelCount.coerceIn(1, 2)
                val aacFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sr, ch).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 128 * 1024)
                }
                return MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                    configure(aacFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    start()
                }.also { encoder = it }
            }

            fun drainAacEncoder(): Boolean {
                val enc = encoder ?: return false
                var progressed = false
                while (SystemClock.elapsedRealtime() < deadlineMs) {
                    val outIdx = enc.dequeueOutputBuffer(encInfo, 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> break
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            encoderOutputFormat = enc.outputFormat
                            progressed = true
                        }
                        outIdx >= 0 -> {
                            progressed = true
                            val outBuf = enc.getOutputBuffer(outIdx)
                            if (outBuf != null) {
                                if ((encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                                    encInfo.size = 0
                                }
                                if (encInfo.size > 0) {
                                    outBuf.position(encInfo.offset)
                                    outBuf.limit(encInfo.offset + encInfo.size)
                                    val bytes = ByteArray(encInfo.size)
                                    outBuf.get(bytes)
                                    val rawPts = encInfo.presentationTimeUs.coerceAtLeast(0L)
                                    val ptsUs = if (packets.isNotEmpty()) {
                                        maxOf(packets.last().ptsUs + 1L, rawPts)
                                    } else rawPts
                                    packets.add(EncodedAudioPacket(bytes, ptsUs, 0))
                                }
                            }
                            enc.releaseOutputBuffer(outIdx, false)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                encoderDone = true
                                break
                            }
                        }
                    }
                }
                return progressed
            }

            suspend fun feedPcmToEncoder(pcmBytes: ByteArray): Boolean {
                val enc = ensureEncoderConfigured()
                val bytesPerFrame = (channelCount * 2).coerceAtLeast(2)
                var offset = 0
                var feedIdle = 0
                while (offset < pcmBytes.size &&
                    SystemClock.elapsedRealtime() < deadlineMs &&
                    feedIdle < AUDIO_TRANSCODE_MAX_IDLE_ITERS
                ) {
                    currentCoroutineContext().ensureActive()
                    val inIdx = enc.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        feedIdle = 0
                        val inBuf = enc.getInputBuffer(inIdx) ?: break
                        inBuf.clear()
                        val chunk = minOf(inBuf.remaining(), pcmBytes.size - offset)
                        if (chunk <= 0) break
                        inBuf.put(pcmBytes, offset, chunk)
                        val ptsUs = (totalPcmFramesFed * 1_000_000L) / sampleRate
                        enc.queueInputBuffer(inIdx, 0, chunk, ptsUs, 0)
                        totalPcmFramesFed += (chunk / bytesPerFrame).toLong()
                        offset += chunk
                    } else {
                        feedIdle++
                    }
                    if (drainAacEncoder()) feedIdle = 0
                }
                return offset > 0
            }

            while (!encoderDone &&
                SystemClock.elapsedRealtime() < deadlineMs &&
                idleIters < AUDIO_TRANSCODE_MAX_IDLE_ITERS
            ) {
                currentCoroutineContext().ensureActive()
                var cycleProgressed = false

                // 1. Alimentar el decodificador desde MediaExtractor
                if (!extractorDone) {
                    val inIdx = dec.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = dec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            if (needDecoderEos) {
                                dec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                extractorDone = true
                            } else {
                                val sampleSize = extractor.readSampleData(inBuf, 0)
                                val sampleTime = extractor.sampleTime
                                if (sampleSize < 0 || sampleTime > clipEndUs + 250_000L) {
                                    dec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    extractorDone = true
                                } else {
                                    dec.queueInputBuffer(inIdx, 0, sampleSize, sampleTime, 0)
                                    if (!extractor.advance()) {
                                        needDecoderEos = true
                                    }
                                }
                            }
                            cycleProgressed = true
                        }
                    }
                }

                // 2. Recoger PCM decodificado dentro de [clipStartUs, clipEndUs] y pasarlo al codificador AAC
                if (!decoderDone) {
                    val outIdx = dec.dequeueOutputBuffer(decInfo, 5_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = dec.outputFormat
                            if (encoder == null) {
                                if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                    sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8_000, 192_000)
                                }
                                if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                    channelCount = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                                }
                            }
                            cycleProgressed = true
                        }
                        outIdx >= 0 -> {
                            val outBuf = dec.getOutputBuffer(outIdx)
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
                            dec.releaseOutputBuffer(outIdx, false)
                            if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                decoderDone = true
                            }
                            cycleProgressed = true
                        }
                    }
                } else if (totalPcmFramesFed == 0L || encoder == null) {
                    // Ningún cuadro PCM cayó en el tramo [clipStartUs, clipEndUs]: salir limpio sin enviar EOS vacío
                    break
                } else if (!encoderInputEosSent) {
                    val enc = encoder
                    if (enc != null) {
                        val inIdx = enc.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val ptsUs = (totalPcmFramesFed * 1_000_000L) / sampleRate
                            enc.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            encoderInputEosSent = true
                            cycleProgressed = true
                        }
                    }
                }

                if (drainAacEncoder()) {
                    cycleProgressed = true
                }
                idleIters = if (cycleProgressed) 0 else idleIters + 1
            }

            val finalFmt = encoderOutputFormat
            if (finalFmt != null && packets.isNotEmpty()) PreparedAudioTrack(finalFmt, packets) else null
        } catch (ce: CancellationException) {
            throw ce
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
