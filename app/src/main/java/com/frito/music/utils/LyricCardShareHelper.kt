package com.frito.music.utils

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import androidx.palette.graphics.Palette
import com.frito.music.data.network.yt.PlaybackHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Genera tarjetas de letra en alta resolución (1080×1350) con estética Apple Music:
 * - Soporta hasta 7 líneas con texto original + traducción bilingüe simultánea.
 * - Fondo degradado extraído de la carátula + tarjeta translúcida flotante con pie de álbum.
 * - Permite guardar directamente en la Galería (Pictures/FritoMusic) o compartir a WhatsApp/IG/etc.
 */
object LyricCardShareHelper {

    const val MAX_LINES = 7

    private val coverHttpClient by lazy {
        PlaybackHttpClient.client.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    suspend fun generateCardFile(
        context: Context,
        title: String,
        artist: String,
        albumArtUri: String?,
        selectedLines: List<String>,
        accentColorInt: Int,
        translatedLines: List<String> = emptyList()
    ): File? = withContext(Dispatchers.IO) {
        val cleanLines = selectedLines.take(MAX_LINES).map { it.trim() }.filter { it.isNotBlank() }
        if (cleanLines.isEmpty()) return@withContext null

        runCatching {
            val coverBitmap = loadCoverBitmap(context, albumArtUri)
            val (topColor, bottomColor) = extractCardGradient(coverBitmap, accentColorInt)

            val width = 1080
            val height = 1350
            val card = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(card)

            // 1. Fondo degradado cálido/tonal extraído de la carátula
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, width * 0.35f, height.toFloat(),
                    topColor, bottomColor, Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

            // 2. Tarjeta translúcida flotante centrada (idéntica al estilo del video de referencia)
            val cardMarginX = 76f
            val cardTop = 108f
            val cardBottom = height - 108f
            val cardRect = RectF(cardMarginX, cardTop, width - cardMarginX, cardBottom)
            val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(46, 255, 255, 255)
            }
            val darkScrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(88, 12, 10, 14)
            }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
                color = Color.argb(42, 255, 255, 255)
            }
            canvas.drawRoundRect(cardRect, 50f, 50f, darkScrimPaint)
            canvas.drawRoundRect(cardRect, 50f, 50f, glassPaint)
            canvas.drawRoundRect(cardRect, 50f, 50f, borderPaint)

            val padX = 64f
            val contentWidth = (cardRect.width() - padX * 2f).toInt().coerceAtLeast(300)
            val footerHeight = 148f
            val bodyTopLimit = cardRect.top + 64f
            val bodyBottomLimit = cardRect.bottom - footerHeight - 44f
            val maxBodyHeight = (bodyBottomLimit - bodyTopLimit).coerceAtLeast(300f)

            // 3. Ajuste automático del tamaño de tipografía para que 1–7 líneas bilingües siempre quepan impecables
            val hasAnyTranslation = translatedLines.any { it.isNotBlank() }
            var origTextSize = when {
                cleanLines.size >= 6 -> if (hasAnyTranslation) 36f else 42f
                cleanLines.size >= 4 -> if (hasAnyTranslation) 42f else 48f
                else -> if (hasAnyTranslation) 50f else 58f
            }

            data class MeasuredBlock(
                val origLayout: StaticLayout,
                val transLayout: StaticLayout?
            )

            var blocks: List<MeasuredBlock> = emptyList()
            var totalBlockHeight = 0f
            var blockGap = 28f

            for (attempt in 0 until 8) {
                val transTextSize = (origTextSize * 0.64f).coerceAtLeast(22f)
                blockGap = (origTextSize * 0.56f).coerceIn(14f, 34f)
                val origPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textSize = origTextSize
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val transPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(200, 255, 255, 255)
                    textSize = transTextSize
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                }

                val measured = cleanLines.mapIndexed { idx, line ->
                    val origL = StaticLayout.Builder.obtain(line, 0, line.length, origPaint, contentWidth)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .setLineSpacing(4f, 1.04f)
                        .build()
                    val tr = translatedLines.getOrNull(idx)?.trim().orEmpty()
                    val transL = if (tr.isNotBlank() && !tr.equals(line, ignoreCase = true)) {
                        StaticLayout.Builder.obtain(tr, 0, tr.length, transPaint, contentWidth)
                            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                            .setLineSpacing(2f, 1.04f)
                            .build()
                    } else null
                    MeasuredBlock(origL, transL)
                }
                val hSum = measured.sumOf { b ->
                    b.origLayout.height + (b.transLayout?.let { it.height + 8 } ?: 0)
                }.toFloat() + (measured.size - 1).coerceAtLeast(0) * blockGap

                blocks = measured
                totalBlockHeight = hSum
                if (hSum <= maxBodyHeight || origTextSize <= 24f) break
                origTextSize -= 4f
            }

            // Dibujar bloques de letra centrados verticalmente en la zona superior de la tarjeta
            var drawY = bodyTopLimit + ((maxBodyHeight - totalBlockHeight) / 2f).coerceAtLeast(0f)
            val textX = cardRect.left + padX
            blocks.forEachIndexed { idx, block ->
                if (drawY + block.origLayout.height > bodyBottomLimit + 20f) return@forEachIndexed
                canvas.save()
                canvas.translate(textX, drawY)
                block.origLayout.draw(canvas)
                canvas.restore()
                drawY += block.origLayout.height

                block.transLayout?.let { tl ->
                    drawY += 8f
                    canvas.save()
                    canvas.translate(textX, drawY)
                    tl.draw(canvas)
                    canvas.restore()
                    drawY += tl.height
                }
                if (idx < blocks.lastIndex) drawY += blockGap
            }

            // 4. Pie inferior dentro de la tarjeta (idéntico al video: carátula + título + artista + Frito Music)
            val coverSize = 116f
            val coverLeft = cardRect.left + padX
            val coverTop = cardRect.bottom - 52f - coverSize
            val coverRect = RectF(coverLeft, coverTop, coverLeft + coverSize, coverTop + coverSize)
            if (coverBitmap != null) {
                val scaled = Bitmap.createScaledBitmap(coverBitmap, coverSize.toInt(), coverSize.toInt(), true)
                val saveCount = canvas.save()
                val clipPath = android.graphics.Path().apply {
                    addRoundRect(coverRect, 22f, 22f, android.graphics.Path.Direction.CW)
                }
                canvas.clipPath(clipPath)
                canvas.drawBitmap(scaled, coverLeft, coverTop, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                canvas.restoreToCount(saveCount)
                if (scaled !== coverBitmap) scaled.recycle()
            } else {
                val phPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(65, 255, 255, 255) }
                canvas.drawRoundRect(coverRect, 22f, 22f, phPaint)
            }

            val metaStartX = coverRect.right + 28f
            val brandReserveW = 210f
            val metaMaxWidth = (cardRect.right - padX - metaStartX - brandReserveW).toInt().coerceAtLeast(180)
            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 36f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(190, 255, 255, 255)
                textSize = 28f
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

            val metaBlockH = titleLayout.height + 6f + artistLayout.height
            val metaTop = coverTop + (coverSize - metaBlockH) / 2f
            canvas.save()
            canvas.translate(metaStartX, metaTop)
            titleLayout.draw(canvas)
            canvas.restore()
            canvas.save()
            canvas.translate(metaStartX, metaTop + titleLayout.height + 6f)
            artistLayout.draw(canvas)
            canvas.restore()

            // Sello sutil Frito Music abajo a la derecha
            val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(175, 255, 255, 255)
                textSize = 25f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.RIGHT
            }
            canvas.drawText("Frito Music", cardRect.right - padX, coverRect.centerY() + 9f, brandPaint)

            // 5. Guardar PNG en cacheDir/shared_cards
            val shareDir = File(context.cacheDir, "shared_cards").apply { mkdirs() }
            shareDir.listFiles()
                ?.filter { it.name.startsWith("frito_lyric_") && it.extension == "png" }
                ?.sortedByDescending { it.lastModified() }
                ?.drop(5)
                ?.forEach { it.delete() }
            val outFile = File(shareDir, "frito_lyric_${System.currentTimeMillis()}.png")
            FileOutputStream(outFile).use { fos ->
                card.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }
            card.recycle()
            coverBitmap?.recycle()
            outFile
        }.onFailure { err ->
            android.util.Log.e("LyricCardShareHelper", "Error generando tarjeta de letra", err)
        }.getOrNull()
    }

    suspend fun generateAndShareCard(
        context: Context,
        title: String,
        artist: String,
        albumArtUri: String?,
        selectedLines: List<String>,
        accentColorInt: Int,
        translatedLines: List<String> = emptyList()
    ): Boolean {
        val outFile = generateCardFile(
            context = context,
            title = title,
            artist = artist,
            albumArtUri = albumArtUri,
            selectedLines = selectedLines,
            accentColorInt = accentColorInt,
            translatedLines = translatedLines
        ) ?: return false
        return shareImageFile(context, outFile, title, artist)
    }

    suspend fun shareImageFile(
        context: Context,
        imageFile: File,
        title: String,
        artist: String
    ): Boolean = withContext(Dispatchers.Main) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", imageFile)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, "$title — $artist • Compartido desde Frito Music")
                clipData = android.content.ClipData.newRawUri("Tarjeta de letra", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Compartir tarjeta de letra").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    /**
     * Guarda la imagen PNG en la Galería del teléfono (Pictures/FritoMusic).
     */
    suspend fun saveImageToGallery(
        context: Context,
        imageFile: File,
        title: String
    ): Boolean = withContext(Dispatchers.IO) {
        val safeName = sanitizeFilename(title).ifBlank { "FritoLyric" }
        val fileName = "${safeName}_${System.currentTimeMillis()}.png"
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/FritoMusic")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@runCatching false
                resolver.openOutputStream(uri)?.use { out ->
                    imageFile.inputStream().use { it.copyTo(out) }
                } ?: return@runCatching false
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "FritoMusic")
                dir.mkdirs()
                val dest = File(dir, fileName)
                imageFile.copyTo(dest, overwrite = true)
                MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf("image/png"), null)
                true
            }
        }.onFailure { err ->
            android.util.Log.e("LyricCardShareHelper", "Error guardando imagen en galería", err)
        }.getOrDefault(false)
    }

    internal fun extractCardGradient(coverBitmap: Bitmap?, accentColorInt: Int): Pair<Int, Int> {
        if (coverBitmap == null) {
            return darken(accentColorInt, 0.58f) to Color.parseColor("#0C0B0E")
        }
        val palette = Palette.from(coverBitmap).generate()
        val baseSwatch = palette.dominantSwatch?.takeIf { it.hsl[1] >= 0.16f }
            ?: palette.darkVibrantSwatch
            ?: palette.vibrantSwatch
            ?: palette.mutedSwatch
        val topRgb = baseSwatch?.rgb ?: accentColorInt
        val bottomRgb = palette.getDarkMutedColor(darken(topRgb, 0.34f))
        return darken(topRgb, 0.58f) to darken(bottomRgb, 0.28f)
    }

    internal fun loadCoverBitmap(context: Context, uriStr: String?): Bitmap? {
        if (uriStr.isNullOrBlank()) return null
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return runCatching {
            when {
                uriStr.startsWith("http://") || uriStr.startsWith("https://") -> {
                    val req = Request.Builder().url(uriStr).build()
                    coverHttpClient.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val bytes = resp.body.bytes()
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                        } else null
                    }
                }
                uriStr.startsWith("content://") -> {
                    context.contentResolver.openInputStream(android.net.Uri.parse(uriStr))?.use {
                        BitmapFactory.decodeStream(it, null, opts)
                    }
                }
                uriStr.startsWith("file://") -> {
                    BitmapFactory.decodeFile(android.net.Uri.parse(uriStr).path, opts)
                }
                else -> BitmapFactory.decodeFile(uriStr, opts)
            }
        }.getOrNull()
    }

    internal fun sanitizeFilename(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9._\\- ]"), "").trim().replace(' ', '_').take(40)

    internal fun darken(color: Int, factor: Float): Int {
        val r = (Color.red(color) * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }
}
