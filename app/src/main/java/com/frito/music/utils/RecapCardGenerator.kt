package com.frito.music.utils

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.Log
import androidx.core.content.FileProvider
import com.frito.music.data.local.FritoDatabase
import com.frito.music.data.repository.ArtistArtworkRepository
import com.frito.music.data.repository.RecapPeriod
import com.frito.music.data.repository.RecapSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

data class RecapSlideCard(
    val id: String,
    val title: String,
    val file: File
)

/**
 * Generador nativo de tarjetas verticales 9:16 (1080×1920) estilo Wrapped / Recap
 * listas para guardar en Galería o subir directamente a WhatsApp Status / Instagram Stories.
 */
object RecapCardGenerator {

    private const val TAG = "RecapCardGenerator"
    private const val W = 1080
    private const val H = 1920

    private data class SlidePalette(
        val primary: Int,
        val secondary: Int,
        val warm: Int,
        val highlight: Int
    )

    suspend fun generateRecapSlides(
        context: Context,
        summary: RecapSummary,
        accentColorInt: Int
    ): List<RecapSlideCard> = withContext(Dispatchers.IO) {
        val shareDir = File(context.cacheDir, "shared_cards").apply { mkdirs() }
        // Limpiar presentaciones de Recap anteriores para no acumular caché
        shareDir.listFiles()
            ?.filter { it.name.startsWith("frito_recap_") && it.extension == "png" }
            ?.forEach { runCatching { it.delete() } }

        val palette = paletteForPeriod(summary.period, accentColorInt)
        val batchTs = System.currentTimeMillis()
        val slides = mutableListOf<RecapSlideCard>()

        // Resolver carátulas únicas y foto real del top artista desde caché Room / red (máx. 6 URLs únicas)
        val artworkByKey = mutableMapOf<String, Bitmap?>()
        try {
            val topArtistName = summary.topArtists.firstOrNull()?.name
            val topArtistDbUrl = topArtistName?.let { name ->
                runCatching {
                    val key = ArtistArtworkRepository.normalizeArtistKey(name)
                    FritoDatabase.getInstance(context.applicationContext).artistArtworkDao().get(key)?.imageUrl
                }.getOrNull()
            }
            val urisToLoad = linkedSetOf<String>()
            topArtistDbUrl?.takeIf { it.isNotBlank() }?.let { urisToLoad.add(it) }
            summary.topArtists.firstOrNull()?.artworkUri?.takeIf { it.isNotBlank() }?.let { urisToLoad.add(it) }
            summary.topSongs.forEach { song ->
                song.albumUri?.takeIf { it.isNotBlank() }?.let { urisToLoad.add(it) }
            }
            summary.topAlbums.forEach { album ->
                album.albumUri?.takeIf { it.isNotBlank() }?.let { urisToLoad.add(it) }
            }

            urisToLoad.take(8).forEach { uri ->
                currentCoroutineContext().ensureActive()
                artworkByKey[uri] = LyricCardShareHelper.loadCoverBitmap(context, uri)
            }

            val topArtistBitmap = topArtistDbUrl?.let { artworkByKey[it] }
                ?: summary.topArtists.firstOrNull()?.artworkUri?.let { artworkByKey[it] }
                ?: summary.topSongs.firstOrNull()?.albumUri?.let { artworkByKey[it] }

            fun renderAndSave(idx: Int, id: String, title: String, drawer: (Canvas) -> Unit) {
                val file = File(shareDir, "frito_recap_${summary.period.name.lowercase(Locale.US)}_${batchTs}_$idx.png")
                val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
                try {
                    val canvas = Canvas(bmp)
                    drawer(canvas)
                    FileOutputStream(file).use { fos ->
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                    }
                    if (file.exists() && file.length() > 1024L) {
                        slides.add(RecapSlideCard(id = id, title = title, file = file))
                    }
                } finally {
                    bmp.recycle()
                }
            }

            currentCoroutineContext().ensureActive()
            renderAndSave(1, "minutes", "Minutos escuchados") { c ->
                drawMinutesSlide(c, summary, palette)
            }

            if (summary.topArtists.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                renderAndSave(2, "top_artist", "Mi top artista") { c ->
                    drawTopArtistCardSlide(c, summary, palette, topArtistBitmap)
                }
            }

            if (summary.topSongs.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                val topSong = summary.topSongs.first()
                val songArt = topSong.albumUri?.let { artworkByKey[it] } ?: topArtistBitmap
                renderAndSave(3, "top_song", "Mi canción top") { c ->
                    drawTopSongSlide(c, summary, palette, songArt)
                }

                currentCoroutineContext().ensureActive()
                renderAndSave(4, "top_songs", "Mis top canciones") { c ->
                    drawTopSongsListSlide(c, summary, palette, artworkByKey)
                }
            }

            currentCoroutineContext().ensureActive()
            if (summary.topAlbums.size >= 2) {
                renderAndSave(5, "top_albums", "Mi top de álbumes") { c ->
                    drawTopAlbumsSlide(c, summary, palette, artworkByKey)
                }
            } else {
                renderAndSave(5, "music_dna", "Tu hora pico") { c ->
                    drawMusicDnaSlide(c, summary, palette)
                }
            }

            currentCoroutineContext().ensureActive()
            val heroSummaryArt = topArtistBitmap ?: summary.topSongs.firstOrNull()?.albumUri?.let { artworkByKey[it] }
            renderAndSave(6, "summary", "Resumen") { c ->
                drawFinalSummarySlide(c, summary, palette, heroSummaryArt)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Exception) {
            Log.e(TAG, "Error generando diapositivas de Recap", err)
        } finally {
            artworkByKey.values.forEach { bmp ->
                runCatching { bmp?.recycle() }
            }
        }

        slides
    }

    suspend fun saveSlideToGallery(
        context: Context,
        imageFile: File,
        slideTitle: String
    ): Boolean = LyricCardShareHelper.saveImageToGallery(
        context = context,
        imageFile = imageFile,
        title = "FritoRecap_$slideTitle"
    )

    suspend fun shareSlideToStory(
        context: Context,
        imageFile: File,
        periodName: String
    ): Boolean = withContext(Dispatchers.Main) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", imageFile)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, "Mi Recap $periodName en Frito Music")
                clipData = android.content.ClipData.newRawUri("Recap Frito Music", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Subir Recap a Story").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    private fun paletteForPeriod(period: RecapPeriod, accentColorInt: Int): SlidePalette = when (period) {
        RecapPeriod.DAILY -> SlidePalette(
            primary = Color.parseColor("#1DB954"),
            secondary = Color.parseColor("#38BDF8"),
            warm = Color.parseColor("#FBBF24"),
            highlight = Color.parseColor("#6EE7B7")
        )
        RecapPeriod.MONTHLY -> SlidePalette(
            primary = Color.parseColor("#A78BFA"),
            secondary = Color.parseColor("#38BDF8"),
            warm = Color.parseColor("#F472B6"),
            highlight = Color.parseColor("#C4B5FD")
        )
        RecapPeriod.ANNUAL -> SlidePalette(
            primary = Color.parseColor("#F59E0B"),
            secondary = Color.parseColor("#FB7185"),
            warm = accentColorInt,
            highlight = Color.parseColor("#FCD34D")
        )
    }

    private fun periodDisplayName(period: RecapPeriod): String = when (period) {
        RecapPeriod.DAILY -> "RECAP DIARIO"
        RecapPeriod.MONTHLY -> "RECAP MENSUAL"
        RecapPeriod.ANNUAL -> "RECAP ANUAL"
    }

    private fun formatNumber(n: Long): String =
        NumberFormat.getIntegerInstance(Locale("es", "ES")).format(n)

    // -----------------------------------------------------------------------
    // 1. Slide: Minutos escuchados
    // -----------------------------------------------------------------------
    private fun drawMinutesSlide(
        canvas: Canvas,
        summary: RecapSummary,
        palette: SlidePalette
    ) {
        drawDarkAuroraBackdrop(canvas, palette.warm, palette.primary, palette.secondary, topWave = true)
        drawPeriodBadge(canvas, "${periodDisplayName(summary.period)} • ${summary.periodLabel}", 156f, palette.highlight)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.highlight
            textSize = 62f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Los minutos", W / 2f, 650f, titlePaint)
        canvas.drawText("que escuché", W / 2f, 728f, titlePaint)

        val numStr = formatNumber(summary.totalMinutes)
        val numSize = when {
            numStr.length <= 2 -> 250f
            numStr.length <= 4 -> 205f
            numStr.length <= 6 -> 165f
            else -> 132f
        }
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                W / 2f, 980f, 380f,
                intArrayOf(withAlpha(palette.warm, 110), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(W / 2f, 980f, 380f, glowPaint)

        val bigNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.warm
            textSize = numSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(numStr, W / 2f, 1030f, bigNumPaint)

        val copyText = "Disfrutaste ${formatNumber(summary.totalPlays.toLong())} reproducciones en ${formatNumber(summary.uniqueTracksCount.toLong())} canciones distintas."
        drawCenteredStaticText(
            canvas = canvas,
            text = copyText,
            y = 1140f,
            maxWidth = 840,
            textSize = 42f,
            color = Color.argb(230, 240, 244, 248),
            bold = false
        )

        val vibe = when {
            summary.totalMinutes >= 10_000L -> "Modo Leyenda Musical"
            summary.totalMinutes >= 1_000L -> "Melómano Imparable"
            summary.totalMinutes >= 120L -> "Sesión En Llamas"
            else -> "Ritmo En Movimiento"
        }
        drawPeriodBadge(canvas, vibe.uppercase(Locale("es")), 1370f, palette.primary)

        drawWrappedFooter(canvas, palette.warm)
    }

    // -----------------------------------------------------------------------
    // 2. Slide: Mi top artista (Tarjeta coleccionable)
    // -----------------------------------------------------------------------
    private fun drawTopArtistCardSlide(
        canvas: Canvas,
        summary: RecapSummary,
        palette: SlidePalette,
        artistBitmap: Bitmap?
    ) {
        drawDarkAuroraBackdrop(canvas, palette.primary, palette.secondary, palette.warm, topWave = false)

        val headlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.highlight
            textSize = 54f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Mi top artista", W / 2f, 220f, headlinePaint)

        val topArtist = summary.topArtists.first()

        canvas.save()
        canvas.rotate(-2.2f, W / 2f, 980f)

        val cardRect = RectF(130f, 370f, W - 130f, 1520f)
        val cardRadius = 46f

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, 0, 0, 0)
        }
        canvas.drawRoundRect(
            RectF(cardRect.left + 12f, cardRect.top + 22f, cardRect.right + 12f, cardRect.bottom + 22f),
            cardRadius, cardRadius, shadowPaint
        )

        val cardClip = Path().apply {
            addRoundRect(cardRect, cardRadius, cardRadius, Path.Direction.CW)
        }
        val save = canvas.save()
        canvas.clipPath(cardClip)

        val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                cardRect.left, cardRect.top, cardRect.right, cardRect.bottom,
                Color.parseColor("#1D1D26"),
                Color.parseColor("#101016"),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(cardRect, cardBgPaint)

        // Banda vertical lateral derecha metálica estilo Wrapped 2026
        val stripeWidth = 114f
        val stripeRect = RectF(cardRect.right - stripeWidth, cardRect.top, cardRect.right, cardRect.bottom)
        val stripePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                stripeRect.left, stripeRect.top, stripeRect.left, stripeRect.bottom,
                intArrayOf(palette.warm, palette.highlight, palette.primary),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(stripeRect, stripePaint)

        val stripeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111116")
            textSize = 34f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.save()
        canvas.rotate(90f, stripeRect.centerX(), stripeRect.centerY())
        canvas.drawText(
            "FRITO RECAP ${summary.periodLabel}   •   TOP ARTISTA N.º 1",
            stripeRect.centerX(),
            stripeRect.centerY() + 12f,
            stripeTextPaint
        )
        canvas.restore()

        val bodyCenterX = (cardRect.left + stripeRect.left) / 2f
        val photoRadius = 225f
        val photoCenterY = cardRect.top + 320f

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 8f
            color = Color.argb(210, 255, 255, 255)
        }
        if (artistBitmap != null) {
            drawCenterCropCircleBitmap(canvas, artistBitmap, bodyCenterX, photoCenterY, photoRadius)
        } else {
            drawMonogramCircle(canvas, topArtist.name, bodyCenterX, photoCenterY, photoRadius, palette.primary, palette.secondary)
        }
        canvas.drawCircle(bodyCenterX, photoCenterY, photoRadius, ringPaint)

        // Nombre del artista
        val nameWidth = (stripeRect.left - cardRect.left - 80f).toInt().coerceAtLeast(300)
        val namePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 68f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val nameLayout = StaticLayout.Builder.obtain(
            topArtist.name, 0, topArtist.name.length, namePaint, nameWidth
        ).setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        canvas.save()
        canvas.translate(cardRect.left + 44f, cardRect.top + 625f)
        nameLayout.draw(canvas)
        canvas.restore()

        // Línea divisoria y métricas clave
        val divY = cardRect.bottom - 240f
        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(95, 255, 255, 255)
            strokeWidth = 2f
        }
        canvas.drawLine(cardRect.left + 44f, divY, stripeRect.left - 44f, divY, divPaint)

        val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(185, 235, 240, 248)
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.warm
            textSize = 56f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        val col1X = cardRect.left + 44f
        val col2X = cardRect.left + (stripeRect.left - cardRect.left) * 0.52f
        canvas.drawText("REPRODUCCIONES", col1X, divY + 56f, lblPaint)
        canvas.drawText(formatNumber(topArtist.playCount.toLong()), col1X, divY + 130f, valPaint)

        canvas.drawText("DE TU MÚSICA", col2X, divY + 56f, lblPaint)
        canvas.drawText("${topArtist.percentage}%", col2X, divY + 130f, valPaint)

        canvas.restoreToCount(save)

        val cardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = withAlpha(palette.highlight, 135)
        }
        canvas.drawRoundRect(cardRect, cardRadius, cardRadius, cardBorderPaint)
        canvas.restore()

        drawWrappedFooter(canvas, palette.highlight)
    }

    // -----------------------------------------------------------------------
    // 3. Slide: Mi canción top (con rayos radiales + portada protagonista)
    // -----------------------------------------------------------------------
    private fun drawTopSongSlide(
        canvas: Canvas,
        summary: RecapSummary,
        palette: SlidePalette,
        coverBitmap: Bitmap?
    ) {
        val song = summary.topSongs.first()
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                W / 2f, 760f, 1050f,
                intArrayOf(darken(palette.primary, 0.52f), Color.parseColor("#0B0F0D")),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, W.toFloat(), H.toFloat(), bgPaint)

        // Rayos radiales sutiles desde la carátula
        val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 10f
            strokeCap = Paint.Cap.ROUND
        }
        val cx = W / 2f
        val cy = 760f
        for (i in 0 until 12) {
            val angle = Math.toRadians((i * 30.0) + 12.0)
            rayPaint.color = withAlpha(if (i % 2 == 0) palette.warm else palette.secondary, 85)
            val rInner = 340f
            val rOuter = 660f + (i % 3) * 110f
            canvas.drawLine(
                cx + (cos(angle) * rInner).toFloat(),
                cy + (sin(angle) * rInner).toFloat(),
                cx + (cos(angle) * rOuter).toFloat(),
                cy + (sin(angle) * rOuter).toFloat(),
                rayPaint
            )
        }

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.highlight
            textSize = 58f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Mi canción top", cx, 290f, headerPaint)

        val periodTag = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 255, 255, 255)
            textSize = 34f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(summary.periodLabel, cx, 354f, periodTag)

        val artSize = 540f
        val artRect = RectF(cx - artSize / 2f, cy - artSize / 2f, cx + artSize / 2f, cy + artSize / 2f)
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy, 420f,
                intArrayOf(withAlpha(palette.warm, 140), Color.TRANSPARENT),
                floatArrayOf(0.3f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, 420f, shadowPaint)

        if (coverBitmap != null) {
            drawCenterCropRoundedBitmap(canvas, coverBitmap, artRect, 34f)
        } else {
            drawMonogramRoundedSquare(canvas, song.title, artRect, 34f, palette.primary, palette.secondary)
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            color = Color.argb(140, 255, 255, 255)
        }
        canvas.drawRoundRect(artRect, 34f, 34f, borderPaint)

        val timeframeWord = when (summary.period) {
            RecapPeriod.DAILY -> "día"
            RecapPeriod.MONTHLY -> "mes"
            RecapPeriod.ANNUAL -> "año"
        }
        val vecesWord = if (song.playCount == 1) "vez" else "veces"
        val storyCopy = "Si mi $timeframeWord tuviera banda sonora, sería «${song.title}», de ${song.artist}. La escuché ${song.playCount} $vecesWord."
        drawCenteredStaticText(
            canvas = canvas,
            text = storyCopy,
            y = 1135f,
            maxWidth = 860,
            textSize = 44f,
            color = Color.WHITE,
            bold = true
        )

        drawWrappedFooter(canvas, palette.highlight)
    }

    // -----------------------------------------------------------------------
    // 4. Slide: Mis top canciones (Lista 1..5 con portadas)
    // -----------------------------------------------------------------------
    private fun drawTopSongsListSlide(
        canvas: Canvas,
        summary: RecapSummary,
        palette: SlidePalette,
        artworkByKey: Map<String, Bitmap?>
    ) {
        drawDarkAuroraBackdrop(canvas, palette.secondary, palette.warm, palette.primary, topWave = true)

        val coral = Color.parseColor("#F59E8B")
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = coral
            textSize = 62f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Mis top canciones", W / 2f, 340f, titlePaint)

        val songs = summary.topSongs.take(5)
        var rowY = 445f
        val rowHeight = 205f

        val rankPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = coral
            textSize = 48f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val songTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = coral
            textSize = 40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 240, 240, 245)
            textSize = 31f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        val countPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, 255, 255, 255)
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }

        songs.forEachIndexed { idx, song ->
            val centerY = rowY + 80f
            canvas.drawText("${idx + 1}", 84f, centerY + 16f, rankPaint)

            val coverRect = RectF(165f, rowY + 10f, 165f + 150f, rowY + 160f)
            val cover = song.albumUri?.let { artworkByKey[it] }
            if (cover != null) {
                drawCenterCropRoundedBitmap(canvas, cover, coverRect, 18f)
            } else {
                drawMonogramRoundedSquare(canvas, song.title, coverRect, 18f, palette.primary, palette.secondary)
            }

            val textStartX = coverRect.right + 32f
            val textWidth = (W - 140f - textStartX).toInt().coerceAtLeast(240)
            val ellipsizedTitle = TextUtils.ellipsize(song.title, songTitlePaint, textWidth.toFloat(), TextUtils.TruncateAt.END).toString()
            val ellipsizedArtist = TextUtils.ellipsize(song.artist, artistPaint, textWidth.toFloat(), TextUtils.TruncateAt.END).toString()

            canvas.drawText(ellipsizedTitle, textStartX, centerY - 6f, songTitlePaint)
            canvas.drawText(ellipsizedArtist, textStartX, centerY + 38f, artistPaint)
            canvas.drawText("${song.playCount}x", W - 82f, centerY + 10f, countPaint)

            rowY += rowHeight
        }

        drawWrappedFooter(canvas, coral)
    }

    // -----------------------------------------------------------------------
    // 5A. Slide: Mi top de álbumes (Collage + lista 1..5)
    // -----------------------------------------------------------------------
    private fun drawTopAlbumsSlide(
        canvas: Canvas,
        summary: RecapSummary,
        palette: SlidePalette,
        artworkByKey: Map<String, Bitmap?>
    ) {
        drawDarkAuroraBackdrop(canvas, palette.primary, palette.warm, palette.secondary, topWave = true)

        val lavender = Color.parseColor("#C4B5FD")
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lavender
            textSize = 60f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Mi top de álbumes", W / 2f, 275f, titlePaint)

        val albums = summary.topAlbums.take(5)
        // Collage artístico de hasta 4 álbumes arriba
        val collageSpecs = listOf(
            Triple(RectF(130f, 340f, 490f, 700f), -4.5f, 0),
            Triple(RectF(470f, 325f, 830f, 685f), 4.0f, 1),
            Triple(RectF(230f, 590f, 570f, 930f), 3.0f, 2),
            Triple(RectF(560f, 575f, 920f, 935f), -3.5f, 3)
        )
        collageSpecs.forEach { (rect, deg, albumIdx) ->
            val album = albums.getOrNull(albumIdx) ?: return@forEach
            canvas.save()
            canvas.rotate(deg, rect.centerX(), rect.centerY())
            val art = album.albumUri?.let { artworkByKey[it] }
            if (art != null) {
                drawCenterCropRoundedBitmap(canvas, art, rect, 20f)
            } else {
                drawMonogramRoundedSquare(canvas, album.name, rect, 20f, palette.primary, palette.secondary)
            }
            val bPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3f
                color = Color.argb(120, 255, 255, 255)
            }
            canvas.drawRoundRect(rect, 20f, 20f, bPaint)
            canvas.restore()
        }

        var rowY = 1040f
        val rankPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(190, 220, 224, 232)
            textSize = 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val albTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lavender
            textSize = 38f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val albArtistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(190, 220, 226, 235)
            textSize = 29f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }

        albums.forEachIndexed { idx, album ->
            canvas.drawText("${idx + 1}", 94f, rowY + 38f, rankPaint)
            val maxTextW = (W - 260f)
            val nameStr = TextUtils.ellipsize(album.name, albTitlePaint, maxTextW, TextUtils.TruncateAt.END).toString()
            val artStr = TextUtils.ellipsize("${album.artist} • ${album.playCount}x", albArtistPaint, maxTextW, TextUtils.TruncateAt.END).toString()
            canvas.drawText(nameStr, 170f, rowY + 28f, albTitlePaint)
            canvas.drawText(artStr, 170f, rowY + 70f, albArtistPaint)
            rowY += 122f
        }

        drawWrappedFooter(canvas, lavender)
    }

    // -----------------------------------------------------------------------
    // 5B. Slide alternativo: Tu hora pico / ADN musical
    // -----------------------------------------------------------------------
    private fun drawMusicDnaSlide(
        canvas: Canvas,
        summary: RecapSummary,
        palette: SlidePalette
    ) {
        drawDarkAuroraBackdrop(canvas, palette.secondary, palette.primary, palette.warm, topWave = true)
        val tint = Color.parseColor("#C4B5FD")

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tint
            textSize = 56f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Tu hora más musical", W / 2f, 540f, titlePaint)

        val hourText = if (summary.peakHour in 0..23) {
            val h12 = when {
                summary.peakHour == 0 -> 12
                summary.peakHour > 12 -> summary.peakHour - 12
                else -> summary.peakHour
            }
            val amPm = if (summary.peakHour < 12) "AM" else "PM"
            "$h12 $amPm"
        } else {
            "100%"
        }

        val bigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tint
            textSize = 210f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(hourText, W / 2f, 840f, bigPaint)

        val persona = when (summary.peakHour) {
            in 0..5 -> "Modo Búho Nocturno: la mejor música suena de madrugada."
            in 6..11 -> "Arranque con Ritmo: tus mañanas suenan imparables."
            in 12..17 -> "Vibra de Tarde: acompañando tu jornada canción tras canción."
            in 18..23 -> "Sesión Estelar: las noches son tuyas y de tus artistas favoritos."
            else -> "Tu selección personal en Frito Music sigue creciendo cada día."
        }
        drawCenteredStaticText(
            canvas = canvas,
            text = persona,
            y = 955f,
            maxWidth = 840,
            textSize = 42f,
            color = Color.WHITE,
            bold = false
        )

        if (summary.topArtists.isNotEmpty()) {
            val subLbl = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.highlight
                textSize = 34f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("TUS IMPRESCINDIBLES", W / 2f, 1210f, subLbl)
            var y = 1275f
            summary.topArtists.take(3).forEachIndexed { idx, a ->
                drawCenteredStaticText(
                    canvas = canvas,
                    text = "${idx + 1}. ${a.name} (${a.playCount}x)",
                    y = y,
                    maxWidth = 840,
                    textSize = 38f,
                    color = Color.argb(230, 240, 245, 250),
                    bold = true
                )
                y += 66f
            }
        }

        drawWrappedFooter(canvas, tint)
    }

    // -----------------------------------------------------------------------
    // 6. Slide: Resumen completo (Artistas + Canciones + Minutos)
    // -----------------------------------------------------------------------
    private fun drawFinalSummarySlide(
        canvas: Canvas,
        summary: RecapSummary,
        palette: SlidePalette,
        heroArtwork: Bitmap?
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111116")
        }
        canvas.drawRect(0f, 0f, W.toFloat(), H.toFloat(), bgPaint)

        // Halo neón detrás de la portada superior
        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                W / 2f, 470f, 520f,
                intArrayOf(
                    withAlpha(palette.primary, 175),
                    withAlpha(palette.secondary, 120),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0.25f, 0.65f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(W / 2f, 470f, 520f, haloPaint)

        val periodPill = "${periodDisplayName(summary.period)} • ${summary.periodLabel}"
        drawPeriodBadge(canvas, periodPill, 118f, palette.highlight)

        val artRect = RectF(W / 2f - 265f, 225f, W / 2f + 265f, 755f)
        if (heroArtwork != null) {
            drawCenterCropRoundedBitmap(canvas, heroArtwork, artRect, 28f)
        } else {
            drawMonogramRoundedSquare(canvas, summary.topArtistName, artRect, 28f, palette.primary, palette.secondary)
        }
        val artBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = Color.argb(130, 255, 255, 255)
        }
        canvas.drawRoundRect(artRect, 28f, 28f, artBorder)

        val leftX = 96f
        val rightX = 566f
        val colWidth = 420f
        val accentText = palette.warm

        val colHdrPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(190, 225, 230, 238)
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("Top artistas", leftX, 865f, colHdrPaint)
        canvas.drawText("Top canciones", rightX, 865f, colHdrPaint)

        val itemPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentText
            textSize = 34f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        var ly = 930f
        if (summary.topArtists.isEmpty()) {
            canvas.drawText("Sin artistas aún", leftX, ly, itemPaint)
        } else {
            summary.topArtists.take(5).forEachIndexed { idx, a ->
                val line = TextUtils.ellipsize("${idx + 1}  ${a.name}", itemPaint, colWidth, TextUtils.TruncateAt.END).toString()
                canvas.drawText(line, leftX, ly, itemPaint)
                ly += 68f
            }
        }

        var ry = 930f
        if (summary.topSongs.isEmpty()) {
            canvas.drawText("Sin canciones aún", rightX, ry, itemPaint)
        } else {
            summary.topSongs.take(5).forEachIndexed { idx, s ->
                val line = TextUtils.ellipsize("${idx + 1}  ${s.title}", itemPaint, colWidth, TextUtils.TruncateAt.END).toString()
                canvas.drawText(line, rightX, ry, itemPaint)
                ry += 68f
            }
        }

        // Bloque inferior con métricas grandes en 2 columnas
        val statY = 1365f
        canvas.drawText("Minutos escuchados", leftX, statY, colHdrPaint)
        canvas.drawText("Reproducciones", rightX, statY, colHdrPaint)

        val bigStatPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentText
            textSize = 78f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(formatNumber(summary.totalMinutes), leftX, statY + 86f, bigStatPaint)
        canvas.drawText(formatNumber(summary.totalPlays.toLong()), rightX, statY + 86f, bigStatPaint)

        drawWrappedFooter(canvas, accentText)
    }

    // -----------------------------------------------------------------------
    // Primitivas compartidas de renderizado
    // -----------------------------------------------------------------------
    private fun drawDarkAuroraBackdrop(
        canvas: Canvas,
        colorA: Int,
        colorB: Int,
        colorC: Int,
        topWave: Boolean
    ) {
        canvas.drawColor(Color.parseColor("#111116"))
        val topBlobY = if (topWave) 120f else 420f
        val p1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                W * 0.25f, topBlobY, 540f,
                intArrayOf(withAlpha(colorA, 155), withAlpha(colorB, 85), Color.TRANSPARENT),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        val p2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                W * 0.78f, topBlobY + 80f, 520f,
                intArrayOf(withAlpha(colorB, 145), withAlpha(colorC, 75), Color.TRANSPARENT),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        val p3 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                W * 0.5f, H * 0.92f, 640f,
                intArrayOf(withAlpha(colorC, 90), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(W * 0.25f, topBlobY, 540f, p1)
        canvas.drawCircle(W * 0.78f, topBlobY + 80f, 520f, p2)
        canvas.drawCircle(W * 0.5f, H * 0.92f, 640f, p3)
    }

    private fun drawPeriodBadge(canvas: Canvas, text: String, centerY: Float, color: Int) {
        val tPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = 28f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        val bounds = Rect()
        tPaint.getTextBounds(text, 0, text.length, bounds)
        val padX = 36f
        val padY = 18f
        val pillW = bounds.width() + padX * 2f
        val pillH = bounds.height() + padY * 2f
        val rect = RectF((W - pillW) / 2f, centerY - pillH / 2f, (W + pillW) / 2f, centerY + pillH / 2f)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = withAlpha(color, 36)
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            this.color = withAlpha(color, 175)
        }
        canvas.drawRoundRect(rect, pillH / 2f, pillH / 2f, bgPaint)
        canvas.drawRoundRect(rect, pillH / 2f, pillH / 2f, strokePaint)
        tPaint.textAlign = Paint.Align.CENTER
        canvas.drawText(text, W / 2f, centerY - bounds.exactCenterY(), tPaint)
    }

    private fun drawCenteredStaticText(
        canvas: Canvas,
        text: String,
        y: Float,
        maxWidth: Int,
        textSize: Float,
        color: Int,
        bold: Boolean
    ) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            this.textSize = textSize
            typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, maxWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(6f, 1.08f)
            .build()
        canvas.save()
        canvas.translate((W - maxWidth) / 2f, y)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawWrappedFooter(canvas: Canvas, accentColor: Int) {
        val lineY = H - 150f
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
        }
        val iconCircleX = 112f
        canvas.drawCircle(iconCircleX, lineY, 34f, badgePaint)

        val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111116")
            textSize = 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("♪", iconCircleX, lineY + 13f, glyphPaint)

        val rightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(accentColor, 230)
            textSize = 32f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
            letterSpacing = 0.06f
        }
        canvas.drawText("FRITOMUSIC • RECAP", W - 78f, lineY + 12f, rightPaint)
    }

    private fun drawCenterCropRoundedBitmap(
        canvas: Canvas,
        bmp: Bitmap,
        dest: RectF,
        radius: Float
    ) {
        val clip = Path().apply {
            addRoundRect(dest, radius, radius, Path.Direction.CW)
        }
        val save = canvas.save()
        canvas.clipPath(clip)
        drawCenterCropBitmap(canvas, bmp, dest)
        canvas.restoreToCount(save)
    }

    private fun drawCenterCropCircleBitmap(
        canvas: Canvas,
        bmp: Bitmap,
        cx: Float,
        cy: Float,
        radius: Float
    ) {
        val clip = Path().apply {
            addCircle(cx, cy, radius, Path.Direction.CW)
        }
        val save = canvas.save()
        canvas.clipPath(clip)
        drawCenterCropBitmap(canvas, bmp, RectF(cx - radius, cy - radius, cx + radius, cy + radius))
        canvas.restoreToCount(save)
    }

    private fun drawCenterCropBitmap(canvas: Canvas, bmp: Bitmap, dest: RectF) {
        val bw = bmp.width.toFloat().coerceAtLeast(1f)
        val bh = bmp.height.toFloat().coerceAtLeast(1f)
        val dw = dest.width()
        val dh = dest.height()
        val scale = maxOf(dw / bw, dh / bh)
        val sw = bw * scale
        val sh = bh * scale
        val left = dest.centerX() - sw / 2f
        val top = dest.centerY() - sh / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(bmp, null, RectF(left, top, left + sw, top + sh), paint)
    }

    private fun drawMonogramCircle(
        canvas: Canvas,
        label: String,
        cx: Float,
        cy: Float,
        radius: Float,
        colorA: Int,
        colorB: Int
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                cx - radius, cy - radius, cx + radius, cy + radius,
                colorA, colorB, Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, radius, paint)
        val letter = label.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "♪"
        val tPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = radius * 0.85f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(letter, cx, cy + radius * 0.30f, tPaint)
    }

    private fun drawMonogramRoundedSquare(
        canvas: Canvas,
        label: String,
        dest: RectF,
        radius: Float,
        colorA: Int,
        colorB: Int
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                dest.left, dest.top, dest.right, dest.bottom,
                colorA, colorB, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(dest, radius, radius, paint)
        val letter = label.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "♪"
        val tPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = dest.height() * 0.42f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(letter, dest.centerX(), dest.centerY() + dest.height() * 0.14f, tPaint)
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun darken(color: Int, factor: Float): Int =
        Color.rgb(
            (Color.red(color) * factor).toInt().coerceIn(0, 255),
            (Color.green(color) * factor).toInt().coerceIn(0, 255),
            (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        )
}
