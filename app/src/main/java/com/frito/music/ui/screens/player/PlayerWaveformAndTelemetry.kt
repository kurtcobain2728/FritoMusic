package com.frito.music.ui.screens.player

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.frito.music.data.preferences.StreamQualityPreferences
import com.frito.music.ui.theme.AppColors
import com.frito.music.ui.theme.Glassmorphism
import com.frito.music.ui.theme.rememberAppHaptics
import com.frito.music.ui.viewmodels.PlayerViewModel
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}

/**
 * Sección de barra de progreso con Waveform Acústico realista de 62 bandas,
 * oscilador continuo y badges de calidad.
 */
@Composable
internal fun PlayerProgressSection(
    viewModel: PlayerViewModel,
    isPlaying: Boolean,
    showLyrics: Boolean,
    isOnline: Boolean,
    audioPath: String,
    isVideoMode: Boolean,
    appColors: AppColors,
    modifier: Modifier = Modifier
) {
    val progress by viewModel.progress.collectAsState()
    val positionMs by viewModel.positionMs.collectAsState()
    val durationMs by viewModel.durationMs.collectAsState()
    val realFormat by viewModel.realAudioFormat.collectAsState()
    val isDark = appColors.isDark
    val customSpec = com.frito.music.ui.theme.LocalCustomThemeSpec.current
    val effectiveSecondary = when {
        isVideoMode -> Color.White.copy(alpha = 0.78f)
        customSpec.isFrutigerAero -> Color.White.copy(alpha = 0.94f)
        else -> appColors.textSecondary
    }
    val effectiveBadgeTextColor = when {
        isVideoMode -> Color.White.copy(alpha = 0.90f)
        customSpec.isFrutigerAero -> Color(0xFF052C42)
        else -> appColors.textPrimary.copy(alpha = 0.90f)
    }
    var showFormatDialog by remember { mutableStateOf(false) }

    val formatDotColor = when {
        !isOnline -> appColors.accent
        realFormat?.codec == "OPUS" -> Color(0xFF3B82F6)
        realFormat?.codec == "AAC" -> Color(0xFFA855F7)
        else -> Glassmorphism.emeraldAccent
    }

    val formatBadgeText = if (isOnline) {
        val codec = realFormat?.codec ?: "STREAM"
        val bitrate = realFormat?.bitrateKbps?.takeIf { it > 0 }?.let { "$it kbps" } ?: "Auto"
        "$codec • $bitrate"
    } else {
        val ext = realFormat?.codec?.ifBlank { null }
            ?: (if (audioPath.contains(".")) audioPath.substringAfterLast(".").uppercase() else "AUDIO")
        "$ext • LOCAL"
    }

    val effectiveBarAccent = if (customSpec.enabled) appColors.accent else Glassmorphism.emeraldAccent
    val secondaryBarAccent = remember(customSpec.accentSecondaryHex) {
        com.frito.music.ui.theme.FritoThemeEngine.parseHexColor(customSpec.accentSecondaryHex, Color(0xFFFCEE0A))
    }
    val progressStyle = if (customSpec.enabled) customSpec.progressBarStyle else "WAVEFORM"

    val styledFormatBadgeText = if (customSpec.isCyberpunk) {
        formatBadgeText.replace("•", "//").uppercase(Locale.ROOT)
    } else {
        formatBadgeText
    }

    Column(modifier = modifier.fillMaxWidth()) {
        when (progressStyle) {
            "RPG_BLOCKS" -> {
                RpgPixelBlockProgressBar(
                    progress = progress,
                    onProgressChange = { viewModel.seekTo(it) },
                    filledColor = effectiveBarAccent,
                    headColor = secondaryBarAccent
                )
            }
            "DUAL_LASER_WAVE" -> {
                DualLaserWaveformProgress(
                    progress = progress,
                    onProgressChange = { viewModel.seekTo(it) },
                    isPlaying = isPlaying && !showLyrics,
                    leftLaserColor = effectiveBarAccent,
                    rightLaserColor = secondaryBarAccent
                )
            }
            "VU_METER_LED" -> {
                WalkmanVuMeterProgressBar(
                    progress = progress,
                    onProgressChange = { viewModel.seekTo(it) },
                    isPlaying = isPlaying && !showLyrics,
                    amberColor = effectiveBarAccent
                )
            }
            "WIN95_SLIDER" -> {
                Win95ClassicTrackbar(
                    progress = progress,
                    onProgressChange = { viewModel.seekTo(it) },
                    fillAccent = Color(0xFF000080)
                )
            }
            "LIQUID_GOLD_LINE" -> {
                LiquidGlassGoldProgressBar(
                    progress = progress,
                    onProgressChange = { viewModel.seekTo(it) },
                    goldAccent = effectiveBarAccent
                )
            }
            "SYNTHWAVE_SPECTRUM" -> {
                SynthwaveSpectrumProgressBar(
                    progress = progress,
                    onProgressChange = { viewModel.seekTo(it) },
                    isPlaying = isPlaying && !showLyrics,
                    pinkAccent = effectiveBarAccent,
                    cyanAccent = secondaryBarAccent
                )
            }
            "AQUA_DROPLET_SLIDER" -> {
                AquaDropletProgressBar(
                    progress = progress,
                    onProgressChange = { viewModel.seekTo(it) },
                    aquaBlue = effectiveBarAccent,
                    emeraldGreen = secondaryBarAccent
                )
            }
            "CLASSIC" -> {
                var dragValue by remember { mutableStateOf<Float?>(null) }
                Slider(
                    value = (dragValue ?: progress).coerceIn(0f, 1f),
                    onValueChange = { dragValue = it },
                    onValueChangeFinished = {
                        dragValue?.let { viewModel.seekTo(it) }
                        dragValue = null
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = effectiveBarAccent,
                        activeTrackColor = effectiveBarAccent,
                        inactiveTrackColor = appColors.textSecondary.copy(alpha = 0.25f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            "PILL_GLOW" -> {
                CustomInteractiveProgressBar(
                    progress = progress,
                    onProgressChange = { viewModel.seekTo(it) },
                    accentColor = effectiveBarAccent,
                    trackColor = appColors.textSecondary.copy(alpha = 0.22f),
                    mode = "PILL_GLOW"
                )
            }
            "DOTS" -> {
                CustomInteractiveProgressBar(
                    progress = progress,
                    onProgressChange = { viewModel.seekTo(it) },
                    accentColor = effectiveBarAccent,
                    trackColor = appColors.textSecondary.copy(alpha = 0.24f),
                    mode = "DOTS"
                )
            }
            "MINIMAL" -> {
                CustomInteractiveProgressBar(
                    progress = progress,
                    onProgressChange = { viewModel.seekTo(it) },
                    accentColor = effectiveBarAccent,
                    trackColor = appColors.textSecondary.copy(alpha = 0.22f),
                    mode = "MINIMAL"
                )
            }
            else -> {
                WaveformProgress(
                    progress = progress,
                    onProgressChange = { newProgress ->
                        viewModel.seekTo(newProgress)
                    },
                    isPlaying = isPlaying && !showLyrics,
                    appColors = appColors,
                    accentColor = effectiveBarAccent
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Timestamps e indicador central de fidelidad
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatDuration(positionMs),
                color = effectiveSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )

            // Badge central interactivo de calidad de audio
            val badgeShape = remember(customSpec.enabled, customSpec.surfaceStyle) {
                when {
                    customSpec.isCyberpunk -> com.frito.music.ui.theme.ChamferCutShape(cutPx = 12f)
                    customSpec.isPixelArt -> com.frito.music.ui.theme.PixelSteppedShape(stepPx = 4f)
                    customSpec.isFrutigerAero -> RoundedCornerShape(14.dp)
                    else -> RoundedCornerShape(6.dp)
                }
            }
            Box(
                modifier = Modifier
                    .clip(badgeShape)
                    .background(
                        when {
                            customSpec.isCyberpunk -> effectiveBarAccent.copy(alpha = 0.10f)
                            customSpec.isPixelArt -> Color(0xFF1E1B3A)
                            customSpec.isVaporSunset -> Color(0xBB240F42)
                            customSpec.isFrutigerAero -> Color.White.copy(alpha = 0.78f)
                            isDark || isVideoMode -> Color.White.copy(alpha = 0.08f)
                            else -> Color.Black.copy(alpha = 0.05f)
                        }
                    )
                    .then(
                        when {
                            customSpec.isCyberpunk -> Modifier.border(1.dp, effectiveBarAccent.copy(alpha = 0.65f), badgeShape)
                            customSpec.isPixelArt -> Modifier.border(1.5.dp, effectiveBarAccent.copy(alpha = 0.7f), badgeShape)
                            customSpec.isVaporSunset -> Modifier.border(1.dp, secondaryBarAccent.copy(alpha = 0.65f), badgeShape)
                            customSpec.isFrutigerAero -> Modifier.border(1.2.dp, Color.White.copy(alpha = 0.95f), badgeShape)
                            else -> Modifier
                        }
                    )
                    .clickable { showFormatDialog = true }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(if (customSpec.isPixelArt) RoundedCornerShape(0.dp) else CircleShape)
                            .background(if (customSpec.enabled) effectiveBarAccent else formatDotColor)
                    )
                    Text(
                        text = styledFormatBadgeText,
                        color = if (customSpec.isCyberpunk) effectiveBarAccent else effectiveBadgeTextColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Text(
                text = formatDuration(durationMs),
                color = effectiveSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }

    if (showFormatDialog) {
        val context = LocalContext.current
        val summaryPref = StreamQualityPreferences.getSummaryText(context)
        val format = realFormat

        AlertDialog(
            onDismissRequest = { showFormatDialog = false },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(formatDotColor)
                    )
                    Text(
                        text = "Estadísticas de Audio",
                        color = appColors.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Información técnica en tiempo real provista por el motor de reproducción ExoPlayer:",
                        color = appColors.textSecondary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )

                    HorizontalDivider(color = appColors.textSecondary.copy(alpha = 0.2f))

                    AudioTelemetryRow("Códec", format?.codec ?: (if (isOnline) "Auto / Cargando" else "Local"), appColors)
                    AudioTelemetryRow("Contenedor", format?.container ?: (if (isOnline) "WebM / M4A" else "Archivo"), appColors)
                    AudioTelemetryRow("Tasa de bits real", if ((format?.bitrateKbps ?: 0) > 0) "${format?.bitrateKbps} kbps" else "Calculando...", appColors)
                    AudioTelemetryRow("Muestreo", if ((format?.sampleRateHz ?: 0) > 0) "${format?.sampleRateHz} Hz" else "44,100 / 48,000 Hz", appColors)
                    val channelLabel = when (val ch = format?.channelCount ?: 0) {
                        1 -> "1 (Mono)"
                        2 -> "2 (Estéreo)"
                        in 3..Int.MAX_VALUE -> "$ch canales"
                        else -> "Estéreo"
                    }
                    AudioTelemetryRow("Canales", channelLabel, appColors)
                    if (isOnline && format?.itag != null) {
                        AudioTelemetryRow("ITAG YouTube", "#${format.itag}", appColors)
                    }
                    AudioTelemetryRow("Fuente", format?.sourceDescription ?: (if (isOnline) "YouTube Stream" else "Dispositivo local"), appColors)
                    AudioTelemetryRow("Ajuste activo", summaryPref, appColors)
                }
            },
            confirmButton = {
                if (isOnline) {
                    TextButton(
                        onClick = {
                            viewModel.reloadCurrentStreamQuality()
                            showFormatDialog = false
                        }
                    ) {
                        Text("Recargar Stream", color = Glassmorphism.emeraldAccent, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showFormatDialog = false }) {
                    Text("Cerrar", color = appColors.textSecondary)
                }
            },
            containerColor = appColors.surface,
            shape = RoundedCornerShape(20.dp)
        )
    }
}

@Composable
private fun AudioTelemetryRow(
    label: String,
    value: String,
    appColors: AppColors
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = appColors.textSecondary,
            fontSize = 13.sp
        )
        Text(
            text = value,
            color = appColors.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/**
 * Espectrograma acústico realista de 62 bandas (bajos, medios y agudos)
 * con oscilador analógico continuo activo solo durante reproducción.
 */
@Composable
fun WaveformProgress(
    progress: Float,
    onProgressChange: (Float) -> Unit,
    isPlaying: Boolean,
    appColors: AppColors,
    modifier: Modifier = Modifier,
    accentColor: Color = Glassmorphism.emeraldAccent
) {
    val numBars = 62
    val haptics = rememberAppHaptics()

    val baseHeights = remember {
        val random = java.util.Random(84)
        List(numBars) { i ->
            val norm = i.toFloat() / (numBars - 1)
            val envelope = when {
                norm < 0.25f -> 0.55f + 0.40f * sin(norm / 0.25f * (PI / 2)).toFloat()
                norm < 0.75f -> {
                    val midNorm = (norm - 0.25f) / 0.50f
                    0.45f + 0.45f * sin(midNorm * PI).toFloat()
                }
                else -> {
                    val highNorm = (norm - 0.75f) / 0.25f
                    0.35f + 0.30f * (1.0f - highNorm)
                }
            }
            val variance = (random.nextDouble().toFloat() - 0.5f) * 0.38f
            (envelope + variance).coerceIn(0.22f, 0.96f)
        }
    }

    var dragProgress by remember { mutableStateOf<Float?>(null) }
    val displayProgress = dragProgress ?: progress

    // Solo mantener la transición infinita activa mientras está reproduciendo para evitar trabajo de 60fps en pausa
    val phase: Float = if (isPlaying) {
        val infiniteTransition = rememberInfiniteTransition(label = "waveformOscillator")
        val animatedPhase by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(2200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "phase"
        )
        animatedPhase
    } else {
        0f
    }

    val animationMultiplier by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = tween(600, easing = FastOutSlowInEasing),
        label = "multiplier"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        haptics.tick()
                        dragProgress = (offset.x / size.width).coerceIn(0f, 1f)
                    },
                    onHorizontalDrag = { change, _ ->
                        val newP = (change.position.x / size.width).coerceIn(0f, 1f)
                        if (abs(newP - (dragProgress ?: 0f)) > 0.05f) {
                            haptics.tick()
                        }
                        dragProgress = newP
                    },
                    onDragEnd = {
                        dragProgress?.let {
                            haptics.light()
                            onProgressChange(it)
                        }
                        dragProgress = null
                    },
                    onDragCancel = {
                        dragProgress = null
                    }
                )
            }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    haptics.light()
                    onProgressChange((offset.x / size.width).coerceIn(0f, 1f))
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val width = size.width
            val height = size.height
            val gap = 2.dp.toPx()
            val totalGaps = (numBars - 1) * gap
            val actualBarWidth = ((width - totalGaps) / numBars).coerceAtLeast(1.5f)

            for (i in 0 until numBars) {
                val x = i * (actualBarWidth + gap)
                val barProgress = i.toFloat() / numBars
                val isPlayed = barProgress <= displayProgress

                val waveEffect = if (animationMultiplier > 0.001f) {
                    sin(phase.toDouble() + i * 0.35).toFloat() * 0.35f
                } else {
                    0f
                }
                val finalMultiplier = 1f + (waveEffect * animationMultiplier)
                val barHeight = (height * baseHeights[i] * finalMultiplier).coerceIn(height * 0.12f, height * 0.95f)

                val yOffset = (height - barHeight) / 2
                val color = if (isPlayed) accentColor else appColors.textSecondary.copy(alpha = 0.28f)

                drawLine(
                    color = color,
                    start = Offset(x + actualBarWidth / 2, yOffset),
                    end = Offset(x + actualBarWidth / 2, yOffset + barHeight),
                    strokeWidth = actualBarWidth,
                    cap = StrokeCap.Round
                )
            }

            // Indicador de aguja / cabezal de reproducción
            val thumbX = displayProgress * width
            drawCircle(
                color = Color.White,
                radius = 6.dp.toPx(),
                center = Offset(thumbX, height / 2)
            )
            drawCircle(
                color = accentColor,
                radius = 3.dp.toPx(),
                center = Offset(thumbX, height / 2)
            )
        }
    }
}

@Composable
private fun CustomInteractiveProgressBar(
    progress: Float,
    onProgressChange: (Float) -> Unit,
    accentColor: Color,
    trackColor: Color,
    mode: String,
    modifier: Modifier = Modifier
) {
    val haptics = rememberAppHaptics()
    var dragProgress by remember { mutableStateOf<Float?>(null) }
    val displayProgress = (dragProgress ?: progress).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        haptics.tick()
                        dragProgress = (offset.x / size.width).coerceIn(0f, 1f)
                    },
                    onHorizontalDrag = { change, _ ->
                        dragProgress = (change.position.x / size.width).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        dragProgress?.let {
                            haptics.light()
                            onProgressChange(it)
                        }
                        dragProgress = null
                    },
                    onDragCancel = { dragProgress = null }
                )
            }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    haptics.light()
                    onProgressChange((offset.x / size.width).coerceIn(0f, 1f))
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val cy = size.height / 2f
            val thumbX = displayProgress * w

            when (mode) {
                "PILL_GLOW" -> {
                    val stroke = 9.dp.toPx()
                    drawLine(
                        color = trackColor,
                        start = Offset(stroke / 2f, cy),
                        end = Offset(w - stroke / 2f, cy),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                    if (thumbX > stroke / 2f) {
                        drawLine(
                            color = accentColor.copy(alpha = 0.30f),
                            start = Offset(stroke / 2f, cy),
                            end = Offset(thumbX.coerceAtLeast(stroke / 2f), cy),
                            strokeWidth = stroke + 8.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = accentColor,
                            start = Offset(stroke / 2f, cy),
                            end = Offset(thumbX.coerceAtLeast(stroke / 2f), cy),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round
                        )
                    }
                    drawCircle(color = Color.White, radius = 8.dp.toPx(), center = Offset(thumbX, cy))
                    drawCircle(color = accentColor, radius = 4.5.dp.toPx(), center = Offset(thumbX, cy))
                }
                "DOTS" -> {
                    val count = 34
                    val step = w / (count - 1).coerceAtLeast(1)
                    for (i in 0 until count) {
                        val x = i * step
                        val dotProg = i.toFloat() / (count - 1).coerceAtLeast(1)
                        val played = dotProg <= displayProgress
                        val nearThumb = abs(dotProg - displayProgress) < 0.03f
                        drawCircle(
                            color = if (played) accentColor else trackColor,
                            radius = if (nearThumb) 5.5.dp.toPx() else if (played) 3.6.dp.toPx() else 2.6.dp.toPx(),
                            center = Offset(x, cy)
                        )
                    }
                }
                else -> { // MINIMAL
                    val stroke = 3.5.dp.toPx()
                    drawLine(
                        color = trackColor,
                        start = Offset(0f, cy),
                        end = Offset(w, cy),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = accentColor,
                        start = Offset(0f, cy),
                        end = Offset(thumbX, cy),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                    drawCircle(color = accentColor, radius = 5.dp.toPx(), center = Offset(thumbX, cy))
                }
            }
        }
    }
}

/**
 * Barra de progreso retro 16-Bit estilo barra HP/MP de RPG:
 * marco oscuro pixelado + 22 bloques discretos (verde esmeralda reproducido, dorado cabezal,
 * ámbar oscuro restante). Fiel al mockup Pixel Art 16-Bit.
 */
@Composable
private fun RpgPixelBlockProgressBar(
    progress: Float,
    onProgressChange: (Float) -> Unit,
    filledColor: Color,
    headColor: Color,
    modifier: Modifier = Modifier
) {
    val haptics = rememberAppHaptics()
    var dragProgress by remember { mutableStateOf<Float?>(null) }
    val displayProgress = (dragProgress ?: progress).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        haptics.tick()
                        dragProgress = (offset.x / size.width).coerceIn(0f, 1f)
                    },
                    onHorizontalDrag = { change, _ ->
                        dragProgress = (change.position.x / size.width).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        dragProgress?.let {
                            haptics.light()
                            onProgressChange(it)
                        }
                        dragProgress = null
                    },
                    onDragCancel = { dragProgress = null }
                )
            }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    haptics.light()
                    onProgressChange((offset.x / size.width).coerceIn(0f, 1f))
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val barTop = (h - 20.dp.toPx()) / 2f
            val barH = 20.dp.toPx()

            // Marco pixelado exterior
            drawRect(color = Color(0xFF0A0816), topLeft = Offset(0f, barTop), size = Size(w, barH))
            drawRect(
                color = Color(0xFF8C90A8),
                topLeft = Offset(0f, barTop),
                size = Size(w, barH),
                style = Stroke(width = 2.dp.toPx())
            )

            val pad = 4.dp.toPx()
            val innerW = (w - pad * 2f).coerceAtLeast(1f)
            val innerH = (barH - pad * 2f).coerceAtLeast(2f)
            val segments = 22
            val gap = 2.5.dp.toPx()
            val segW = ((innerW - gap * (segments - 1)) / segments).coerceAtLeast(2f)
            val activeIndex = ((displayProgress * segments).toInt()).coerceIn(0, segments)

            for (i in 0 until segments) {
                val x = pad + i * (segW + gap)
                val segColor = when {
                    i < activeIndex - 1 -> filledColor
                    i == activeIndex - 1 && activeIndex > 0 -> headColor
                    else -> Color(0xFF543C22)
                }
                drawRect(
                    color = segColor,
                    topLeft = Offset(x, barTop + pad),
                    size = Size(segW, innerH)
                )
                // Brillo pixel superior en los bloques activos
                if (i < activeIndex) {
                    drawRect(
                        color = Color.White.copy(alpha = 0.32f),
                        topLeft = Offset(x, barTop + pad),
                        size = Size(segW, innerH * 0.28f)
                    )
                }
            }
        }
    }
}

/**
 * Barra de progreso Cyberpunk HUD: onda láser simétrica bicolor (Cyan #00F0FF reproducido
 * → Amarillo Neón #FCEE0A restante) con resplandor luminoso y cabezal táctico.
 */
@Composable
private fun DualLaserWaveformProgress(
    progress: Float,
    onProgressChange: (Float) -> Unit,
    isPlaying: Boolean,
    leftLaserColor: Color,
    rightLaserColor: Color,
    modifier: Modifier = Modifier
) {
    val numBars = 58
    val haptics = rememberAppHaptics()

    val baseHeights = remember {
        val random = java.util.Random(2077)
        List(numBars) { i ->
            val norm = i.toFloat() / (numBars - 1)
            val pulse = abs(sin(norm * PI * 3.0).toFloat()) * 0.65f + 0.20f
            val jitter = (random.nextDouble().toFloat() - 0.5f) * 0.30f
            (pulse + jitter).coerceIn(0.14f, 0.96f)
        }
    }

    var dragProgress by remember { mutableStateOf<Float?>(null) }
    val displayProgress = (dragProgress ?: progress).coerceIn(0f, 1f)

    val phase: Float = if (isPlaying) {
        val infiniteTransition = rememberInfiniteTransition(label = "cyberLaserOsc")
        val anim by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(1700, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "cyberPhase"
        )
        anim
    } else 0f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        haptics.tick()
                        dragProgress = (offset.x / size.width).coerceIn(0f, 1f)
                    },
                    onHorizontalDrag = { change, _ ->
                        dragProgress = (change.position.x / size.width).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        dragProgress?.let {
                            haptics.light()
                            onProgressChange(it)
                        }
                        dragProgress = null
                    },
                    onDragCancel = { dragProgress = null }
                )
            }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    haptics.light()
                    onProgressChange((offset.x / size.width).coerceIn(0f, 1f))
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cy = h / 2f
            val thumbX = displayProgress * w

            // Línea láser central continua (Cyan izquierda, Amarillo derecha)
            drawLine(
                color = leftLaserColor.copy(alpha = 0.35f),
                start = Offset(0f, cy),
                end = Offset(thumbX, cy),
                strokeWidth = 5.dp.toPx()
            )
            drawLine(
                color = rightLaserColor.copy(alpha = 0.28f),
                start = Offset(thumbX, cy),
                end = Offset(w, cy),
                strokeWidth = 4.dp.toPx()
            )

            val step = w / numBars.toFloat()
            val barW = (step * 0.56f).coerceAtLeast(2f)

            for (i in 0 until numBars) {
                val x = i * step + step / 2f
                val barProgress = i.toFloat() / numBars
                val isPlayed = barProgress <= displayProgress
                val osc = if (isPlaying) 1f + sin(phase.toDouble() + i * 0.42).toFloat() * 0.25f else 1f
                val halfBar = ((h * 0.44f) * baseHeights[i] * osc).coerceIn(2.dp.toPx(), h * 0.46f)
                val col = if (isPlayed) leftLaserColor else rightLaserColor.copy(alpha = 0.85f)

                // Halo neón exterior
                drawLine(
                    color = col.copy(alpha = 0.24f),
                    start = Offset(x, cy - halfBar),
                    end = Offset(x, cy + halfBar),
                    strokeWidth = barW + 3.dp.toPx(),
                    cap = StrokeCap.Butt
                )
                // Núcleo láser nítido
                drawLine(
                    color = col,
                    start = Offset(x, cy - halfBar),
                    end = Offset(x, cy + halfBar),
                    strokeWidth = barW,
                    cap = StrokeCap.Butt
                )
            }

            // Cabezal táctico luminoso
            drawLine(
                color = Color.White,
                start = Offset(thumbX, 4.dp.toPx()),
                end = Offset(thumbX, h - 4.dp.toPx()),
                strokeWidth = 2.5.dp.toPx()
            )
            drawCircle(color = leftLaserColor.copy(alpha = 0.45f), radius = 9.dp.toPx(), center = Offset(thumbX, cy))
            drawCircle(color = Color.White, radius = 4.dp.toPx(), center = Offset(thumbX, cy))
        }
    }
}

/**
 * Barra VU-Meter LED analógica para Walkman 80s:
 * 24 barras LED dentro de visor negro (verde → ámbar → rojo pico) pulsando al ritmo.
 */
@Composable
private fun WalkmanVuMeterProgressBar(
    progress: Float,
    onProgressChange: (Float) -> Unit,
    isPlaying: Boolean,
    amberColor: Color,
    modifier: Modifier = Modifier
) {
    val haptics = rememberAppHaptics()
    var dragProgress by remember { mutableStateOf<Float?>(null) }
    val displayProgress = (dragProgress ?: progress).coerceIn(0f, 1f)

    val phase: Float = if (isPlaying) {
        val infinite = rememberInfiniteTransition(label = "vuLed")
        val anim by infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart),
            label = "vuPhase"
        )
        anim
    } else 0f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF0B0908))
            .border(1.2.dp, Color(0xFF3E3730), RoundedCornerShape(8.dp))
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { haptics.tick(); dragProgress = (it.x / size.width).coerceIn(0f, 1f) },
                    onHorizontalDrag = { change, _ -> dragProgress = (change.position.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = { dragProgress?.let { haptics.light(); onProgressChange(it) }; dragProgress = null },
                    onDragCancel = { dragProgress = null }
                )
            }
            .pointerInput(Unit) {
                detectTapGestures { haptics.light(); onProgressChange((it.x / size.width).coerceIn(0f, 1f)) }
            }
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val segments = 24
            val gap = 3.dp.toPx()
            val barW = ((size.width - gap * (segments - 1)) / segments).coerceAtLeast(2f)
            val activeCount = (displayProgress * segments).toInt().coerceIn(0, segments)
            for (i in 0 until segments) {
                val x = i * (barW + gap)
                val lit = i < activeCount
                val baseColor = when {
                    i < 14 -> Color(0xFF38F28B)
                    i < 20 -> amberColor
                    else -> Color(0xFFFF3B30)
                }
                val pulse = if (isPlaying && lit) {
                    (0.55f + 0.45f * abs(sin(phase.toDouble() + i * 0.48).toFloat())).coerceIn(0.45f, 1f)
                } else if (lit) 0.85f else 0.28f
                val barH = size.height * pulse
                drawRoundRect(
                    color = if (lit) baseColor else baseColor.copy(alpha = 0.22f),
                    topLeft = Offset(x, size.height - barH),
                    size = Size(barW, barH),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())
                )
            }
        }
    }
}

/**
 * Barra de progreso clásica 3D Windows 95 / Vaporwave 98:
 * canal hundido gris oscuro + relleno azul/vaporwave + deslizador biselado 3D clásico.
 */
@Composable
private fun Win95ClassicTrackbar(
    progress: Float,
    onProgressChange: (Float) -> Unit,
    fillAccent: Color,
    modifier: Modifier = Modifier
) {
    val haptics = rememberAppHaptics()
    var dragProgress by remember { mutableStateOf<Float?>(null) }
    val displayProgress = (dragProgress ?: progress).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { haptics.tick(); dragProgress = (it.x / size.width).coerceIn(0f, 1f) },
                    onHorizontalDrag = { change, _ -> dragProgress = (change.position.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = { dragProgress?.let { haptics.light(); onProgressChange(it) }; dragProgress = null },
                    onDragCancel = { dragProgress = null }
                )
            }
            .pointerInput(Unit) {
                detectTapGestures { haptics.light(); onProgressChange((it.x / size.width).coerceIn(0f, 1f)) }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cy = size.height / 2f
            val trackH = 10.dp.toPx()
            val trackTop = cy - trackH / 2f

            // Canal hundido Win95
            drawRect(color = Color(0xFF808080), topLeft = Offset(0f, trackTop), size = Size(size.width, trackH))
            drawLine(Color(0xFF404040), Offset(0f, trackTop), Offset(size.width, trackTop), 2.dp.toPx())
            drawLine(Color(0xFFFFFFFF), Offset(0f, trackTop + trackH), Offset(size.width, trackTop + trackH), 2.dp.toPx())

            // Progreso azul clásico / vaporwave
            val fillW = (displayProgress * size.width).coerceIn(0f, size.width)
            drawRect(color = fillAccent, topLeft = Offset(2f, trackTop + 2f), size = Size((fillW - 2f).coerceAtLeast(0f), trackH - 4f))

            // Thumb rectangular 3D biselado clásico
            val thumbW = 14.dp.toPx()
            val thumbH = 24.dp.toPx()
            val tx = (fillW - thumbW / 2f).coerceIn(0f, size.width - thumbW)
            val ty = cy - thumbH / 2f
            drawRect(color = Color(0xFFC0C0C0), topLeft = Offset(tx, ty), size = Size(thumbW, thumbH))
            drawLine(Color.White, Offset(tx, ty), Offset(tx + thumbW, ty), 2.dp.toPx())
            drawLine(Color.White, Offset(tx, ty), Offset(tx, ty + thumbH), 2.dp.toPx())
            drawLine(Color(0xFF404040), Offset(tx, ty + thumbH), Offset(tx + thumbW, ty + thumbH), 2.dp.toPx())
            drawLine(Color(0xFF404040), Offset(tx + thumbW, ty), Offset(tx + thumbW, ty + thumbH), 2.dp.toPx())
        }
    }
}

/**
 * Barra de progreso Liquid Glass Hi-Fi:
 * tubo de cristal translúcido con líquido dorado luminoso y gota de cristal refractiva.
 */
@Composable
private fun LiquidGlassGoldProgressBar(
    progress: Float,
    onProgressChange: (Float) -> Unit,
    goldAccent: Color,
    modifier: Modifier = Modifier
) {
    val haptics = rememberAppHaptics()
    var dragProgress by remember { mutableStateOf<Float?>(null) }
    val displayProgress = (dragProgress ?: progress).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { haptics.tick(); dragProgress = (it.x / size.width).coerceIn(0f, 1f) },
                    onHorizontalDrag = { change, _ -> dragProgress = (change.position.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = { dragProgress?.let { haptics.light(); onProgressChange(it) }; dragProgress = null },
                    onDragCancel = { dragProgress = null }
                )
            }
            .pointerInput(Unit) {
                detectTapGestures { haptics.light(); onProgressChange((it.x / size.width).coerceIn(0f, 1f)) }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val cy = size.height / 2f
            val trackH = 7.dp.toPx()
            val top = cy - trackH / 2f
            val r = androidx.compose.ui.geometry.CornerRadius(trackH / 2f)
            val thumbX = (displayProgress * w).coerceIn(8.dp.toPx(), w - 8.dp.toPx())

            // Tubo de vidrio translúcido
            drawRoundRect(
                color = Color.White.copy(alpha = 0.14f),
                topLeft = Offset(0f, top),
                size = Size(w, trackH),
                cornerRadius = r
            )
            drawRoundRect(
                color = Color.White.copy(alpha = 0.32f),
                topLeft = Offset(0f, top),
                size = Size(w, trackH),
                cornerRadius = r,
                style = Stroke(1.dp.toPx())
            )
            // Halo + relleno líquido dorado brillante
            if (thumbX > 2f) {
                drawRoundRect(
                    color = goldAccent.copy(alpha = 0.28f),
                    topLeft = Offset(0f, top - 2.dp.toPx()),
                    size = Size(thumbX, trackH + 4.dp.toPx()),
                    cornerRadius = r
                )
                drawRoundRect(
                    brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                        listOf(goldAccent.copy(alpha = 0.78f), Color(0xFFFFF1C7))
                    ),
                    topLeft = Offset(0f, top),
                    size = Size(thumbX, trackH),
                    cornerRadius = r
                )
            }
            // Gota de cristal líquido con reflejo especular
            drawCircle(color = goldAccent.copy(alpha = 0.35f), radius = 12.dp.toPx(), center = Offset(thumbX, cy))
            drawCircle(color = Color.White.copy(alpha = 0.90f), radius = 7.5.dp.toPx(), center = Offset(thumbX, cy))
            drawCircle(color = goldAccent, radius = 4.2.dp.toPx(), center = Offset(thumbX, cy))
            drawCircle(color = Color.White, radius = 2.dp.toPx(), center = Offset(thumbX - 2.dp.toPx(), cy - 2.dp.toPx()))
        }
    }
}

/**
 * Barra de progreso Vaporwave Sunset:
 * ecualizador espectral synthwave de 48 barras con degradado neón fucsia → violeta → cian eléctrico
 * y cabezal luminoso retro (fiel al mockup Vaporwave Sunset).
 */
@Composable
private fun SynthwaveSpectrumProgressBar(
    progress: Float,
    onProgressChange: (Float) -> Unit,
    isPlaying: Boolean,
    pinkAccent: Color,
    cyanAccent: Color,
    modifier: Modifier = Modifier
) {
    val numBars = 48
    val haptics = rememberAppHaptics()

    val baseHeights = remember {
        val random = java.util.Random(1989)
        List(numBars) { i ->
            val norm = i.toFloat() / (numBars - 1)
            val arch = 0.34f + 0.56f * abs(sin(norm * PI * 2.2 + 0.4).toFloat())
            val jitter = (random.nextDouble().toFloat() - 0.5f) * 0.28f
            (arch + jitter).coerceIn(0.18f, 0.96f)
        }
    }

    var dragProgress by remember { mutableStateOf<Float?>(null) }
    val displayProgress = (dragProgress ?: progress).coerceIn(0f, 1f)

    val phase: Float = if (isPlaying) {
        val infinite = rememberInfiniteTransition(label = "synthwaveSpectrum")
        val anim by infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(1850, easing = LinearEasing), RepeatMode.Restart),
            label = "synthPhase"
        )
        anim
    } else 0f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { haptics.tick(); dragProgress = (it.x / size.width).coerceIn(0f, 1f) },
                    onHorizontalDrag = { change, _ -> dragProgress = (change.position.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = { dragProgress?.let { haptics.light(); onProgressChange(it) }; dragProgress = null },
                    onDragCancel = { dragProgress = null }
                )
            }
            .pointerInput(Unit) {
                detectTapGestures { haptics.light(); onProgressChange((it.x / size.width).coerceIn(0f, 1f)) }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val baseY = h - 7.dp.toPx()
            val maxBarH = h - 12.dp.toPx()
            val thumbX = (displayProgress * w).coerceIn(6.dp.toPx(), w - 6.dp.toPx())

            val step = w / numBars.toFloat()
            val barW = (step * 0.60f).coerceAtLeast(2f)

            for (i in 0 until numBars) {
                val x = i * step + step / 2f
                val t = i.toFloat() / (numBars - 1)
                val played = t <= displayProgress
                val osc = if (isPlaying) 1f + sin(phase.toDouble() + i * 0.36).toFloat() * 0.22f else 1f
                val barH = (maxBarH * baseHeights[i] * osc).coerceIn(4.dp.toPx(), maxBarH)

                val spectrumColor = androidx.compose.ui.graphics.lerp(pinkAccent, cyanAccent, t)
                val barColor = if (played) spectrumColor else spectrumColor.copy(alpha = 0.36f)

                if (played) {
                    drawLine(
                        color = spectrumColor.copy(alpha = 0.28f),
                        start = Offset(x, baseY),
                        end = Offset(x, baseY - barH),
                        strokeWidth = barW + 2.5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
                drawLine(
                    color = barColor,
                    start = Offset(x, baseY),
                    end = Offset(x, baseY - barH),
                    strokeWidth = barW,
                    cap = StrokeCap.Round
                )
            }

            // Línea horizontal base degradada fucsia → cian
            drawLine(
                brush = androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(pinkAccent, cyanAccent)),
                start = Offset(0f, baseY + 1.dp.toPx()),
                end = Offset(w, baseY + 1.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Cabezal luminoso circular sobre la línea base
            drawCircle(color = pinkAccent.copy(alpha = 0.45f), radius = 9.dp.toPx(), center = Offset(thumbX, baseY + 1.dp.toPx()))
            drawCircle(color = Color.White, radius = 5.dp.toPx(), center = Offset(thumbX, baseY + 1.dp.toPx()))
            drawCircle(color = pinkAccent, radius = 2.4.dp.toPx(), center = Offset(thumbX, baseY + 1.dp.toPx()))
        }
    }
}

/**
 * Barra de progreso Frutiger Aero:
 * cápsula de cristal llena de agua turquesa-esmeralda brillante con brillo especular superior
 * y deslizador con forma de GOTA DE AGUA 3D cristalina (fiel al mockup Frutiger Aero).
 */
@Composable
private fun AquaDropletProgressBar(
    progress: Float,
    onProgressChange: (Float) -> Unit,
    aquaBlue: Color,
    emeraldGreen: Color,
    modifier: Modifier = Modifier
) {
    val haptics = rememberAppHaptics()
    var dragProgress by remember { mutableStateOf<Float?>(null) }
    val displayProgress = (dragProgress ?: progress).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { haptics.tick(); dragProgress = (it.x / size.width).coerceIn(0f, 1f) },
                    onHorizontalDrag = { change, _ -> dragProgress = (change.position.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = { dragProgress?.let { haptics.light(); onProgressChange(it) }; dragProgress = null },
                    onDragCancel = { dragProgress = null }
                )
            }
            .pointerInput(Unit) {
                detectTapGestures { haptics.light(); onProgressChange((it.x / size.width).coerceIn(0f, 1f)) }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val cy = size.height / 2f + 2.dp.toPx()
            val trackH = 14.dp.toPx()
            val top = cy - trackH / 2f
            val r = androidx.compose.ui.geometry.CornerRadius(trackH / 2f)
            val thumbX = (displayProgress * w).coerceIn(12.dp.toPx(), w - 12.dp.toPx())

            // Sombra suave bajo la cápsula de vidrio
            drawRoundRect(
                color = Color(0xFF044668).copy(alpha = 0.24f),
                topLeft = Offset(0f, top + 2.dp.toPx()),
                size = Size(w, trackH),
                cornerRadius = r
            )
            // Tubo de vidrio translúcido relleno de aire/agua clara
            drawRoundRect(
                brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.62f), Color(0xFFBEEFFF).copy(alpha = 0.42f))
                ),
                topLeft = Offset(0f, top),
                size = Size(w, trackH),
                cornerRadius = r
            )
            // Agua brillante turquesa → verde aqua en la zona reproducida
            if (thumbX > 2f) {
                drawRoundRect(
                    brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                        listOf(Color(0xFF3BF0FF), aquaBlue, emeraldGreen)
                    ),
                    topLeft = Offset(1.dp.toPx(), top + 1.dp.toPx()),
                    size = Size((thumbX - 1.dp.toPx()).coerceAtLeast(2f), trackH - 2.dp.toPx()),
                    cornerRadius = r
                )
            }
            // Franja blanca brillante de cristal a lo largo de la mitad superior de toda la cápsula
            drawRoundRect(
                brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.78f), Color.White.copy(alpha = 0.08f))
                ),
                topLeft = Offset(3.dp.toPx(), top + 1.5.dp.toPx()),
                size = Size((w - 6.dp.toPx()).coerceAtLeast(0f), trackH * 0.46f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(trackH * 0.23f)
            )
            // Borde exterior blanco cristalino
            drawRoundRect(
                color = Color.White.copy(alpha = 0.92f),
                topLeft = Offset(0f, top),
                size = Size(w, trackH),
                cornerRadius = r,
                style = Stroke(width = 1.4.dp.toPx())
            )

            // Gota de agua 3D translúcida (Thumb estilo Frutiger Aero)
            val dropR = 11.dp.toPx()
            val dropTopY = cy - dropR * 1.45f
            val dropPath = androidx.compose.ui.graphics.Path().apply {
                moveTo(thumbX, dropTopY)
                cubicTo(
                    thumbX + dropR * 0.85f, cy - dropR * 0.45f,
                    thumbX + dropR * 1.15f, cy + dropR * 0.45f,
                    thumbX, cy + dropR * 0.95f
                )
                cubicTo(
                    thumbX - dropR * 1.15f, cy + dropR * 0.45f,
                    thumbX - dropR * 0.85f, cy - dropR * 0.45f,
                    thumbX, dropTopY
                )
                close()
            }
            // Sombra sutil de la gota
            drawCircle(
                color = Color(0xFF044668).copy(alpha = 0.30f),
                radius = dropR * 0.85f,
                center = Offset(thumbX, cy + 3.dp.toPx())
            )
            // Cuerpo acuoso cristalino de la gota
            drawPath(
                path = dropPath,
                brush = androidx.compose.ui.graphics.Brush.radialGradient(
                    0.0f to Color.White.copy(alpha = 0.92f),
                    0.55f to Color(0xFF9DF2FF).copy(alpha = 0.86f),
                    1.0f to Color(0xFF0098E5).copy(alpha = 0.90f),
                    center = Offset(thumbX - dropR * 0.22f, cy - dropR * 0.15f),
                    radius = dropR * 1.4f
                )
            )
            // Contorno de luz de la gota
            drawPath(
                path = dropPath,
                color = Color.White.copy(alpha = 0.96f),
                style = Stroke(width = 1.5.dp.toPx())
            )
            // Destello blanco nítido arriba-izquierda + brillo cáustico inferior
            drawCircle(
                color = Color.White,
                radius = 3.2.dp.toPx(),
                center = Offset(thumbX - dropR * 0.30f, cy - dropR * 0.18f)
            )
            drawCircle(
                color = Color(0xFFA7FFEB).copy(alpha = 0.72f),
                radius = 2.8.dp.toPx(),
                center = Offset(thumbX + dropR * 0.20f, cy + dropR * 0.42f)
            )
        }
    }
}
