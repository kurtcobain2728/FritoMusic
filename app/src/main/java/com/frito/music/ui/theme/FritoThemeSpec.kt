package com.frito.music.ui.theme

import android.content.Context
import android.graphics.Typeface
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.frito.music.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Especificación declarativa v2 de temas estructurales para Frito Music.
 * Compatible con archivos .fritotheme (paquete ZIP con theme.json + fuente/wallpaper opcionales)
 * y archivos ligeros .fritotheme.json (incluyendo retrocompatibilidad 100% con v1).
 */
@Serializable
data class FritoThemeSpec(
    val schemaVersion: Int = 2,
    val id: String = "default",
    val name: String = "Frito Predeterminado",
    val author: String = "FritoMusic",
    val description: String = "Estética glassmorphism esmeralda original",
    val enabled: Boolean = false,
    // ── Capa 1: Paleta ──
    val backgroundColorHex: String = "#121212",
    val surfaceColorHex: String = "#1A1A1A",
    val accentColorHex: String = "#1DB954",
    val accentSecondaryHex: String = "#FFD166",
    val highlightColorHex: String = "#FF4D8D",
    val textPrimaryHex: String = "#FFFFFF",
    val textSecondaryHex: String = "#B3B3B3",
    val isDark: Boolean = true,
    // ── Capa 2: Geometría y Superficies ──
    val surfaceStyle: String = "GLASS",          // GLASS, PIXEL_STEPPED, CHAMFER_CUT_45, WALKMAN_METAL, WIN95_BEVEL, LIQUID_GLASS, VAPOR_SYNTH, FRUTIGER_AQUA_GEL
    val buttonStyle: String = "ROUNDED",         // ROUNDED, ARCADE_BEVEL, HEX_GLOW, METAL_DECK, WIN95_BEVEL, LIQUID_GLASS_ORB, VAPOR_CHROME_RING, FRUTIGER_AQUA_ORB
    val cardCornerRadiusDp: Int = 20,
    val borderWidthDp: Float = 1.2f,
    val shadowStyle: String = "SOFT_GLOW",       // SOFT_GLOW, HARD_PIXEL, NEON_GLOW, NONE
    // ── Capa 3: Tipografía ──
    val fontPack: String = "DEFAULT",            // DEFAULT, PIXEL_16BIT, CYBER_HUD, MONO_RETRO, CUSTOM
    val uppercaseHeaders: Boolean = false,
    // ── Capa 4: Navegación ──
    val navBarPosition: String = "BOTTOM_FLOATING", // BOTTOM_FLOATING, BOTTOM_DOCK, LEFT_RAIL, TOP_TABS
    val navBarIndicator: String = "ELASTIC_PILL",   // ELASTIC_PILL, PIXEL_BOX, NEON_SLASH, HARDWARE_LED, WIN95_TASKBAR, LIQUID_GLASS_PILL, VAPOR_NEON_PILL, FRUTIGER_AQUA_DOCK, UNDERLINE
    // ── Capa 5: Reproductor y MiniPlayer ──
    val progressBarStyle: String = "WAVEFORM",   // WAVEFORM, RPG_BLOCKS, DUAL_LASER_WAVE, VU_METER_LED, WIN95_SLIDER, LIQUID_GOLD_LINE, SYNTHWAVE_SPECTRUM, AQUA_DROPLET_SLIDER, CLASSIC, PILL_GLOW, DOTS, MINIMAL
    val artworkShape: String = "ROUNDED",        // ROUNDED, CRT_MONITOR, HEX_TARGET_BRACKETS, CASSETTE_DECK, WIN95_WINDOW, VINYL_TURNTABLE, VHS_CHROME_SUNSET, CD_JEWEL_CASE, CIRCLE_VINYL, SQUARE
    val miniPlayerFloating: Boolean = true,
    val showMiniPlayerProgress: Boolean = true,
    // ── Capa 6: Efectos de fondo y recursos empaquetados (.fritotheme) ──
    val backgroundOverlay: String = "NONE",      // NONE, CRT_SCANLINES, CYBER_GRID, BRUSHED_METAL, VAPOR_GRID, LIQUID_GLASS_MESH, VAPOR_SUNSET_HORIZON, FRUTIGER_AERO_AURORA
    val overlayOpacity: Float = 0.14f,
    val glowIntensity: Float = 0.35f,
    val customFontPath: String? = null,
    val customWallpaperPath: String? = null
) {
    val isPixelArt: Boolean get() = enabled && surfaceStyle == "PIXEL_STEPPED"
    val isCyberpunk: Boolean get() = enabled && surfaceStyle == "CHAMFER_CUT_45"
    val isWalkman: Boolean get() = enabled && surfaceStyle == "WALKMAN_METAL"
    val isVaporwave: Boolean get() = enabled && surfaceStyle == "WIN95_BEVEL"
    val isLiquidGlass: Boolean get() = enabled && surfaceStyle == "LIQUID_GLASS"
    val isVaporSunset: Boolean get() = enabled && surfaceStyle == "VAPOR_SYNTH"
    val isFrutigerAero: Boolean get() = enabled && surfaceStyle == "FRUTIGER_AQUA_GEL"
    val hasScenicBackdrop: Boolean get() = enabled && (backgroundOverlay == "VAPOR_SUNSET_HORIZON" || backgroundOverlay == "FRUTIGER_AERO_AURORA")
}

val LocalCustomThemeSpec = compositionLocalOf { FritoThemeSpec() }
val LocalFritoFontFamily = compositionLocalOf<FontFamily?> { null }

object FritoThemeEngine {
    private const val PREFS_NAME = "frito_custom_theme_prefs"
    private const val KEY_SPEC_JSON = "active_theme_spec_json"

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _activeSpec = MutableStateFlow(FritoThemeSpec())
    val activeSpec: StateFlow<FritoThemeSpec> = _activeSpec.asStateFlow()

    private val VALID_SURFACE_STYLES = setOf(
        "GLASS", "PIXEL_STEPPED", "CHAMFER_CUT_45", "WALKMAN_METAL",
        "WIN95_BEVEL", "LIQUID_GLASS", "VAPOR_SYNTH", "FRUTIGER_AQUA_GEL"
    )
    private val VALID_BUTTON_STYLES = setOf(
        "ROUNDED", "ARCADE_BEVEL", "HEX_GLOW", "METAL_DECK",
        "WIN95_BEVEL", "LIQUID_GLASS_ORB", "VAPOR_CHROME_RING", "FRUTIGER_AQUA_ORB"
    )
    private val VALID_SHADOW_STYLES = setOf("SOFT_GLOW", "HARD_PIXEL", "NEON_GLOW", "NONE")
    private val VALID_FONT_PACKS = setOf("DEFAULT", "PIXEL_16BIT", "CYBER_HUD", "MONO_RETRO", "CUSTOM")
    private val VALID_NAV_POSITIONS = setOf("BOTTOM_FLOATING", "BOTTOM_DOCK", "LEFT_RAIL", "TOP_TABS")
    private val VALID_NAV_INDICATORS = setOf(
        "ELASTIC_PILL", "PIXEL_BOX", "NEON_SLASH", "HARDWARE_LED",
        "WIN95_TASKBAR", "LIQUID_GLASS_PILL", "VAPOR_NEON_PILL", "FRUTIGER_AQUA_DOCK", "UNDERLINE"
    )
    private val VALID_PROGRESS_STYLES = setOf(
        "WAVEFORM", "RPG_BLOCKS", "DUAL_LASER_WAVE", "VU_METER_LED", "WIN95_SLIDER",
        "LIQUID_GOLD_LINE", "SYNTHWAVE_SPECTRUM", "AQUA_DROPLET_SLIDER",
        "CLASSIC", "PILL_GLOW", "DOTS", "MINIMAL"
    )
    private val VALID_ARTWORK_SHAPES = setOf(
        "ROUNDED", "CRT_MONITOR", "HEX_TARGET_BRACKETS", "CASSETTE_DECK",
        "WIN95_WINDOW", "VINYL_TURNTABLE", "VHS_CHROME_SUNSET", "CD_JEWEL_CASE",
        "CIRCLE_VINYL", "SQUARE"
    )
    private val VALID_OVERLAYS = setOf(
        "NONE", "CRT_SCANLINES", "CYBER_GRID", "BRUSHED_METAL",
        "VAPOR_GRID", "LIQUID_GLASS_MESH", "VAPOR_SUNSET_HORIZON", "FRUTIGER_AERO_AURORA"
    )

    val PIXEL_ART_16BIT = FritoThemeSpec(
        schemaVersion = 2,
        id = "pixel_art_16bit",
        name = "Pixel Art 16-Bit",
        author = "FritoMusic Oficial",
        description = "Marco CRT retro, barra RPG de bloques, botones arcade biselados y fuente 16-bit",
        enabled = true,
        backgroundColorHex = "#121024",
        surfaceColorHex = "#1E1B3A",
        accentColorHex = "#38F28B",
        accentSecondaryHex = "#FFD166",
        highlightColorHex = "#FF4D8D",
        textPrimaryHex = "#FFFFFF",
        textSecondaryHex = "#B4B0D6",
        isDark = true,
        surfaceStyle = "PIXEL_STEPPED",
        buttonStyle = "ARCADE_BEVEL",
        cardCornerRadiusDp = 4,
        borderWidthDp = 2.0f,
        shadowStyle = "HARD_PIXEL",
        fontPack = "PIXEL_16BIT",
        uppercaseHeaders = false,
        navBarPosition = "BOTTOM_DOCK",
        navBarIndicator = "PIXEL_BOX",
        progressBarStyle = "RPG_BLOCKS",
        artworkShape = "CRT_MONITOR",
        miniPlayerFloating = true,
        showMiniPlayerProgress = true,
        backgroundOverlay = "CRT_SCANLINES",
        overlayOpacity = 0.16f,
        glowIntensity = 0.0f
    )

    val CYBERPUNK_HUD = FritoThemeSpec(
        schemaVersion = 2,
        id = "cyberpunk_hud_2077",
        name = "Cyberpunk HUD",
        author = "FritoMusic Oficial",
        description = "Cortes 45°, carátula hexagonal con miras tácticas, láser bicolor y dock neón",
        enabled = true,
        backgroundColorHex = "#07070D",
        surfaceColorHex = "#101422",
        accentColorHex = "#00F0FF",
        accentSecondaryHex = "#FCEE0A",
        highlightColorHex = "#FF0055",
        textPrimaryHex = "#F8FAFC",
        textSecondaryHex = "#8FA8CC",
        isDark = true,
        surfaceStyle = "CHAMFER_CUT_45",
        buttonStyle = "HEX_GLOW",
        cardCornerRadiusDp = 12,
        borderWidthDp = 1.4f,
        shadowStyle = "NEON_GLOW",
        fontPack = "CYBER_HUD",
        uppercaseHeaders = true,
        navBarPosition = "BOTTOM_DOCK",
        navBarIndicator = "NEON_SLASH",
        progressBarStyle = "DUAL_LASER_WAVE",
        artworkShape = "HEX_TARGET_BRACKETS",
        miniPlayerFloating = true,
        showMiniPlayerProgress = true,
        backgroundOverlay = "CYBER_GRID",
        overlayOpacity = 0.22f,
        glowIntensity = 0.85f
    )

    val WALKMAN_80S = FritoThemeSpec(
        schemaVersion = 2,
        id = "walkman_cassette_80s",
        name = "Walkman 80s",
        author = "FritoMusic Oficial",
        description = "Aluminio cepillado, casete con carretes giratorios, VU-meter LED y teclas físicas",
        enabled = true,
        backgroundColorHex = "#151311",
        surfaceColorHex = "#24201C",
        accentColorHex = "#FF7A00",
        accentSecondaryHex = "#38F28B",
        highlightColorHex = "#FF3B30",
        textPrimaryHex = "#FFF7ED",
        textSecondaryHex = "#B0A59A",
        isDark = true,
        surfaceStyle = "WALKMAN_METAL",
        buttonStyle = "METAL_DECK",
        cardCornerRadiusDp = 10,
        borderWidthDp = 1.3f,
        shadowStyle = "SOFT_GLOW",
        fontPack = "MONO_RETRO",
        uppercaseHeaders = true,
        navBarPosition = "BOTTOM_DOCK",
        navBarIndicator = "HARDWARE_LED",
        progressBarStyle = "VU_METER_LED",
        artworkShape = "CASSETTE_DECK",
        miniPlayerFloating = true,
        showMiniPlayerProgress = true,
        backgroundOverlay = "BRUSHED_METAL",
        overlayOpacity = 0.24f,
        glowIntensity = 0.55f
    )

    val VAPORWAVE_98 = FritoThemeSpec(
        schemaVersion = 2,
        id = "vaporwave_win98",
        name = "Vaporwave 98",
        author = "FritoMusic Oficial",
        description = "Ventanas 3D Windows 95, barras azul→rosa vaporwave, LCD Winamp y barra de tareas",
        enabled = true,
        backgroundColorHex = "#0B5D63",
        surfaceColorHex = "#C0C0C0",
        accentColorHex = "#FF71CE",
        accentSecondaryHex = "#01CDFE",
        highlightColorHex = "#05FFA1",
        textPrimaryHex = "#FFFFFF",
        textSecondaryHex = "#D7F3F5",
        isDark = true,
        surfaceStyle = "WIN95_BEVEL",
        buttonStyle = "WIN95_BEVEL",
        cardCornerRadiusDp = 0,
        borderWidthDp = 2.0f,
        shadowStyle = "HARD_PIXEL",
        fontPack = "MONO_RETRO",
        uppercaseHeaders = false,
        navBarPosition = "BOTTOM_DOCK",
        navBarIndicator = "WIN95_TASKBAR",
        progressBarStyle = "WIN95_SLIDER",
        artworkShape = "WIN95_WINDOW",
        miniPlayerFloating = true,
        showMiniPlayerProgress = true,
        backgroundOverlay = "VAPOR_GRID",
        overlayOpacity = 0.26f,
        glowIntensity = 0.2f
    )

    val LIQUID_GLASS = FritoThemeSpec(
        schemaVersion = 2,
        id = "liquid_glass_hifi",
        name = "Liquid Glass",
        author = "FritoMusic Oficial",
        description = "Cristal líquido translúcido con refracción especular, vinilo giratorio Hi-Fi y aguja dorada",
        enabled = true,
        backgroundColorHex = "#090B12",
        surfaceColorHex = "#1A2030",
        accentColorHex = "#E5C17B",
        accentSecondaryHex = "#9AD8FF",
        highlightColorHex = "#FFFFFF",
        textPrimaryHex = "#FAF8F5",
        textSecondaryHex = "#C6CDD9",
        isDark = true,
        surfaceStyle = "LIQUID_GLASS",
        buttonStyle = "LIQUID_GLASS_ORB",
        cardCornerRadiusDp = 26,
        borderWidthDp = 1.2f,
        shadowStyle = "SOFT_GLOW",
        fontPack = "DEFAULT",
        uppercaseHeaders = false,
        navBarPosition = "BOTTOM_FLOATING",
        navBarIndicator = "LIQUID_GLASS_PILL",
        progressBarStyle = "LIQUID_GOLD_LINE",
        artworkShape = "VINYL_TURNTABLE",
        miniPlayerFloating = true,
        showMiniPlayerProgress = true,
        backgroundOverlay = "LIQUID_GLASS_MESH",
        overlayOpacity = 0.42f,
        glowIntensity = 0.9f
    )

    val VAPORWAVE_SUNSET = FritoThemeSpec(
        schemaVersion = 2,
        id = "vaporwave_sunset_84",
        name = "Vaporwave Sunset",
        author = "FritoMusic Oficial",
        description = "Sol retro a rayas, palmeras, rejilla cian neón, marco VHS cromado y ondas synthwave",
        enabled = true,
        backgroundColorHex = "#140924",
        surfaceColorHex = "#241142",
        accentColorHex = "#FF2A9D",
        accentSecondaryHex = "#00F0FF",
        highlightColorHex = "#FFB84D",
        textPrimaryHex = "#FFF5FA",
        textSecondaryHex = "#E4B8E8",
        isDark = true,
        surfaceStyle = "VAPOR_SYNTH",
        buttonStyle = "VAPOR_CHROME_RING",
        cardCornerRadiusDp = 18,
        borderWidthDp = 1.4f,
        shadowStyle = "NEON_GLOW",
        fontPack = "CYBER_HUD",
        uppercaseHeaders = true,
        navBarPosition = "BOTTOM_FLOATING",
        navBarIndicator = "VAPOR_NEON_PILL",
        progressBarStyle = "SYNTHWAVE_SPECTRUM",
        artworkShape = "VHS_CHROME_SUNSET",
        miniPlayerFloating = true,
        showMiniPlayerProgress = true,
        backgroundOverlay = "VAPOR_SUNSET_HORIZON",
        overlayOpacity = 0.48f,
        glowIntensity = 0.90f
    )

    val FRUTIGER_AERO = FritoThemeSpec(
        schemaVersion = 2,
        id = "frutiger_aero_2008",
        name = "Frutiger Aero",
        author = "FritoMusic Oficial",
        description = "Aurora azul cielo y verde pradera, burbujas flotantes, caja de CD cristalina y gel Aqua brillante",
        enabled = true,
        backgroundColorHex = "#24AEF5",
        surfaceColorHex = "#E4F8FF",
        accentColorHex = "#0098E5",
        accentSecondaryHex = "#28C74A",
        highlightColorHex = "#74F0FF",
        textPrimaryHex = "#052C42",
        textSecondaryHex = "#195670",
        isDark = false,
        surfaceStyle = "FRUTIGER_AQUA_GEL",
        buttonStyle = "FRUTIGER_AQUA_ORB",
        cardCornerRadiusDp = 22,
        borderWidthDp = 1.5f,
        shadowStyle = "SOFT_GLOW",
        fontPack = "DEFAULT",
        uppercaseHeaders = false,
        navBarPosition = "BOTTOM_FLOATING",
        navBarIndicator = "FRUTIGER_AQUA_DOCK",
        progressBarStyle = "AQUA_DROPLET_SLIDER",
        artworkShape = "CD_JEWEL_CASE",
        miniPlayerFloating = true,
        showMiniPlayerProgress = true,
        backgroundOverlay = "FRUTIGER_AERO_AURORA",
        overlayOpacity = 0.50f,
        glowIntensity = 0.85f
    )

    val FEATURED_NATIVE_THEMES: List<FritoThemeSpec> = listOf(
        PIXEL_ART_16BIT,
        CYBERPUNK_HUD,
        WALKMAN_80S,
        VAPORWAVE_98,
        LIQUID_GLASS,
        VAPORWAVE_SUNSET,
        FRUTIGER_AERO
    )

    val BUILT_IN_PRESETS: List<FritoThemeSpec> = FEATURED_NATIVE_THEMES + listOf(
        FritoThemeSpec(
            id = "amoled_pure",
            name = "AMOLED Puro",
            author = "FritoMusic",
            description = "Negro absoluto para pantallas OLED con acento esmeralda",
            enabled = true,
            backgroundColorHex = "#000000",
            surfaceColorHex = "#101014",
            accentColorHex = "#1DB954",
            accentSecondaryHex = "#34D399",
            highlightColorHex = "#10B981",
            textPrimaryHex = "#FFFFFF",
            textSecondaryHex = "#9CA3AF",
            isDark = true,
            progressBarStyle = "WAVEFORM",
            artworkShape = "ROUNDED",
            cardCornerRadiusDp = 24
        ),
        FritoThemeSpec(
            id = "minimal_pure",
            name = "Minimalista Puro",
            author = "FritoMusic",
            description = "Interfaz clara limpia con portada cuadrada y barra minimal",
            enabled = true,
            backgroundColorHex = "#F7F8FA",
            surfaceColorHex = "#FFFFFF",
            accentColorHex = "#111827",
            accentSecondaryHex = "#374151",
            highlightColorHex = "#2563EB",
            textPrimaryHex = "#111827",
            textSecondaryHex = "#6B7280",
            isDark = false,
            progressBarStyle = "MINIMAL",
            artworkShape = "SQUARE",
            cardCornerRadiusDp = 12
        )
    )

    val pixelFontFamily: FontFamily by lazy {
        FontFamily(
            Font(R.font.silkscreen_regular, FontWeight.Normal),
            Font(R.font.silkscreen_regular, FontWeight.Medium),
            Font(R.font.silkscreen_bold, FontWeight.SemiBold),
            Font(R.font.silkscreen_bold, FontWeight.Bold),
            Font(R.font.silkscreen_bold, FontWeight.ExtraBold)
        )
    }

    val cyberFontFamily: FontFamily by lazy {
        FontFamily(
            Font(R.font.chakra_petch_semibold, FontWeight.Normal),
            Font(R.font.chakra_petch_semibold, FontWeight.Medium),
            Font(R.font.chakra_petch_semibold, FontWeight.SemiBold),
            Font(R.font.chakra_petch_bold, FontWeight.Bold),
            Font(R.font.chakra_petch_bold, FontWeight.ExtraBold)
        )
    }

    fun resolveFontFamily(spec: FritoThemeSpec): FontFamily? {
        if (!spec.enabled) return null
        if (!spec.customFontPath.isNullOrBlank()) {
            val file = File(spec.customFontPath)
            if (file.exists() && file.length() > 0L) {
                runCatching {
                    return FontFamily(Typeface.createFromFile(file))
                }
            }
        }
        return when (spec.fontPack.uppercase()) {
            "PIXEL_16BIT" -> pixelFontFamily
            "CYBER_HUD" -> cyberFontFamily
            "MONO_RETRO" -> FontFamily.Monospace
            else -> null
        }
    }

    fun init(context: Context) {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SPEC_JSON, null)
        if (!raw.isNullOrBlank()) {
            importFromJson(raw).onSuccess { spec ->
                _activeSpec.value = sanitize(spec)
            }
        }
    }

    fun sanitize(spec: FritoThemeSpec): FritoThemeSpec {
        return spec.copy(
            cardCornerRadiusDp = spec.cardCornerRadiusDp.coerceIn(0, 32),
            borderWidthDp = spec.borderWidthDp.coerceIn(0f, 4f),
            overlayOpacity = spec.overlayOpacity.coerceIn(0f, 0.55f),
            glowIntensity = spec.glowIntensity.coerceIn(0f, 1f),
            surfaceStyle = spec.surfaceStyle.uppercase().takeIf { it in VALID_SURFACE_STYLES } ?: "GLASS",
            buttonStyle = spec.buttonStyle.uppercase().takeIf { it in VALID_BUTTON_STYLES } ?: "ROUNDED",
            shadowStyle = spec.shadowStyle.uppercase().takeIf { it in VALID_SHADOW_STYLES } ?: "SOFT_GLOW",
            fontPack = spec.fontPack.uppercase().takeIf { it in VALID_FONT_PACKS } ?: "DEFAULT",
            navBarPosition = spec.navBarPosition.uppercase().takeIf { it in VALID_NAV_POSITIONS } ?: "BOTTOM_FLOATING",
            navBarIndicator = spec.navBarIndicator.uppercase().takeIf { it in VALID_NAV_INDICATORS } ?: "ELASTIC_PILL",
            progressBarStyle = spec.progressBarStyle.uppercase().takeIf { it in VALID_PROGRESS_STYLES } ?: "WAVEFORM",
            artworkShape = spec.artworkShape.uppercase().takeIf { it in VALID_ARTWORK_SHAPES } ?: "ROUNDED",
            backgroundOverlay = spec.backgroundOverlay.uppercase().takeIf { it in VALID_OVERLAYS } ?: "NONE"
        )
    }

    fun applySpec(context: Context, spec: FritoThemeSpec) {
        val clean = sanitize(spec)
        _activeSpec.value = clean
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SPEC_JSON, exportToJson(clean))
            .apply()
    }

    fun resetToDefault(context: Context) {
        val def = FritoThemeSpec(enabled = false)
        _activeSpec.value = def
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_SPEC_JSON)
            .apply()
    }

    fun exportToJson(spec: FritoThemeSpec): String = json.encodeToString(spec)

    fun isValidHexColor(hex: String): Boolean {
        val clean = hex.trim().removePrefix("#")
        if (clean.length != 6 && clean.length != 8) return false
        return clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    }

    fun importFromJson(rawJson: String): Result<FritoThemeSpec> = runCatching {
        val decoded = json.decodeFromString<FritoThemeSpec>(rawJson)
        require(isValidHexColor(decoded.backgroundColorHex)) { "Color de fondo inválido: ${decoded.backgroundColorHex}" }
        require(isValidHexColor(decoded.surfaceColorHex)) { "Color de superficie inválido: ${decoded.surfaceColorHex}" }
        require(isValidHexColor(decoded.accentColorHex)) { "Color de acento inválido: ${decoded.accentColorHex}" }
        require(isValidHexColor(decoded.accentSecondaryHex)) { "Color secundario inválido: ${decoded.accentSecondaryHex}" }
        require(isValidHexColor(decoded.highlightColorHex)) { "Color resaltado inválido: ${decoded.highlightColorHex}" }
        require(isValidHexColor(decoded.textPrimaryHex)) { "Color de texto primario inválido: ${decoded.textPrimaryHex}" }
        require(isValidHexColor(decoded.textSecondaryHex)) { "Color de texto secundario inválido: ${decoded.textSecondaryHex}" }
        sanitize(decoded)
    }

    fun parseHexColor(hex: String, fallback: Color = Color(0xFF1DB954)): Color {
        return runCatching {
            val clean = hex.trim().removePrefix("#")
            val parsedLong = when (clean.length) {
                6 -> ("FF$clean").toLong(16)
                8 -> clean.toLong(16)
                else -> throw IllegalArgumentException("Color hex inválido: $hex")
            }
            Color(parsedLong)
        }.getOrDefault(fallback)
    }
}
