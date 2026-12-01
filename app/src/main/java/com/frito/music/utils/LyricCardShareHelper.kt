package com.frito.music.utils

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

/**
 * Genera tarjetas visuales en alta resolución (1080×1350) con 1 a 4 líneas seleccionadas de letra,
 * portada del álbum, gradiente extraído con Palette y marca Frito Music, listas para compartir
 * en WhatsApp, Instagram Stories o cualquier app.
 */
object LyricCardShareHelper {

    suspend fun generateAndShareCard(
        context: Context,
        title: String,
        artist: String,
        albumArtUri: String?,
        selectedLines: List<String>,
        accentColorInt: Int
    ): Boolean = withContext(Dispatchers.IO) {
        if (selectedLines.isEmpty()) return@withContext false
        runCatching {
            val coverBitmap = loadCoverBitmap(context, albumArtUri)

            val (topColor, bottomColor) = if (coverBitmap != null) {
                val palette = Palette.from(coverBitmap).generate()
                val darkVibrant = palette.getDarkVibrantColor(accentColorInt)
                val darkMuted = palette.getDarkMutedColor(Color.parseColor("#111318"))
                darken(darkVibrant, 0.72f) to darken(darkMuted, 0.35f)
            } else {
                darken(accentColorInt, 0.65f) to Color.parseColor("#0D0E12")
            }

            val width = 1080
            val height = 1350
            val card = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(card)

            // 1. Fondo con degradado suave derivado de la carátula
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, width.toFloat(), height.toFloat(),
                    topColor, bottomColor, Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

            // 2. Tarjeta translúcida interior (Glass card)
            val cardRect = RectF(68f, 96f, width - 68f, height - 96f)
            val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(58, 0, 0, 0)
            }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3f
                color = Color.argb(55, 255, 255, 255)
            }
            canvas.drawRoundRect(cardRect, 54f, 54f, glassPaint)
            canvas.drawRoundRect(cardRect, 54f, 54f, borderPaint)

            // 3. Cabecera: carátula redondeada + título y artista
            val coverSize = 148f
            val coverLeft = cardRect.left + 64f
            val coverTop = cardRect.top + 64f
            val coverRect = RectF(coverLeft, coverTop, coverLeft + coverSize, coverTop + coverSize)
            if (coverBitmap != null) {
                val scaled = Bitmap.createScaledBitmap(coverBitmap, coverSize.toInt(), coverSize.toInt(), true)
                val saveCount = canvas.save()
                val clipPath = android.graphics.Path().apply {
                    addRoundRect(coverRect, 28f, 28f, android.graphics.Path.Direction.CW)
                }
                canvas.clipPath(clipPath)
                canvas.drawBitmap(scaled, coverLeft, coverTop, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                canvas.restoreToCount(saveCount)
                if (scaled !== coverBitmap) scaled.recycle()
            } else {
                val phPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(90, 255, 255, 255) }
                canvas.drawRoundRect(coverRect, 28f, 28f, phPaint)
            }

            val textStartX = coverRect.right + 34f
            val textMaxWidth = (cardRect.right - 64f - textStartX).toInt().coerceAtLeast(200)
            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 44f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(205, 255, 255, 255)
                textSize = 32f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }

            val titleLayout = StaticLayout.Builder.obtain(title, 0, title.length, titlePaint, textMaxWidth)
                .setMaxLines(2)
                .setEllipsize(android.text.TextUtils.TruncateAt.END)
                .build()
            canvas.save()
            canvas.translate(textStartX, coverTop + 16f)
            titleLayout.draw(canvas)
            canvas.restore()

            val artistLayout = StaticLayout.Builder.obtain(artist, 0, artist.length, artistPaint, textMaxWidth)
                .setMaxLines(1)
                .setEllipsize(android.text.TextUtils.TruncateAt.END)
                .build()
            canvas.save()
            canvas.translate(textStartX, coverTop + 16f + titleLayout.height + 10f)
            artistLayout.draw(canvas)
            canvas.restore()

            // 4. Cuerpo de letras seleccionadas (1-4 líneas centradas verticalmente)
            val quoteBody = selectedLines.take(4).joinToString("\n\n")
            val lyricSize = when {
                quoteBody.length > 210 -> 44f
                quoteBody.length > 130 -> 52f
                else -> 60f
            }
            val lyricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = lyricSize
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val lyricMaxWidth = (cardRect.width() - 128f).toInt()
            val lyricLayout = StaticLayout.Builder.obtain(quoteBody, 0, quoteBody.length, lyricPaint, lyricMaxWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(12f, 1.05f)
                .build()

            val bodyTopLimit = coverRect.bottom + 70f
            val bodyBottomLimit = cardRect.bottom - 140f
            val bodyCenterY = (bodyTopLimit + bodyBottomLimit) / 2f
            val lyricY = (bodyCenterY - lyricLayout.height / 2f).coerceAtLeast(bodyTopLimit)
            canvas.save()
            canvas.translate(cardRect.left + 64f, lyricY)
            lyricLayout.draw(canvas)
            canvas.restore()

            // 5. Pie de tarjeta con marca Frito Music
            val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(220, 255, 255, 255)
                textSize = 34f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentColorInt
            }
            val footerY = cardRect.bottom - 58f
            canvas.drawCircle(cardRect.left + 76f, footerY - 12f, 12f, dotPaint)
            canvas.drawText("Frito Music", cardRect.left + 104f, footerY, brandPaint)

            // 6. Guardar PNG en cacheDir/shared_cards y lanzar hoja de compartir nativa
            val shareDir = File(context.cacheDir, "shared_cards").apply { mkdirs() }
            // Limpiar tarjetas antiguas para no acumular basura en caché
            shareDir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(5)?.forEach { it.delete() }
            val outFile = File(shareDir, "frito_lyric_${System.currentTimeMillis()}.png")
            FileOutputStream(outFile).use { fos ->
                card.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }
            card.recycle()
            coverBitmap?.recycle()

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", outFile)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, "$title — $artist • Compartido desde Frito Music")
                clipData = android.content.ClipData.newRawUri("Tarjeta de letra", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Compartir tarjeta de letra").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (context !is android.app.Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            withContext(Dispatchers.Main) {
                context.startActivity(chooser)
            }
            true
        }.onFailure { err ->
            android.util.Log.e("LyricCardShareHelper", "Error generando tarjeta de letra", err)
        }.getOrDefault(false)
    }

    private fun loadCoverBitmap(context: Context, uriStr: String?): Bitmap? {
        if (uriStr.isNullOrBlank()) return null
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return runCatching {
            when {
                uriStr.startsWith("http://") || uriStr.startsWith("https://") -> {
                    val req = Request.Builder().url(uriStr).build()
                    PlaybackHttpClient.client.newCall(req).execute().use { resp ->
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

    private fun darken(color: Int, factor: Float): Int {
        val r = (Color.red(color) * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }
}
