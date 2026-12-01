package com.frito.music.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.frito.music.ui.theme.AppColors
import com.frito.music.ui.theme.ChamferCutShape
import com.frito.music.ui.theme.FritoCdJewelCaseFrame
import com.frito.music.ui.theme.FritoCrtMonitorFrame
import com.frito.music.ui.theme.FritoCyberHexArtworkFrame
import com.frito.music.ui.theme.FritoLiquidVinylTurntableFrame
import com.frito.music.ui.theme.FritoThemeEngine
import com.frito.music.ui.theme.FritoThemePackManager
import com.frito.music.ui.theme.FritoThemeSpec
import com.frito.music.ui.theme.FritoVhsChromeSunsetFrame
import com.frito.music.ui.theme.FritoWalkmanCassetteFrame
import com.frito.music.ui.theme.FritoWin95WindowFrame
import com.frito.music.ui.theme.LocalAppColors
import com.frito.music.ui.theme.PixelSteppedShape
import com.frito.music.ui.theme.frutigerAeroSurface
import com.frito.music.ui.theme.liquidGlassSurface
import com.frito.music.ui.theme.textColorForBackground
import com.frito.music.ui.theme.vaporSynthSurface
import com.frito.music.ui.theme.win95Bevel
import kotlinx.coroutines.launch

/**
 * Estudio de Temas v2 integrado en Frito Music:
 * - Galería de temas oficiales nativos (Pixel Art 16-Bit, Cyberpunk HUD y más).
 * - Personalización estructural en vivo (geometría, marco de carátula, barra de progreso,
 *   posición/indicador de navegación, botones, tipografía, efectos CRT/HUD y colores).
 * - Importación y exportación de paquetes .fritotheme (ZIP) y .fritotheme.json.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeStudioScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Estudio de Temas", color = appColors.textPrimary, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver", tint = appColors.textPrimary)
                    }
                },
                actions = {
                    IconButton(onClick = {
                        FritoThemeEngine.resetToDefault(context)
                        Toast.makeText(context, "Tema original restaurado", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = "Restablecer", tint = appColors.textSecondary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = appColors.background)
            )
        },
        containerColor = appColors.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .padding(bottom = 120.dp)
        ) {
            ThemeStudioEmbeddedContent()
        }
    }
}

/**
 * Contenido reutilizable del Estudio de Temas v2 para embeberlo directamente dentro de [AppearanceScreen].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeStudioEmbeddedContent(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    val activeSpec by FritoThemeEngine.activeSpec.collectAsState()
    val scope = rememberCoroutineScope()

    var draft by remember(activeSpec) { mutableStateOf(activeSpec) }
    var showRawJsonDialog by remember { mutableStateOf(false) }
    var rawJsonInput by remember { mutableStateOf("") }
    var isExporting by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                FritoThemePackManager.importFromUri(context, uri)
                    .onSuccess { spec ->
                        draft = spec
                        FritoThemeEngine.applySpec(context, spec)
                        Toast.makeText(context, "Tema \"${spec.name}\" instalado y aplicado", Toast.LENGTH_LONG).show()
                    }
                    .onFailure { err ->
                        Toast.makeText(
                            context,
                            "Archivo .fritotheme inválido: ${err.localizedMessage ?: "error"}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
        }
    }

    val previewBg = FritoThemeEngine.parseHexColor(draft.backgroundColorHex, appColors.background)
    val previewSurface = FritoThemeEngine.parseHexColor(draft.surfaceColorHex, appColors.surface)
    val previewAccent = FritoThemeEngine.parseHexColor(draft.accentColorHex, appColors.accent)
    val previewSecondary = FritoThemeEngine.parseHexColor(draft.accentSecondaryHex, Color(0xFFFFD166))
    val previewHighlight = FritoThemeEngine.parseHexColor(draft.highlightColorHex, Color(0xFFFF4D8D))
    val previewText = FritoThemeEngine.parseHexColor(draft.textPrimaryHex, appColors.textPrimary)
    val previewSub = FritoThemeEngine.parseHexColor(draft.textSecondaryHex, appColors.textSecondary)
    val previewFont = remember(draft.fontPack, draft.customFontPath) {
        FritoThemeEngine.resolveFontFamily(draft.copy(enabled = true))
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
            // ── 1. Temas Oficiales Nativos Destacados (Pixel Art 16-Bit y Cyberpunk HUD) ──
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Temas Nativos Oficiales",
                    color = appColors.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "Toca un tema oficial para previsualizar y aplicarlo al instante",
                    color = appColors.textSecondary,
                    fontSize = 12.5.sp
                )
                // Galería de los 7 temas nativos oficiales en filas de 2 (+ tarjeta destacada final)
                val featured = FritoThemeEngine.FEATURED_NATIVE_THEMES
                featured.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        pair.forEach { preset ->
                            FeaturedNativeThemeCard(
                                preset = preset,
                                isSelected = activeSpec.enabled && activeSpec.id == preset.id,
                                onClick = {
                                    draft = preset
                                    FritoThemeEngine.applySpec(context, preset)
                                    Toast.makeText(context, "Tema ${preset.name} activado", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Más presets integrados + botón volver al tema original
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        val isOriginal = !activeSpec.enabled
                        Column(
                            modifier = Modifier
                                .width(126.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(appColors.surface)
                                .border(
                                    width = if (isOriginal) 2.dp else 1.dp,
                                    color = if (isOriginal) appColors.accent else appColors.textSecondary.copy(alpha = 0.25f),
                                    shape = RoundedCornerShape(16.dp)
                                )
                                .clickable {
                                    FritoThemeEngine.resetToDefault(context)
                                    Toast.makeText(context, "Frito Glass Original activado", Toast.LENGTH_SHORT).show()
                                }
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.size(16.dp).clip(CircleShape).background(Color(0xFF121212)))
                                Box(Modifier.size(16.dp).clip(CircleShape).background(Color(0xFF1DB954)))
                            }
                            Text("Frito Original", color = appColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1)
                            Text("Glassmorphism", color = appColors.textSecondary, fontSize = 10.5.sp, maxLines = 1)
                        }
                    }
                    items(FritoThemeEngine.BUILT_IN_PRESETS.drop(FritoThemeEngine.FEATURED_NATIVE_THEMES.size)) { preset ->
                        val pBg = FritoThemeEngine.parseHexColor(preset.backgroundColorHex)
                        val pAcc = FritoThemeEngine.parseHexColor(preset.accentColorHex)
                        val pTxt = FritoThemeEngine.parseHexColor(preset.textPrimaryHex)
                        val isSel = activeSpec.enabled && activeSpec.id == preset.id
                        Column(
                            modifier = Modifier
                                .width(136.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(pBg)
                                .border(
                                    width = if (isSel) 2.2.dp else 1.dp,
                                    color = if (isSel) pAcc else pAcc.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(16.dp)
                                )
                                .clickable {
                                    draft = preset
                                    FritoThemeEngine.applySpec(context, preset)
                                }
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.size(16.dp).clip(CircleShape).background(pAcc))
                                Box(Modifier.size(16.dp).clip(CircleShape).background(FritoThemeEngine.parseHexColor(preset.surfaceColorHex)))
                            }
                            Text(preset.name, color = pTxt, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(preset.progressBarStyle, color = pAcc, fontSize = 10.sp, maxLines = 1)
                        }
                    }
                }
            }

            // ── 2. Vista Previa en Vivo ──
            val previewShape = remember(draft.surfaceStyle, draft.cardCornerRadiusDp) {
                when (draft.surfaceStyle) {
                    "PIXEL_STEPPED" -> PixelSteppedShape(7f)
                    "CHAMFER_CUT_45" -> ChamferCutShape(24f, asymmetric = true)
                    else -> RoundedCornerShape(draft.cardCornerRadiusDp.coerceIn(4, 28).dp)
                }
            }
            val isFrutigerPreview = draft.surfaceStyle == "FRUTIGER_AQUA_GEL"
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(previewShape)
                    .background(previewBg)
                    .border(
                        width = if (draft.surfaceStyle == "PIXEL_STEPPED") 2.dp else 1.4.dp,
                        color = if (isFrutigerPreview) Color.White.copy(alpha = 0.9f) else previewAccent.copy(alpha = 0.65f),
                        shape = previewShape
                    )
            ) {
                com.frito.music.ui.theme.FritoBackgroundOverlay(
                    spec = draft.copy(enabled = true),
                    modifier = Modifier.matchParentSize()
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "VISTA PREVIA • ${draft.name.uppercase()}",
                        color = if (isFrutigerPreview) Color.White else previewAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = previewFont,
                        letterSpacing = 1.sp
                    )

                when (draft.artworkShape) {
                    "CRT_MONITOR" -> {
                        FritoCrtMonitorFrame(
                            accentColor = previewAccent,
                            modifier = Modifier.size(104.dp)
                        ) {
                            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = previewAccent, modifier = Modifier.size(34.dp))
                        }
                    }
                    "HEX_TARGET_BRACKETS" -> {
                        FritoCyberHexArtworkFrame(
                            cyanAccent = previewAccent,
                            yellowAccent = previewSecondary,
                            modifier = Modifier.size(110.dp)
                        ) {
                            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = previewAccent, modifier = Modifier.size(36.dp))
                        }
                    }
                    "CASSETTE_DECK" -> {
                        FritoWalkmanCassetteFrame(
                            isPlaying = true,
                            accentColor = previewAccent,
                            modifier = Modifier.size(124.dp)
                        ) {
                            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = previewAccent, modifier = Modifier.size(30.dp))
                        }
                    }
                    "WIN95_WINDOW" -> {
                        FritoWin95WindowFrame(
                            windowTitle = "Frito.exe",
                            modifier = Modifier.size(122.dp)
                        ) {
                            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = previewAccent, modifier = Modifier.size(34.dp))
                        }
                    }
                    "VINYL_TURNTABLE" -> {
                        FritoLiquidVinylTurntableFrame(
                            isPlaying = true,
                            goldAccent = previewAccent,
                            modifier = Modifier.size(128.dp)
                        ) {
                            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = previewAccent, modifier = Modifier.size(22.dp))
                        }
                    }
                    "VHS_CHROME_SUNSET" -> {
                        FritoVhsChromeSunsetFrame(
                            pinkAccent = previewAccent,
                            cyanAccent = previewSecondary,
                            isPlaying = true,
                            modifier = Modifier.size(130.dp)
                        ) {
                            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = previewAccent, modifier = Modifier.size(34.dp))
                        }
                    }
                    "CD_JEWEL_CASE" -> {
                        FritoCdJewelCaseFrame(
                            modifier = Modifier.size(130.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Brush.linearGradient(listOf(Color(0xFF1BB3F5), Color(0xFF4BE0A8)))),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(36.dp))
                            }
                        }
                    }
                    else -> {
                        val artShape = when (draft.artworkShape) {
                            "CIRCLE_VINYL" -> CircleShape
                            "SQUARE" -> RoundedCornerShape(4.dp)
                            else -> RoundedCornerShape(18.dp)
                        }
                        Box(
                            modifier = Modifier
                                .size(92.dp)
                                .clip(artShape)
                                .background(previewSurface),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = previewAccent, modifier = Modifier.size(38.dp))
                        }
                    }
                }

                    Text(
                        text = if (draft.uppercaseHeaders) "ATARDECER 16-BIT" else "Atardecer 16-Bit",
                        color = if (isFrutigerPreview) Color.White else previewText,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        fontFamily = previewFont
                    )
                    Text(
                        text = "Frito Music • ${draft.navBarPosition}",
                        color = if (isFrutigerPreview) Color.White.copy(alpha = 0.88f) else previewSub,
                        fontSize = 11.5.sp,
                        fontFamily = previewFont
                    )

                    // Barra de progreso previa
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(if (draft.progressBarStyle == "RPG_BLOCKS") RoundedCornerShape(0.dp) else RoundedCornerShape(4.dp))
                            .background(previewSurface)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.62f)
                                .fillMaxHeight()
                                .background(
                                    Brush.horizontalGradient(listOf(previewAccent, previewSecondary))
                                )
                        )
                    }

                    // Muestra de colores activos
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(16.dp).clip(CircleShape).background(previewAccent))
                        Box(Modifier.size(16.dp).clip(CircleShape).background(previewSecondary))
                        Box(Modifier.size(16.dp).clip(CircleShape).background(previewHighlight))
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(if (draft.buttonStyle == "ARCADE_BEVEL") PixelSteppedShape(4f) else CircleShape)
                                .background(previewAccent),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = textColorForBackground(previewAccent))
                        }
                    }
                }
            }

            // ── 3. Controles estructurales del Estudio ──
            StudioSectionTitle("Geometría y Superficies", appColors)
            StudioChipGroup(
                options = listOf(
                    "GLASS" to "Cristal",
                    "LIQUID_GLASS" to "Liquid Glass",
                    "VAPOR_SYNTH" to "Vapor Sunset",
                    "FRUTIGER_AQUA_GEL" to "Frutiger Aqua",
                    "PIXEL_STEPPED" to "Pixel 16-Bit",
                    "CHAMFER_CUT_45" to "Cyberpunk 45°",
                    "WALKMAN_METAL" to "Walkman Metal",
                    "WIN95_BEVEL" to "Win95 3D"
                ),
                selected = draft.surfaceStyle,
                appColors = appColors,
                onSelect = { draft = draft.copy(surfaceStyle = it, enabled = true) }
            )

            StudioSectionTitle("Tipografía", appColors)
            StudioChipGroup(
                options = listOf(
                    "DEFAULT" to "Sistema",
                    "PIXEL_16BIT" to "Pixel 16-Bit",
                    "CYBER_HUD" to "Cyberpunk HUD",
                    "MONO_RETRO" to "Retro Mono"
                ),
                selected = draft.fontPack,
                appColors = appColors,
                onSelect = { draft = draft.copy(fontPack = it, enabled = true) }
            )

            StudioSectionTitle("Marco de Carátula", appColors)
            StudioChipGroup(
                options = listOf(
                    "ROUNDED" to "Redondeada",
                    "VHS_CHROME_SUNSET" to "VHS Atardecer",
                    "CD_JEWEL_CASE" to "Caja de CD",
                    "VINYL_TURNTABLE" to "Vinilo + Aguja",
                    "CRT_MONITOR" to "Monitor CRT",
                    "HEX_TARGET_BRACKETS" to "Hex Miras HUD",
                    "CASSETTE_DECK" to "Casete Walkman",
                    "WIN95_WINDOW" to "Ventana Win95",
                    "CIRCLE_VINYL" to "Vinilo Simple",
                    "SQUARE" to "Cuadrada"
                ),
                selected = draft.artworkShape,
                appColors = appColors,
                onSelect = { draft = draft.copy(artworkShape = it, enabled = true) }
            )

            StudioSectionTitle("Barra de Progreso", appColors)
            StudioChipGroup(
                options = listOf(
                    "WAVEFORM" to "Waveform",
                    "SYNTHWAVE_SPECTRUM" to "Synthwave EQ",
                    "AQUA_DROPLET_SLIDER" to "Gota Aqua",
                    "LIQUID_GOLD_LINE" to "Liquid Gold",
                    "RPG_BLOCKS" to "Bloques RPG",
                    "DUAL_LASER_WAVE" to "Láser Dual",
                    "VU_METER_LED" to "VU-Meter LED",
                    "WIN95_SLIDER" to "Slider Win95",
                    "PILL_GLOW" to "Pill Glow",
                    "DOTS" to "Puntos",
                    "CLASSIC" to "Clásica",
                    "MINIMAL" to "Minimal"
                ),
                selected = draft.progressBarStyle,
                appColors = appColors,
                onSelect = { draft = draft.copy(progressBarStyle = it, enabled = true) }
            )

            StudioSectionTitle("Botones del Reproductor", appColors)
            StudioChipGroup(
                options = listOf(
                    "ROUNDED" to "Circulares",
                    "VAPOR_CHROME_RING" to "Aro Vapor Neón",
                    "FRUTIGER_AQUA_ORB" to "Orbes Aqua Gel",
                    "LIQUID_GLASS_ORB" to "Orbes Glass",
                    "ARCADE_BEVEL" to "Arcade 3D",
                    "HEX_GLOW" to "Hexágono Neón",
                    "METAL_DECK" to "Teclas Walkman",
                    "WIN95_BEVEL" to "Botones Win95"
                ),
                selected = draft.buttonStyle,
                appColors = appColors,
                onSelect = { draft = draft.copy(buttonStyle = it, enabled = true) }
            )

            StudioSectionTitle("Posición de Barra de Navegación", appColors)
            StudioChipGroup(
                options = listOf(
                    "BOTTOM_FLOATING" to "Abajo Flotante",
                    "BOTTOM_DOCK" to "Dock Inferior",
                    "LEFT_RAIL" to "Riel Lateral",
                    "TOP_TABS" to "Barra Superior"
                ),
                selected = draft.navBarPosition,
                appColors = appColors,
                onSelect = { draft = draft.copy(navBarPosition = it, enabled = true) }
            )

            StudioSectionTitle("Indicador de Navegación", appColors)
            StudioChipGroup(
                options = listOf(
                    "ELASTIC_PILL" to "Píldora",
                    "VAPOR_NEON_PILL" to "Vapor Neón",
                    "FRUTIGER_AQUA_DOCK" to "Dock Aqua",
                    "LIQUID_GLASS_PILL" to "Liquid Glass",
                    "PIXEL_BOX" to "Caja Pixel",
                    "NEON_SLASH" to "Slash Neón",
                    "HARDWARE_LED" to "LED Walkman",
                    "WIN95_TASKBAR" to "Taskbar Win95",
                    "UNDERLINE" to "Línea"
                ),
                selected = draft.navBarIndicator,
                appColors = appColors,
                onSelect = { draft = draft.copy(navBarIndicator = it, enabled = true) }
            )

            StudioSectionTitle("Efecto Ambiental de Fondo", appColors)
            StudioChipGroup(
                options = listOf(
                    "NONE" to "Ninguno",
                    "VAPOR_SUNSET_HORIZON" to "Sol Vaporwave",
                    "FRUTIGER_AERO_AURORA" to "Aurora Frutiger",
                    "LIQUID_GLASS_MESH" to "Malla Liquid Glass",
                    "CRT_SCANLINES" to "Scanlines CRT",
                    "CYBER_GRID" to "Rejilla Cyber",
                    "BRUSHED_METAL" to "Aluminio Walkman",
                    "VAPOR_GRID" to "Horizonte Vapor98"
                ),
                selected = draft.backgroundOverlay,
                appColors = appColors,
                onSelect = { draft = draft.copy(backgroundOverlay = it, enabled = true) }
            )

            // ── 4. Personalización rápida de colores y nombre ──
            StudioSectionTitle("Nombre y Colores", appColors)
            OutlinedTextField(
                value = draft.name,
                onValueChange = { draft = draft.copy(name = it) },
                label = { Text("Nombre de tu tema") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            ColorHexRow("Fondo", draft.backgroundColorHex, listOf("#121024", "#07070D", "#000000", "#121212", "#1A120E", "#F7F8FA"), appColors) {
                draft = draft.copy(backgroundColorHex = it, isDark = it != "#F7F8FA", enabled = true)
            }
            ColorHexRow("Superficie", draft.surfaceColorHex, listOf("#1E1B3A", "#101422", "#101014", "#1A1A1A", "#291D17", "#FFFFFF"), appColors) {
                draft = draft.copy(surfaceColorHex = it, enabled = true)
            }
            ColorHexRow("Acento Principal", draft.accentColorHex, listOf("#38F28B", "#00F0FF", "#1DB954", "#F59E0B", "#C084FC", "#FF4D8D"), appColors) {
                draft = draft.copy(accentColorHex = it, enabled = true)
            }
            ColorHexRow("Acento Secundario", draft.accentSecondaryHex, listOf("#FFD166", "#FCEE0A", "#A855F7", "#38BDF8", "#FB7185"), appColors) {
                draft = draft.copy(accentSecondaryHex = it, enabled = true)
            }

            // ── 5. Aplicar / Compartir .fritotheme / Importar ──
            Button(
                onClick = {
                    val toSave = draft.copy(enabled = true)
                    FritoThemeEngine.applySpec(context, toSave)
                    Toast.makeText(context, "Tema \"${toSave.name}\" aplicado", Toast.LENGTH_SHORT).show()
                },
                colors = ButtonDefaults.buttonColors(containerColor = appColors.accent),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null, tint = textColorForBackground(appColors.accent))
                Spacer(Modifier.width(8.dp))
                Text("Aplicar tema personalizado", color = textColorForBackground(appColors.accent), fontWeight = FontWeight.Bold)
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { importLauncher.launch(arrayOf("*/*")) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, tint = appColors.textPrimary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Importar .fritotheme", color = appColors.textPrimary, fontSize = 12.sp, maxLines = 1)
                }
                OutlinedButton(
                    enabled = !isExporting,
                    onClick = {
                        isExporting = true
                        scope.launch {
                            val ok = FritoThemePackManager.exportAndShareFritoTheme(context, draft, asJsonOnly = false)
                            isExporting = false
                            if (!ok) Toast.makeText(context, "No se pudo exportar el tema", Toast.LENGTH_SHORT).show()
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, tint = appColors.accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Exportar .fritotheme", color = appColors.accent, fontSize = 12.sp, maxLines = 1)
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(
                    onClick = {
                        rawJsonInput = FritoThemeEngine.exportToJson(draft.copy(enabled = true))
                        showRawJsonDialog = true
                    }
                ) {
                    Icon(Icons.Rounded.Upload, contentDescription = null, tint = appColors.textSecondary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Editar / pegar JSON", color = appColors.textSecondary, fontSize = 12.5.sp)
                }
                TextButton(
                    enabled = !isExporting,
                    onClick = {
                        isExporting = true
                        scope.launch {
                            FritoThemePackManager.exportAndShareFritoTheme(context, draft, asJsonOnly = true)
                            isExporting = false
                        }
                    }
                ) {
                    Text("Compartir solo .json", color = appColors.textSecondary, fontSize = 12.5.sp)
                }
            }
        }

    if (showRawJsonDialog) {
        AlertDialog(
            onDismissRequest = { showRawJsonDialog = false },
            title = { Text("Código .fritotheme.json", color = appColors.textPrimary, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = rawJsonInput,
                    onValueChange = { rawJsonInput = it },
                    modifier = Modifier.fillMaxWidth().height(260.dp),
                    textStyle = LocalTextStyle.current.copy(fontSize = 11.5.sp)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        FritoThemeEngine.importFromJson(rawJsonInput)
                            .onSuccess { spec ->
                                val enabledSpec = spec.copy(enabled = true)
                                draft = enabledSpec
                                FritoThemeEngine.applySpec(context, enabledSpec)
                                showRawJsonDialog = false
                                Toast.makeText(context, "JSON aplicado con éxito", Toast.LENGTH_SHORT).show()
                            }
                            .onFailure {
                                Toast.makeText(context, "JSON inválido: ${it.localizedMessage}", Toast.LENGTH_LONG).show()
                            }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = appColors.accent)
                ) {
                    Text("Aplicar JSON", color = textColorForBackground(appColors.accent), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRawJsonDialog = false }) {
                    Text("Cerrar", color = appColors.textSecondary)
                }
            },
            containerColor = appColors.surface,
            shape = RoundedCornerShape(20.dp)
        )
    }
}

@Composable
private fun FeaturedNativeThemeCard(
    preset: FritoThemeSpec,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = FritoThemeEngine.parseHexColor(preset.backgroundColorHex)
    val surface = FritoThemeEngine.parseHexColor(preset.surfaceColorHex)
    val accent = FritoThemeEngine.parseHexColor(preset.accentColorHex)
    val secondary = FritoThemeEngine.parseHexColor(preset.accentSecondaryHex)
    val highlight = FritoThemeEngine.parseHexColor(preset.highlightColorHex)
    val textPrimary = FritoThemeEngine.parseHexColor(preset.textPrimaryHex)
    val font = remember(preset.fontPack) { FritoThemeEngine.resolveFontFamily(preset) }
    val shape = remember(preset.surfaceStyle) {
        when (preset.surfaceStyle) {
            "PIXEL_STEPPED" -> PixelSteppedShape(7f)
            "CHAMFER_CUT_45" -> ChamferCutShape(20f, asymmetric = true)
            "WIN95_BEVEL" -> RoundedCornerShape(0.dp)
            "WALKMAN_METAL" -> RoundedCornerShape(12.dp)
            "LIQUID_GLASS" -> RoundedCornerShape(24.dp)
            "VAPOR_SYNTH" -> RoundedCornerShape(18.dp)
            "FRUTIGER_AQUA_GEL" -> RoundedCornerShape(22.dp)
            else -> RoundedCornerShape(18.dp)
        }
    }
    val cardTitleColor = when {
        preset.isVaporwave -> Color(0xFF0A0A0A)
        preset.isFrutigerAero -> Color(0xFF052C42)
        else -> textPrimary
    }
    val cardSubColor = when {
        preset.isVaporwave -> Color(0xFF333333)
        preset.isFrutigerAero -> Color(0xFF14506B)
        else -> textPrimary.copy(alpha = 0.72f)
    }

    Column(
        modifier = modifier
            .then(
                when {
                    preset.isLiquidGlass -> Modifier.liquidGlassSurface(shape = shape, tintColor = accent, isHighlighted = isSelected)
                    preset.isVaporSunset -> Modifier.vaporSynthSurface(shape = shape, pinkAccent = accent, cyanAccent = secondary, isHighlighted = isSelected)
                    preset.isFrutigerAero -> Modifier.frutigerAeroSurface(shape = shape, accentBlue = accent, accentGreen = secondary, isHighlighted = isSelected)
                    preset.isVaporwave -> Modifier.win95Bevel(pressed = isSelected, fillColor = Color(0xFFC0C0C0))
                    else -> Modifier
                        .clip(shape)
                        .background(bg)
                        .border(
                            width = if (isSelected) 2.5.dp else 1.4.dp,
                            color = if (isSelected) accent else accent.copy(alpha = 0.55f),
                            shape = shape
                        )
                }
            )
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(12.dp).background(accent))
                Box(Modifier.size(12.dp).background(secondary))
                Box(Modifier.size(12.dp).background(highlight))
            }
            if (isSelected) {
                Text("ACTIVO", color = if (preset.isVaporwave) Color(0xFF000080) else accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, fontFamily = font)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .then(
                    when {
                        preset.isVaporwave -> Modifier.background(Brush.horizontalGradient(listOf(Color(0xFF000080), Color(0xFF6D28D9), Color(0xFFFF71CE))))
                        preset.isVaporSunset -> Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Brush.horizontalGradient(listOf(Color(0xFF2B104E), accent, Color(0xFFFF9A56))))
                            .border(1.dp, secondary.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                        preset.isFrutigerAero -> Modifier.frutigerAeroSurface(shape = RoundedCornerShape(12.dp), accentBlue = accent, accentGreen = secondary, glossyTint = true)
                        preset.isLiquidGlass -> Modifier.liquidGlassSurface(shape = RoundedCornerShape(14.dp), tintColor = accent, isHighlighted = false)
                        else -> Modifier.background(surface).border(1.dp, accent.copy(alpha = 0.45f))
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val useWhiteMini = preset.isVaporwave || preset.isVaporSunset || preset.isFrutigerAero
                Box(Modifier.size(22.dp).background((if (useWhiteMini) Color.White else accent).copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = if (useWhiteMini) Color.White else accent, modifier = Modifier.size(14.dp))
                }
                Column {
                    Box(Modifier.width(54.dp).height(5.dp).background(if (useWhiteMini) Color.White else accent))
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.width(38.dp).height(4.dp).background((if (preset.isFrutigerAero) Color.White else secondary).copy(alpha = 0.85f)))
                }
            }
        }
        Text(
            text = preset.name,
            color = cardTitleColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = font,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = preset.description,
            color = cardSubColor,
            fontSize = 10.5.sp,
            lineHeight = 14.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StudioSectionTitle(text: String, appColors: AppColors) {
    Text(
        text = text,
        color = appColors.textPrimary,
        fontSize = 15.5.sp,
        fontWeight = FontWeight.Bold
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StudioChipGroup(
    options: List<Pair<String, String>>,
    selected: String,
    appColors: AppColors,
    onSelect: (String) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { (key, label) ->
            val isSel = selected == key
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (isSel) appColors.accent else appColors.surface)
                    .border(
                        width = 1.dp,
                        color = if (isSel) appColors.accent else appColors.textSecondary.copy(alpha = 0.22f),
                        shape = RoundedCornerShape(14.dp)
                    )
                    .clickable { onSelect(key) }
                    .padding(horizontal = 13.dp, vertical = 8.dp)
            ) {
                Text(
                    text = label,
                    color = if (isSel) textColorForBackground(appColors.accent) else appColors.textPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun ColorHexRow(
    label: String,
    selectedHex: String,
    swatches: List<String>,
    appColors: AppColors,
    onPick: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = appColors.textSecondary, fontSize = 13.sp)
            Text(selectedHex, color = appColors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            swatches.forEach { hex ->
                val color = FritoThemeEngine.parseHexColor(hex)
                val isSel = selectedHex.equals(hex, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(if (isSel) 2.5.dp else 1.dp, if (isSel) Color.White else Color.Gray.copy(alpha = 0.5f), CircleShape)
                        .clickable { onPick(hex) }
                )
            }
        }
    }
}
