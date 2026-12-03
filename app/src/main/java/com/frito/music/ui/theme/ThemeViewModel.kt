package com.frito.music.ui.theme

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar

class ThemeViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("frito_theme_prefs", Context.MODE_PRIVATE)

    // Valores por defecto
    private val defaultThemeMode = "Oscuro"
    private val defaultAccentColor = 0xFF1DB954L // Green

    private val initialThemeMode = (prefs.getString("theme_mode", defaultThemeMode) ?: defaultThemeMode).let {
        if (it == "Carátula dinámica") {
            prefs.edit().putString("theme_mode", defaultThemeMode).remove("immersive_cover_player").apply()
            defaultThemeMode
        } else it
    }
    private val _themeMode = MutableStateFlow(initialThemeMode)
    val themeMode = _themeMode.asStateFlow()

    private val _accentColor = MutableStateFlow(prefs.getLong("accent_color", defaultAccentColor))
    val accentColor = _accentColor.asStateFlow()

    private val _backgroundImageUri = MutableStateFlow<String?>(prefs.getString("background_image_uri", null))
    val backgroundImageUri = _backgroundImageUri.asStateFlow()

    private val _backgroundBlur = MutableStateFlow(prefs.getFloat("background_blur", 0f))
    val backgroundBlur = _backgroundBlur.asStateFlow()

    fun setThemeMode(mode: String) {
        val cleanMode = if (mode == "Carátula dinámica") defaultThemeMode else mode
        _themeMode.value = cleanMode
        prefs.edit().putString("theme_mode", cleanMode).apply()
    }

    fun setAccentColor(colorHex: Long) {
        _accentColor.value = colorHex
        prefs.edit().putLong("accent_color", colorHex).apply()
    }

    fun setBackgroundImage(uri: String?) {
        _backgroundImageUri.value = uri
        prefs.edit().putString("background_image_uri", uri).apply()
        if (uri == null) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching {
                    File(getApplication<Application>().filesDir, "custom_wallpaper.jpg").delete()
                }
            }
        }
    }

    fun persistBackgroundImage(sourceUri: Uri) {
        viewModelScope.launch {
            val persistedUri = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val destFile = File(app.filesDir, "custom_wallpaper.jpg")
                    val tempFile = File(app.filesDir, "custom_wallpaper.jpg.tmp")
                    app.contentResolver.openInputStream(sourceUri)?.use { input ->
                        tempFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    } ?: return@runCatching null
                    if (destFile.exists()) destFile.delete()
                    if (!tempFile.renameTo(destFile)) {
                        tempFile.copyTo(destFile, overwrite = true)
                        tempFile.delete()
                    }
                    "${Uri.fromFile(destFile)}?t=${System.currentTimeMillis()}"
                }.getOrNull()
            }
            if (persistedUri != null) {
                setBackgroundImage(persistedUri)
            }
        }
    }

    /**
     * Extrae el color vibrante/dominante real del fondo de pantalla actual usando AndroidX Palette
     * y lo aplica instantáneamente como color de acento/predominante.
     */
    fun extractColorFromWallpaper(onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val extractedColorLong = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val file = File(app.filesDir, "custom_wallpaper.jpg")
                    if (!file.exists()) return@runCatching null
                    val boundsOpts = android.graphics.BitmapFactory.Options().apply {
                        inJustDecodeBounds = true
                    }
                    android.graphics.BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
                    var sample = 1
                    while (boundsOpts.outWidth / sample > 256 || boundsOpts.outHeight / sample > 256) {
                        sample *= 2
                    }
                    val decodeOpts = android.graphics.BitmapFactory.Options().apply {
                        inSampleSize = sample
                    }
                    val bitmap = android.graphics.BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
                        ?: return@runCatching null
                    try {
                        val palette = androidx.palette.graphics.Palette.from(bitmap).generate()
                        val rgb = palette.getVibrantColor(
                            palette.getDominantColor(
                                palette.getMutedColor(0xFF1DB954.toInt())
                            )
                        )
                        (rgb.toLong() and 0xFFFFFFFFL) or 0xFF000000L
                    } finally {
                        bitmap.recycle()
                    }
                }.getOrNull()
            }
            if (extractedColorLong != null) {
                setAccentColor(extractedColorLong)
                onResult(true)
            } else {
                onResult(false)
            }
        }
    }

    fun updateBackgroundBlurPreview(blur: Float) {
        _backgroundBlur.value = blur
    }

    fun setBackgroundBlur(blur: Float) {
        _backgroundBlur.value = blur
        prefs.edit().putFloat("background_blur", blur).apply()
    }

    fun isDarkThemeActive(): Boolean {
        return when (_themeMode.value) {
            "Claro" -> false
            "Oscuro" -> true
            "Automático" -> {
                val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                currentHour >= 18 || currentHour < 6 // Oscuro de 6 PM a 6 AM
            }
            "Color predominante" -> {
                // La oscuridad depende de la luminancia del color elegido.
                // AppTheme.kt la calcula independientemente, pero aquí
                // necesitamos un valor para pasar como `isDark` al FritoMusicTheme.
                // Devolvemos false porque AppTheme.kt sobreescribirá todo
                // con la lógica WCAG de luminancia.
                false
            }
            else -> true
        }
    }
}

