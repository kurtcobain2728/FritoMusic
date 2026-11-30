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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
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
    val effectiveSecondary = if (isVideoMode) Color.White.copy(alpha = 0.78f) else appColors.textSecondary
    val effectiveBadgeTextColor = if (isVideoMode) Color.White.copy(alpha = 0.90f) else appColors.textPrimary.copy(alpha = 0.90f)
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

    Column(modifier = modifier.fillMaxWidth()) {
        WaveformProgress(
            progress = progress,
            onProgressChange = { newProgress ->
                viewModel.seekTo(newProgress)
            },
            isPlaying = isPlaying && !showLyrics,
            appColors = appColors
        )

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
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        if (isDark || isVideoMode) Color.White.copy(alpha = 0.08f)
                        else Color.Black.copy(alpha = 0.05f)
                    )
                    .clickable { showFormatDialog = true }
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(formatDotColor)
                    )
                    Text(
                        text = formatBadgeText,
                        color = effectiveBadgeTextColor,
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
    modifier: Modifier = Modifier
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
                val color = if (isPlayed) Glassmorphism.emeraldAccent else appColors.textSecondary.copy(alpha = 0.28f)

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
                color = Glassmorphism.emeraldAccent,
                radius = 3.dp.toPx(),
                center = Offset(thumbX, height / 2)
            )
        }
    }
}
