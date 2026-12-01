package com.frito.music.ui.theme

import android.app.Activity
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.core.view.WindowCompat
import kotlin.math.pow

data class AppColors(
    val background: Color,
    val surface: Color,
    val accent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val isDark: Boolean,
    val themeMode: String,
    val backgroundImageUri: String?
)

val LocalAppColors = compositionLocalOf<AppColors> {
    error("No AppColors provided")
}

/**
 * Calcula la luminancia relativa de un color según el estándar WCAG 2.1.
 * Devuelve un valor entre 0 (negro puro) y 1 (blanco puro).
 */
fun calculateLuminance(color: Color): Double {
    fun linearize(channel: Float): Double {
        val c = channel.toDouble()
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    val r = linearize(color.red)
    val g = linearize(color.green)
    val b = linearize(color.blue)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

/**
 * Calcula si el texto sobre un color debería ser blanco o negro
 * usando la ratio de contraste WCAG (mínimo 4.5:1 para texto normal).
 */
fun textColorForBackground(bgColor: Color): Color {
    val luminance = calculateLuminance(bgColor)
    // Si la luminancia > 0.35, el fondo es "claro" -> texto negro
    // Si la luminancia <= 0.35, el fondo es "oscuro" -> texto blanco
    return if (luminance > 0.35) Color.Black else Color.White
}

/**
 * Crea una versión más oscura o más clara de un color según su luminancia.
 * Si el color es oscuro, lo aclara. Si es claro, lo oscurece.
 * Sirve para generar el color de "superficie" a partir del color predominante.
 */
fun adjustColorForSurface(color: Color): Color {
    val luminance = calculateLuminance(color)
    val argb = color.toArgb()
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f

    return if (luminance < 0.35) {
        // Color oscuro -> surface será más claro (añadir ~15% de brillo)
        Color(
            red = (r + 0.18f).coerceIn(0f, 1f),
            green = (g + 0.18f).coerceIn(0f, 1f),
            blue = (b + 0.18f).coerceIn(0f, 1f)
        )
    } else {
        // Color claro -> surface será más oscuro (quitar ~15% de brillo)
        Color(
            red = (r - 0.18f).coerceIn(0f, 1f),
            green = (g - 0.18f).coerceIn(0f, 1f),
            blue = (b - 0.18f).coerceIn(0f, 1f)
        )
    }
}

@Composable
fun FritoMusicTheme(
    themeMode: String,
    accentColorValue: Long,
    backgroundImageUri: String?,
    isDark: Boolean,
    content: @Composable () -> Unit
) {
    val accent = Color(accentColorValue)
    val customSpec by FritoThemeEngine.activeSpec.collectAsState()
    val effectiveWallpaperUri = remember(backgroundImageUri, customSpec.enabled, customSpec.customWallpaperPath, customSpec.backgroundOverlay) {
        when {
            customSpec.enabled && !customSpec.customWallpaperPath.isNullOrBlank() -> customSpec.customWallpaperPath
            customSpec.hasScenicBackdrop -> null
            else -> backgroundImageUri
        }
    }
    val customFontFamily = remember(customSpec.enabled, customSpec.fontPack, customSpec.customFontPath) {
        FritoThemeEngine.resolveFontFamily(customSpec)
    }

    val appColors: AppColors = if (customSpec.enabled) {
        val hasWallpaper = !effectiveWallpaperUri.isNullOrBlank()
        val parsedBg = FritoThemeEngine.parseHexColor(customSpec.backgroundColorHex, Color(0xFF121212))
        val parsedSurface = FritoThemeEngine.parseHexColor(customSpec.surfaceColorHex, Color(0xFF1A1A1A))
        val parsedAccent = FritoThemeEngine.parseHexColor(customSpec.accentColorHex, accent)
        val parsedTextPrimary = FritoThemeEngine.parseHexColor(customSpec.textPrimaryHex, if (customSpec.isDark) Color.White else Color.Black)
        val parsedTextSecondary = FritoThemeEngine.parseHexColor(customSpec.textSecondaryHex, parsedTextPrimary.copy(alpha = 0.72f))
        AppColors(
            background = if (hasWallpaper) Color.Transparent else parsedBg,
            surface = if (hasWallpaper) parsedSurface.copy(alpha = 0.78f) else parsedSurface,
            accent = parsedAccent,
            textPrimary = if (hasWallpaper) Color.White else parsedTextPrimary,
            textSecondary = if (hasWallpaper) Color.White.copy(alpha = 0.78f) else parsedTextSecondary,
            isDark = if (hasWallpaper) true else customSpec.isDark,
            themeMode = themeMode,
            backgroundImageUri = effectiveWallpaperUri
        )
    } else when (themeMode) {
        "Color predominante" -> {
            // --- LÓGICA INTELIGENTE DE COLOR PREDOMINANTE ---
            val dominantColor = accent
            val luminance = calculateLuminance(dominantColor)
            val isDominantDark = luminance <= 0.35

            // Si hay fondo de pantalla, mantener texto de alto contraste (blanco sobre scrim tintado)
            val hasWallpaper = !backgroundImageUri.isNullOrBlank()
            val textPrimary = if (hasWallpaper) Color.White else textColorForBackground(dominantColor)
            val textSecondary = textPrimary.copy(alpha = 0.76f)
            val surface = if (hasWallpaper) {
                adjustColorForSurface(dominantColor).copy(alpha = 0.76f)
            } else {
                adjustColorForSurface(dominantColor)
            }

            AppColors(
                background = if (hasWallpaper) Color.Transparent else dominantColor,
                surface = surface,
                accent = if (hasWallpaper) dominantColor else textPrimary,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                isDark = if (hasWallpaper) true else isDominantDark,
                themeMode = themeMode,
                backgroundImageUri = backgroundImageUri
            )
        }
        else -> {
            // Modo Oscuro, Claro, Automático e imagen de fondo
            // textSecondary con contraste WCAG AA (>= 4.5:1) sobre el fondo:
            // #B3B3B3 sobre #121212 ≈ 5.1:1 (antes Color.Gray daba ~3.4:1)
            if (backgroundImageUri != null) {
                AppColors(
                    background = Color.Transparent,
                    surface = if (isDark) Color(0xAA121212) else Color(0xAAFFFFFF),
                    accent = accent,
                    textPrimary = if (isDark) Color.White else Color.Black,
                    textSecondary = if (isDark) Color(0xFFB3B3B3) else Color(0xFF444444),
                    isDark = isDark,
                    themeMode = themeMode,
                    backgroundImageUri = backgroundImageUri
                )
            } else if (isDark) {
                AppColors(
                    background = Color(0xFF121212),
                    surface = Color(0xFF1A1A1A),
                    accent = accent,
                    textPrimary = Color.White,
                    textSecondary = Color(0xFFB3B3B3),
                    isDark = true,
                    themeMode = themeMode,
                    backgroundImageUri = null
                )
            } else {
                AppColors(
                    background = Color(0xFFF5F5F5),
                    surface = Color(0xFFFFFFFF),
                    accent = accent,
                    textPrimary = Color.Black,
                    textSecondary = Color(0xFF444444),
                    isDark = false,
                    themeMode = themeMode,
                    backgroundImageUri = null
                )
            }
        }
    }

    // MaterialTheme real: los componentes M3 (diálogos, sheets, sliders, switches)
    // ahora heredan los colores del tema propio en vez del tema claro por defecto.
    val m3Scheme = if (appColors.isDark) {
        darkColorScheme(
            primary = appColors.accent,
            onPrimary = textColorForBackground(appColors.accent),
            secondary = appColors.accent,
            background = appColors.background.ifTransparentFallback(appColors.isDark),
            onBackground = appColors.textPrimary,
            surface = appColors.surface,
            onSurface = appColors.textPrimary,
            surfaceVariant = appColors.surface,
            onSurfaceVariant = appColors.textSecondary
        )
    } else {
        lightColorScheme(
            primary = appColors.accent,
            onPrimary = textColorForBackground(appColors.accent),
            secondary = appColors.accent,
            background = appColors.background.ifTransparentFallback(appColors.isDark),
            onBackground = appColors.textPrimary,
            surface = appColors.surface,
            onSurface = appColors.textPrimary,
            surfaceVariant = appColors.surface,
            onSurfaceVariant = appColors.textSecondary
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !appColors.isDark
                isAppearanceLightNavigationBars = !appColors.isDark
            }
        }
    }

    val themedTypography = remember(customFontFamily) {
        val base = Typography()
        if (customFontFamily == null) base else base.withFontFamily(customFontFamily)
    }

    CompositionLocalProvider(
        LocalAppColors provides appColors,
        LocalCustomThemeSpec provides customSpec,
        LocalFritoFontFamily provides customFontFamily
    ) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = themedTypography
        ) {
            val baseTextStyle = LocalTextStyle.current
            val effectiveTextStyle = if (customFontFamily != null) {
                baseTextStyle.copy(fontFamily = customFontFamily)
            } else {
                baseTextStyle
            }
            CompositionLocalProvider(LocalTextStyle provides effectiveTextStyle) {
                content()
            }
        }
    }
}

private fun Typography.withFontFamily(fontFamily: FontFamily): Typography = copy(
    displayLarge = displayLarge.copy(fontFamily = fontFamily),
    displayMedium = displayMedium.copy(fontFamily = fontFamily),
    displaySmall = displaySmall.copy(fontFamily = fontFamily),
    headlineLarge = headlineLarge.copy(fontFamily = fontFamily),
    headlineMedium = headlineMedium.copy(fontFamily = fontFamily),
    headlineSmall = headlineSmall.copy(fontFamily = fontFamily),
    titleLarge = titleLarge.copy(fontFamily = fontFamily),
    titleMedium = titleMedium.copy(fontFamily = fontFamily),
    titleSmall = titleSmall.copy(fontFamily = fontFamily),
    bodyLarge = bodyLarge.copy(fontFamily = fontFamily),
    bodyMedium = bodyMedium.copy(fontFamily = fontFamily),
    bodySmall = bodySmall.copy(fontFamily = fontFamily),
    labelLarge = labelLarge.copy(fontFamily = fontFamily),
    labelMedium = labelMedium.copy(fontFamily = fontFamily),
    labelSmall = labelSmall.copy(fontFamily = fontFamily)
)

/**
 * El fondo puede ser Transparent (modo imagen de fondo). Para el colorScheme M3
 * necesitamos un color sólido coherente; usamos el oscuro/claro estándar.
 */
private fun Color.ifTransparentFallback(isDark: Boolean): Color =
    if (this == Color.Transparent) (if (isDark) Color(0xFF121212) else Color(0xFFF5F5F5)) else this

