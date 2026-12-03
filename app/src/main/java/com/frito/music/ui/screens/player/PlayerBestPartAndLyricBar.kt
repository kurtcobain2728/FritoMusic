package com.frito.music.ui.screens.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.frito.music.data.models.LyricsUiState
import com.frito.music.ui.theme.rememberAppHaptics

/**
 * Cápsula translúcida estilo cristal "🎵 Mejor Parte" que adelanta la canción
 * (offline u online) directamente a su estribillo / clímax principal.
 */
@Composable
internal fun BestPartPillButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isHighlighted: Boolean = false,
    containerColor: Color = Color.White.copy(alpha = 0.22f),
    borderColor: Color = Color.White.copy(alpha = 0.34f),
    contentColor: Color = Color.White
) {
    val haptics = rememberAppHaptics()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.93f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessHigh
        ),
        label = "bestPartScale"
    )

    val effectiveBg = if (isHighlighted) containerColor.copy(alpha = (containerColor.alpha + 0.12f).coerceAtMost(0.45f)) else containerColor
    val effectiveBorder = if (isHighlighted) contentColor.copy(alpha = 0.55f) else borderColor

    Box(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(50))
            .background(effectiveBg)
            .border(width = 1.dp, color = effectiveBorder, shape = RoundedCornerShape(50))
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {
                haptics.medium()
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = 7.5.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Mejor Parte",
                color = contentColor,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.1.sp,
                maxLines = 1
            )
        }
    }
}

/**
 * Línea de letra sincronizada en vivo (solo idioma original) ubicada arriba del nombre
 * de la canción. Resalta progresivamente las palabras que se cantan y actúa como botón
 * directo para abrir la vista completa de letras.
 */
@Composable
internal fun PlayerLiveLyricTicker(
    lyricsState: LyricsUiState,
    positionMs: Long,
    activeColor: Color,
    inactiveColor: Color,
    onOpenLyrics: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberAppHaptics()

    val successLyrics = (lyricsState as? LyricsUiState.Success)?.lyrics
    val syncedLines = successLyrics?.lines.orEmpty()
    val hasSynced = successLyrics?.isSynced == true && syncedLines.isNotEmpty()
    val hasPlainOnly = !hasSynced && !successLyrics?.plainLyrics.isNullOrBlank()
    val isVisible = hasSynced || hasPlainOnly

    // Determinar índice de la línea activa actual (siempre idioma original, sin traducción)
    val activeIndex = remember(syncedLines, positionMs) {
        if (!hasSynced) -1
        else {
            var idx = -1
            for (i in syncedLines.indices) {
                if (syncedLines[i].timestampMs <= positionMs + 160L) {
                    idx = i
                } else {
                    break
                }
            }
            idx
        }
    }

    val currentLineText = when {
        hasSynced && activeIndex in syncedLines.indices -> syncedLines[activeIndex].text.trim()
        hasSynced -> "♪ • • •"
        hasPlainOnly -> "Ver letra"
        else -> ""
    }

    // Progreso aproximado dentro de la línea actual para iluminar suavemente las palabras cantadas
    val lineFraction = remember(syncedLines, activeIndex, positionMs) {
        if (!hasSynced || activeIndex !in syncedLines.indices) {
            1f
        } else {
            val startTs = syncedLines[activeIndex].timestampMs
            val nextTs = syncedLines.getOrNull(activeIndex + 1)?.timestampMs ?: (startTs + 4_200L)
            val span = (nextTs - startTs).coerceIn(900L, 8_000L)
            ((positionMs - startTs).toFloat() / span.toFloat()).coerceIn(0.08f, 1f)
        }
    }

    AnimatedVisibility(
        visible = isVisible && currentLineText.isNotBlank(),
        enter = fadeIn(tween(240)) + expandVertically(tween(240)),
        exit = fadeOut(tween(180)) + shrinkVertically(tween(180)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable {
                    haptics.light()
                    onOpenLyrics()
                }
                .padding(vertical = 4.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedContent(
                targetState = currentLineText,
                transitionSpec = {
                    (slideInVertically(tween(260)) { it / 2 } + fadeIn(tween(240)))
                        .togetherWith(slideOutVertically(tween(200)) { -it / 2 } + fadeOut(tween(180)))
                },
                label = "liveLyricTickerText",
                modifier = Modifier.weight(1f, fill = false)
            ) { line ->
                val styledText = remember(line, lineFraction, activeColor, inactiveColor, hasSynced, activeIndex) {
                    if (!hasSynced || activeIndex !in syncedLines.indices) {
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = inactiveColor, fontWeight = FontWeight.Medium)) {
                                append(line)
                            }
                        }
                    } else {
                        // Alinear el corte al final de la palabra actual para un barrido natural
                        val rawSplit = (line.length * lineFraction).toInt().coerceIn(0, line.length)
                        val wordSplit = if (rawSplit in 1 until line.length && !line[rawSplit].isWhitespace()) {
                            val nextSpace = line.indexOf(' ', rawSplit)
                            if (nextSpace != -1 && nextSpace - rawSplit <= 4) nextSpace else rawSplit
                        } else {
                            rawSplit
                        }
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = activeColor, fontWeight = FontWeight.SemiBold)) {
                                append(line.substring(0, wordSplit))
                            }
                            if (wordSplit < line.length) {
                                withStyle(SpanStyle(color = inactiveColor, fontWeight = FontWeight.Medium)) {
                                    append(line.substring(wordSplit))
                                }
                            }
                        }
                    }
                }

                Text(
                    text = styledText,
                    fontSize = 14.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    letterSpacing = (-0.1).sp
                )
            }

            Spacer(modifier = Modifier.width(3.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Ir a letras",
                tint = inactiveColor.copy(alpha = 0.85f),
                modifier = Modifier.size(17.dp)
            )
        }
    }
}
