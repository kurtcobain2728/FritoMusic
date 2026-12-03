package com.frito.music.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.frito.music.ui.theme.Glassmorphism
import com.frito.music.ui.theme.LocalAppColors
import com.frito.music.ui.theme.frutigerAeroSurface
import com.frito.music.ui.theme.glowShadow
import com.frito.music.ui.theme.liquidGlassSurface
import com.frito.music.ui.theme.rememberAppHaptics
import com.frito.music.ui.theme.vaporSynthSurface
import com.frito.music.ui.theme.win95Bevel
import com.frito.music.ui.viewmodels.PlayerViewModel
import com.frito.music.utils.resize
import kotlinx.coroutines.flow.StateFlow

/**
 * MiniPlayer flotante con estética Glassmorphism, resplandor esmeralda dinámico
 * y ecualizador animado sobre la carátula, idéntico a la versión de Flutter.
 */
@Composable
fun MiniPlayer(
    viewModel: PlayerViewModel,
    onClick: () -> Unit,
    onSwipeUp: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentAudio by viewModel.currentAudio.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()
    val appColors = LocalAppColors.current
    val customSpec = com.frito.music.ui.theme.LocalCustomThemeSpec.current
    val isPixel = customSpec.isPixelArt
    val isCyber = customSpec.isCyberpunk
    val isWalkman = customSpec.isWalkman
    val isVaporwave = customSpec.isVaporwave
    val isLiquidGlass = customSpec.isLiquidGlass
    val isVaporSunset = customSpec.isVaporSunset
    val isFrutigerAero = customSpec.isFrutigerAero
    val secondaryAccent = remember(customSpec.accentSecondaryHex) {
        com.frito.music.ui.theme.FritoThemeEngine.parseHexColor(customSpec.accentSecondaryHex, Color(0xFFFFD166))
    }
    val isFloating = !customSpec.enabled || customSpec.miniPlayerFloating
    val showProgressBar = !customSpec.enabled || customSpec.showMiniPlayerProgress
    val containerShape: androidx.compose.ui.graphics.Shape = remember(isPixel, isCyber, isWalkman, isVaporwave, isLiquidGlass, isVaporSunset, isFrutigerAero, isFloating, customSpec.enabled, customSpec.cardCornerRadiusDp) {
        when {
            isPixel -> com.frito.music.ui.theme.PixelSteppedShape(stepPx = 6f)
            isCyber -> com.frito.music.ui.theme.ChamferCutShape(cutPx = 22f, asymmetric = true)
            isVaporwave -> RoundedCornerShape(0.dp)
            isWalkman -> RoundedCornerShape(12.dp)
            isLiquidGlass -> RoundedCornerShape(28.dp)
            isVaporSunset -> RoundedCornerShape(20.dp)
            isFrutigerAero -> RoundedCornerShape(30.dp)
            isFloating -> RoundedCornerShape(if (customSpec.enabled) customSpec.cardCornerRadiusDp.coerceIn(10, 28).dp else 24.dp)
            else -> RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
        }
    }
    val haptics = rememberAppHaptics()
    val context = LocalContext.current
    val isDark = appColors.isDark

    val audio = currentAudio ?: return

    val miniInteraction = remember { MutableInteractionSource() }
    val miniPressed by miniInteraction.collectIsPressedAsState()
    val miniScale by animateFloatAsState(
        targetValue = if (miniPressed) 0.98f else 1f,
        animationSpec = tween(150),
        label = "miniPressScale"
    )

    val miniBgColor = when {
        isPixel -> appColors.accent
        isCyber -> Color(0xF00D1422)
        isWalkman -> Color(0xF224201C)
        isVaporwave -> Color(0xFFC0C0C0)
        isLiquidGlass || isVaporSunset || isFrutigerAero -> Color.Transparent
        customSpec.enabled -> appColors.surface.copy(alpha = 0.94f)
        else -> Glassmorphism.glassSurfaceColor(isDark)
    }
    val miniBorderColor = when {
        isPixel -> secondaryAccent
        isCyber -> appColors.accent.copy(alpha = 0.85f)
        isWalkman -> appColors.accent.copy(alpha = 0.72f)
        isVaporwave || isLiquidGlass || isVaporSunset || isFrutigerAero -> Color.Transparent
        else -> Glassmorphism.glassBorderColor(isDark, isHighlighted = isPlaying)
    }
    val miniTextPrimary = when {
        isPixel || isVaporwave -> Color(0xFF0E0B1D)
        isVaporSunset -> Color.White
        isFrutigerAero -> Color(0xFF052C42)
        else -> appColors.textPrimary
    }
    val miniTextSecondary = when {
        isPixel || isVaporwave -> Color(0xFF28263A)
        isVaporSunset -> Color(0xFFFFE4F5)
        isFrutigerAero -> Color(0xFF14506B)
        else -> appColors.textSecondary
    }
    val miniControlTint = when {
        isPixel || isVaporwave -> Color(0xFF0E0B1D)
        isVaporSunset -> Color.White
        isFrutigerAero -> Color(0xFF053B57)
        isCyber || isWalkman || isLiquidGlass -> appColors.accent
        else -> appColors.textPrimary
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (isFloating) 14.dp else 0.dp,
                vertical = if (isFloating) 6.dp else 0.dp
            )
            .scale(miniScale)
            .then(
                when {
                    isLiquidGlass -> Modifier.liquidGlassSurface(
                        shape = containerShape,
                        tintColor = appColors.accent,
                        isHighlighted = isPlaying
                    )
                    isFrutigerAero -> Modifier
                        .glowShadow(
                            color = Color(0xFF065678),
                            alpha = 0.24f,
                            blurRadius = 18.dp,
                            offsetY = 6.dp,
                            shape = containerShape
                        )
                        .frutigerAeroSurface(
                            shape = containerShape,
                            accentBlue = appColors.accent,
                            accentGreen = secondaryAccent,
                            isHighlighted = isPlaying
                        )
                    isVaporSunset -> Modifier
                        .glowShadow(
                            color = appColors.accent,
                            alpha = 0.36f,
                            blurRadius = 20.dp,
                            offsetY = 6.dp,
                            shape = containerShape
                        )
                        .clip(containerShape)
                        .background(
                            androidx.compose.ui.graphics.Brush.horizontalGradient(
                                listOf(
                                    Color(0xEE2B104E),
                                    Color(0xEE8E1C78),
                                    Color(0xEEFF2A9D),
                                    Color(0xEEFF9A56)
                                )
                            )
                        )
                        .border(
                            width = 1.4.dp,
                            brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                                listOf(secondaryAccent, appColors.accent, Color(0xFFFFD166))
                            ),
                            shape = containerShape
                        )
                    isVaporwave -> Modifier.win95Bevel(
                        pressed = false,
                        fillColor = Color(0xFFC0C0C0)
                    )
                    else -> Modifier
                        .then(
                            if (isPixel) Modifier
                            else Modifier.glowShadow(
                                color = Color.Black,
                                alpha = if (isDark) 0.45f else 0.12f,
                                blurRadius = 22.dp,
                                offsetY = 8.dp,
                                shape = containerShape
                            )
                        )
                        .then(
                            if (isPlaying && !isPixel) {
                                Modifier.glowShadow(
                                    color = if (customSpec.enabled) appColors.accent else Glassmorphism.emeraldAccent,
                                    alpha = if (isCyber || isWalkman) 0.34f else 0.24f,
                                    blurRadius = 20.dp,
                                    spreadRadius = 1.dp,
                                    shape = containerShape
                                )
                            } else Modifier
                        )
                        .clip(containerShape)
                        .background(miniBgColor)
                        .border(
                            width = if (isPixel) 2.2.dp else if (isCyber || isWalkman) 1.5.dp else 1.2.dp,
                            color = miniBorderColor,
                            shape = containerShape
                        )
                }
            )
            .clickable(
                interactionSource = miniInteraction,
                indication = null
            ) {
                haptics.light()
                onClick()
            }
            .pointerInput(Unit) {
                var totalDragY = 0f
                detectVerticalDragGestures(
                    onDragStart = { totalDragY = 0f },
                    onDragEnd = {
                        if (totalDragY < -30) {
                            haptics.medium()
                            onSwipeUp()
                        }
                    },
                    onVerticalDrag = { _, dragAmount ->
                        totalDragY += dragAmount
                    }
                )
            }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Tirador central sutil para indicar arrastre hacia arriba (estilo Bencho/Flutter)
            Box(
                modifier = Modifier
                    .padding(top = 6.dp, bottom = 2.dp)
                    .align(Alignment.CenterHorizontally)
                    .width(28.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(
                        if (isDark) Color.White.copy(alpha = 0.22f)
                        else Color.Black.copy(alpha = 0.16f)
                    )
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 6.dp, top = 2.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Carátula adaptada al tema activo (CRT mini-marco en Pixel, corte 45° en Cyber, redondeada en Glass)
                val miniCoverShape = remember(isPixel, isCyber) {
                    when {
                        isPixel -> RoundedCornerShape(0.dp)
                        isCyber -> com.frito.music.ui.theme.ChamferCutShape(cutPx = 10f)
                        else -> RoundedCornerShape(14.dp)
                    }
                }
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(miniCoverShape)
                        .background(if (isPixel) Color(0xFF1A1828) else appColors.surface)
                        .then(
                            if (isPixel) Modifier.border(2.dp, Color(0xFF1A1828), miniCoverShape)
                            else if (isCyber) Modifier.border(1.dp, appColors.accent.copy(alpha = 0.7f), miniCoverShape)
                            else Modifier
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = appColors.textSecondary.copy(alpha = 0.4f),
                        modifier = Modifier.size(24.dp)
                    )

                    if (audio.albumUri != null) {
                        val imageRequest = remember(audio.albumUri, context) {
                            ImageRequest.Builder(context)
                                .data(audio.albumUri.resize(width = 96))
                                .crossfade(250)
                                .build()
                        }
                        AsyncImage(
                            model = imageRequest,
                            contentDescription = "Carátula",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }

                    // Ecualizador animado cuando está sonando
                    if (isPlaying) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.40f)),
                            contentAlignment = Alignment.Center
                        ) {
                            MiniEqualizerBars()
                        }
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                // Título y artista
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isCyber) audio.title.uppercase() else audio.title,
                        color = miniTextPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = audio.artist.ifBlank { "Desconocido" },
                        color = miniTextSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Botón Play / Pause
                IconButton(
                    onClick = {
                        haptics.light()
                        viewModel.playPause()
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .then(
                                if (isFrutigerAero) {
                                    Modifier.frutigerAeroSurface(
                                        shape = CircleShape,
                                        accentBlue = appColors.accent,
                                        accentGreen = secondaryAccent,
                                        glossyTint = true
                                    )
                                } else {
                                    Modifier
                                        .clip(if (isPixel) RoundedCornerShape(2.dp) else CircleShape)
                                        .background(
                                            when {
                                                isPixel -> Color.Black.copy(alpha = 0.14f)
                                                isVaporSunset -> Color.White.copy(alpha = 0.22f)
                                                isPlaying -> (if (customSpec.enabled) appColors.accent else Glassmorphism.emeraldAccent).copy(alpha = 0.18f)
                                                else -> Color.Transparent
                                            }
                                        )
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                            tint = when {
                                isFrutigerAero || isVaporSunset -> Color.White
                                isPixel -> miniControlTint
                                isCyber -> appColors.accent
                                isPlaying -> if (customSpec.enabled) appColors.accent else Glassmorphism.emeraldAccent
                                else -> appColors.textPrimary
                            },
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // Botón Siguiente
                IconButton(
                    onClick = {
                        haptics.light()
                        viewModel.skipNext()
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = "Siguiente",
                        tint = when {
                            isPixel || isVaporSunset || isFrutigerAero -> miniControlTint
                            else -> appColors.textSecondary
                        },
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Botón Cerrar / Detener
                IconButton(
                    onClick = {
                        haptics.medium()
                        viewModel.stopAndClear()
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Cerrar",
                        tint = when {
                            isPixel || isVaporSunset || isFrutigerAero -> miniControlTint.copy(alpha = 0.78f)
                            else -> appColors.textSecondary.copy(alpha = 0.7f)
                        },
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Barra de progreso inferior aislada para evitar recomponer MiniPlayer en cada tick
            if (showProgressBar) {
                MiniPlayerProgressBar(
                    progressFlow = viewModel.progress,
                    accentColor = when {
                        isPixel -> Color(0xFF0E0B1D)
                        isVaporSunset -> secondaryAccent
                        else -> appColors.accent
                    }
                )
            }
        }
    }
}

@Composable
private fun MiniPlayerProgressBar(
    progressFlow: StateFlow<Float>,
    accentColor: Color
) {
    val progress by progressFlow.collectAsState()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(2.5.dp)
            .background(accentColor.copy(alpha = 0.18f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .background(accentColor)
        )
    }
}

/**
 * 3 barras verticales que oscilan como ecualizador animado sobre la miniatura.
 */
@Composable
private fun MiniEqualizerBars() {
    val infiniteTransition = rememberInfiniteTransition(label = "miniEqualizer")

    val h1 by infiniteTransition.animateFloat(
        initialValue = 4f,
        targetValue = 18f,
        animationSpec = infiniteRepeatable(
            animation = tween(380, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "eq1"
    )

    val h2 by infiniteTransition.animateFloat(
        initialValue = 16f,
        targetValue = 6f,
        animationSpec = infiniteRepeatable(
            animation = tween(460, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "eq2"
    )

    val h3 by infiniteTransition.animateFloat(
        initialValue = 8f,
        targetValue = 20f,
        animationSpec = infiniteRepeatable(
            animation = tween(320, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "eq3"
    )

    Row(
        modifier = Modifier.height(22.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(h1.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(Glassmorphism.emeraldAccent)
        )
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(h2.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(Color.White)
        )
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(h3.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(Glassmorphism.emeraldAccent)
        )
    }
}
