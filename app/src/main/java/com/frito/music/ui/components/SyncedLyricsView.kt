package com.frito.music.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.frito.music.data.models.LyricLine
import com.frito.music.data.models.LyricsUiState
import com.frito.music.utils.LyricsTranslator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncedLyricsView(
    lyricsState: LyricsUiState,
    positionMs: Long,
    onSeekTo: (Long) -> Unit,
    onClose: () -> Unit,
    onRefresh: () -> Unit,
    albumArtUri: String?,
    title: String,
    artist: String,
    accentColor: Color,
    isPlaying: Boolean = true,
    playbackSpeed: Float = 1f,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val shareScope = rememberCoroutineScope()
    var syncOffsetMs by remember(title, artist) { mutableLongStateOf(0L) }
    var showSharePicker by remember(title, artist) { mutableStateOf(false) }
    var isSharingCard by remember { mutableStateOf(false) }
    val effectivePositionMs = (positionMs + syncOffsetMs).coerceAtLeast(0L)

    val shareableLines = remember(lyricsState) {
        when (lyricsState) {
            is LyricsUiState.Success -> {
                if (lyricsState.lyrics.lines.isNotEmpty()) {
                    lyricsState.lyrics.lines.map { it.text.trim() }.filter { it.isNotBlank() }
                } else {
                    lyricsState.lyrics.plainLyrics.orEmpty()
                        .lines()
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                }
            }
            else -> emptyList()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0C0C0E))
    ) {
        // 1. Fondo ambiental ultra-ligero: renderiza una textura interpolada por GPU a costo 0%
        LyricsAmbientBackdrop(albumArtUri = albumArtUri)

        // 2. Contenido Principal
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            Spacer(modifier = Modifier.height(10.dp))

            // ── BARRA SUPERIOR: "Letra >" + botón Compartir frase ──
            LyricsTopBar(
                onClose = onClose,
                canShare = shareableLines.isNotEmpty(),
                onShareClick = { showSharePicker = true }
            )

            Spacer(modifier = Modifier.height(8.dp))

            // ── CUERPO DE LAS LETRAS ──
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                when (lyricsState) {
                    is LyricsUiState.Loading, is LyricsUiState.Idle -> {
                        LoadingLyricsState(accentColor = accentColor)
                    }
                    is LyricsUiState.Empty -> {
                        EmptyLyricsState(onRefresh = onRefresh, accentColor = accentColor)
                    }
                    is LyricsUiState.Success -> {
                        val lyrics = lyricsState.lyrics
                        if (lyrics.lines.isNotEmpty()) {
                            SyncedLyricsContent(
                                lines = lyrics.lines,
                                positionMs = effectivePositionMs,
                                onSeekTo = onSeekTo,
                                source = lyrics.source,
                                syncOffsetMs = syncOffsetMs,
                                onOffsetChange = { syncOffsetMs = it },
                                accentColor = accentColor,
                                isPlaying = isPlaying,
                                playbackSpeed = playbackSpeed
                            )
                        } else if (!lyrics.plainLyrics.isNullOrBlank()) {
                            PlainLyricsContent(
                                plainLyrics = lyrics.plainLyrics,
                                source = lyrics.source
                            )
                        } else {
                            EmptyLyricsState(onRefresh = onRefresh, accentColor = accentColor)
                        }
                    }
                }
            }
        }
    }

    // ── Selector de 1–4 líneas para generar Tarjeta Compartible de Frase ──
    if (showSharePicker && shareableLines.isNotEmpty()) {
        val selectedIndices = remember(shareableLines) { mutableStateListOf<Int>() }
        ModalBottomSheet(
            onDismissRequest = { if (!isSharingCard) showSharePicker = false },
            containerColor = Color(0xFF16161C),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "Crear tarjeta de frase",
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Selecciona hasta 4 líneas (${selectedIndices.size}/4)",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 2.dp, bottom = 12.dp)
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(shareableLines) { idx, lineText ->
                        val isSelected = selectedIndices.contains(idx)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isSelected) accentColor.copy(alpha = 0.28f)
                                    else Color.White.copy(alpha = 0.06f)
                                )
                                .clickable {
                                    if (isSelected) {
                                        selectedIndices.remove(idx)
                                    } else if (selectedIndices.size < 4) {
                                        selectedIndices.add(idx)
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = lineText,
                                color = if (isSelected) Color.White else Color.White.copy(alpha = 0.78f),
                                fontSize = 14.5.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.weight(1f)
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = accentColor,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = {
                        if (selectedIndices.isEmpty() || isSharingCard) return@Button
                        val orderedLines = selectedIndices.sorted().mapNotNull { shareableLines.getOrNull(it) }
                        isSharingCard = true
                        shareScope.launch {
                            val ok = com.frito.music.utils.LyricCardShareHelper.generateAndShareCard(
                                context = context,
                                title = title,
                                artist = artist,
                                albumArtUri = albumArtUri,
                                selectedLines = orderedLines,
                                accentColorInt = accentColor.toArgb()
                            )
                            isSharingCard = false
                            showSharePicker = false
                            if (!ok) {
                                android.widget.Toast.makeText(
                                    context,
                                    "No se pudo generar la tarjeta de letra",
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    },
                    enabled = selectedIndices.isNotEmpty() && !isSharingCard,
                    colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    if (isSharingCard) {
                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Share, contentDescription = null, tint = Color.White)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Compartir tarjeta (${selectedIndices.size})",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

/**
 * Fondo ambiental ultra-eficiente:
 * Carga un thumbnail pequeño (64px) que la GPU estira con interpolación bilineal.
 * Crea un bokeh difuminado perfecto y suave sin consumir GPU ni calentar el teléfono.
 */
@Composable
private fun LyricsAmbientBackdrop(albumArtUri: String?) {
    val context = LocalContext.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { clip = true }
    ) {
        if (!albumArtUri.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(albumArtUri)
                    .size(64)
                    .crossfade(300)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .scale(1.25f)
            )
        }

        // Gradiente oscuro de alto contraste cinematográfico
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.72f),
                            Color.Black.copy(alpha = 0.86f),
                            Color.Black.copy(alpha = 0.96f)
                        )
                    )
                )
        )
    }
}

/**
 * Barra superior: Solo dice "Letra" con una flecha ">" que al tocarla
 * o deslizar vuelve a la pantalla de la canción.
 */
@Composable
private fun LyricsTopBar(
    onClose: () -> Unit,
    canShare: Boolean = false,
    onShareClick: () -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onClose() }
        ) {
            Text(
                text = "Letra",
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.5).sp
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Volver a la canción",
                tint = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.size(24.dp)
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (canShare) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.12f))
                        .clickable { onShareClick() }
                        .padding(horizontal = 11.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = "Compartir frase",
                        tint = Color.White,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Tarjeta",
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Indicador visual para volver deslizando
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .clickable { onClose() }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = "Desliza para volver",
                    tint = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Volver",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

/**
 * Contenido ultra-optimizado de letras sincronizadas:
 * 1. Utiliza claves estables (key) para reutilizar los nodos.
 * 2. Líneas inactivas 100% aisladas (omiten recomposición en cada tick).
 * 3. Línea activa sincronizada al ritmo real de canto del artista con interpolación a 60/120 FPS.
 */
@Composable
private fun SyncedLyricsContent(
    lines: List<LyricLine>,
    positionMs: Long,
    onSeekTo: (Long) -> Unit,
    source: String,
    syncOffsetMs: Long,
    onOffsetChange: (Long) -> Unit,
    accentColor: Color,
    isPlaying: Boolean,
    playbackSpeed: Float
) {
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    // Reloj de fotogramas VSync (60/120 FPS) sincronizado con los ticks del reproductor
    var anchorPositionMs by remember(lines) { mutableLongStateOf(positionMs) }
    var anchorFrameMs by remember(lines) { mutableLongStateOf(-1L) }
    val smoothPositionMsState = remember(lines) { mutableLongStateOf(positionMs) }
    val latestPositionMs by rememberUpdatedState(positionMs)

    LaunchedEffect(positionMs, isPlaying) {
        val currentSmooth = smoothPositionMsState.longValue
        val delta = positionMs - currentSmooth
        if (!isPlaying || anchorFrameMs < 0L || abs(delta) > 180L) {
            anchorPositionMs = positionMs
            anchorFrameMs = -1L
            smoothPositionMsState.longValue = positionMs
        }
    }

    LaunchedEffect(isPlaying, playbackSpeed, lines) {
        if (!isPlaying) {
            anchorFrameMs = -1L
            smoothPositionMsState.longValue = latestPositionMs
            return@LaunchedEffect
        }
        anchorPositionMs = latestPositionMs
        anchorFrameMs = -1L
        while (true) {
            withFrameMillis { frameMs ->
                if (anchorFrameMs < 0L) {
                    anchorFrameMs = frameMs
                }
                val projected = anchorPositionMs + ((frameMs - anchorFrameMs) * playbackSpeed).toLong()
                val drift = latestPositionMs - projected
                val corrected = if (abs(drift) in 16L..180L) {
                    val nudge = drift / 4L
                    anchorPositionMs += nudge
                    projected + nudge
                } else {
                    projected
                }
                smoothPositionMsState.longValue = corrected.coerceAtLeast(0L)
            }
        }
    }

    // Estado de traducción en tiempo real
    var translatedLines by remember { mutableStateOf<List<String>?>(null) }
    var isTranslating by remember { mutableStateOf(false) }
    var showTranslation by remember { mutableStateOf(false) }

    LaunchedEffect(lines) {
        translatedLines = null
        showTranslation = false
    }

    val onToggleTranslation: () -> Unit = {
        if (showTranslation) {
            showTranslation = false
        } else {
            if (translatedLines != null) {
                showTranslation = true
            } else {
                coroutineScope.launch {
                    isTranslating = true
                    val result = LyricsTranslator.translate(lines.map { it.text }, targetLang = "es")
                    translatedLines = result
                    isTranslating = false
                    showTranslation = true
                }
            }
        }
    }

    // Solo cambia cuando cambia de línea activa (evita recomponer todo el LazyColumn a 120 FPS)
    val activeIndex by remember(lines) {
        derivedStateOf {
            val pos = smoothPositionMsState.longValue
            val idx = lines.indexOfLast { it.timestampMs <= pos }
            if (idx >= 0) idx else 0
        }
    }

    // Detección de scroll manual por parte del usuario
    val isDragged by listState.interactionSource.collectIsDraggedAsState()
    var userHasScrolledManually by remember { mutableStateOf(false) }

    LaunchedEffect(isDragged) {
        if (isDragged) {
            userHasScrolledManually = true
        }
    }

    // Auto-resincronización tras 4 segundos de inactividad de scroll manual
    LaunchedEffect(userHasScrolledManually, isDragged) {
        if (userHasScrolledManually && !isDragged) {
            delay(4000L)
            userHasScrolledManually = false
        }
    }

    LaunchedEffect(lines) {
        userHasScrolledManually = false
        listState.scrollToItem(0)
    }

    // Auto-scroll interpolado suave por píxeles cuando la línea es visible
    LaunchedEffect(activeIndex, userHasScrolledManually) {
        if (!userHasScrolledManually && activeIndex in lines.indices) {
            val visibleInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == activeIndex }
            if (visibleInfo != null) {
                if (abs(visibleInfo.offset) > 2) {
                    listState.animateScrollBy(
                        value = visibleInfo.offset.toFloat(),
                        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
                    )
                }
            } else {
                listState.animateScrollToItem(
                    index = activeIndex,
                    scrollOffset = 0
                )
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 24.dp,
                end = 24.dp,
                top = 160.dp,
                bottom = 220.dp
            )
        ) {
            itemsIndexed(
                items = lines,
                key = { index, line -> "$index-${line.timestampMs}" }
            ) { index, line ->
                val isActive = index == activeIndex
                val isPast = index < activeIndex
                val translatedText = translatedLines?.getOrNull(index)
                val nextTimestamp = if (index + 1 < lines.size) {
                    lines[index + 1].timestampMs
                } else {
                    line.timestampMs + 4000L
                }

                SyncedLyricLineRow(
                    line = line,
                    nextTimestampMs = nextTimestamp,
                    isActive = isActive,
                    isPast = isPast,
                    positionMsProvider = { smoothPositionMsState.longValue },
                    translatedText = translatedText,
                    showTranslation = showTranslation,
                    onClick = {
                        onSeekTo(line.timestampMs)
                        userHasScrolledManually = false
                    }
                )
            }
        }

        // Botón flotante para re-sincronizar tras scroll manual
        AnimatedVisibility(
            visible = userHasScrolledManually,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 76.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = accentColor.copy(alpha = 0.95f),
                shadowElevation = 8.dp,
                modifier = Modifier.clickable {
                    userHasScrolledManually = false
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Sync,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Sincronizar letra",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        BottomFloatingControlBar(
            source = source,
            syncOffsetMs = syncOffsetMs,
            onOffsetChange = onOffsetChange,
            showTranslation = showTranslation,
            isTranslating = isTranslating,
            onToggleTranslation = onToggleTranslation,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp)
        )
    }
}

/**
 * Fila unificada de letra con escala por GPU (cero saltos de layout al cambiar de línea)
 * y aislamiento del barrido karaoke a 60/120 FPS únicamente en la línea activa.
 */
@Composable
private fun SyncedLyricLineRow(
    line: LyricLine,
    nextTimestampMs: Long,
    isActive: Boolean,
    isPast: Boolean,
    positionMsProvider: () -> Long,
    translatedText: String?,
    showTranslation: Boolean,
    onClick: () -> Unit
) {
    val lineScale by animateFloatAsState(
        targetValue = if (isActive) 1.05f else 1.0f,
        animationSpec = spring(
            dampingRatio = 0.85f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "lyricLineScale"
    )
    val bgAlpha by animateFloatAsState(
        targetValue = if (isActive) 0.07f else 0f,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "lyricLineBgAlpha"
    )
    val rawText = line.text.ifBlank { "♪" }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .graphicsLayer {
                scaleX = lineScale
                scaleY = lineScale
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = bgAlpha))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Column {
            if (isActive) {
                ActiveKaraokeText(
                    text = rawText,
                    lineStart = line.timestampMs,
                    nextTimestampMs = nextTimestampMs,
                    positionMsProvider = positionMsProvider
                )
            } else {
                Text(
                    text = rawText,
                    color = if (isPast) Color.White.copy(alpha = 0.68f) else Color.White.copy(alpha = 0.32f),
                    fontSize = 23.sp,
                    fontWeight = if (isPast) FontWeight.Bold else FontWeight.SemiBold,
                    lineHeight = 32.sp,
                    letterSpacing = (-0.4).sp,
                    textAlign = TextAlign.Start
                )
            }

            if (showTranslation && !translatedText.isNullOrBlank() && translatedText != line.text) {
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = translatedText,
                    color = when {
                        isActive -> Color(0xFF6EE7B7)
                        isPast -> Color(0xFF6EE7B7).copy(alpha = 0.55f)
                        else -> Color(0xFF6EE7B7).copy(alpha = 0.25f)
                    },
                    fontSize = if (isActive) 17.sp else 15.sp,
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                    lineHeight = if (isActive) 23.sp else 20.sp,
                    letterSpacing = (-0.2).sp,
                    textAlign = TextAlign.Start
                )
            }
        }
    }
}

/**
 * Recompone únicamente el texto de la línea activa a 60/120 FPS sin interpolaciones redundantes,
 * difuminando suavemente el carácter líder según la fracción sub-carácter.
 */
@Composable
private fun ActiveKaraokeText(
    text: String,
    lineStart: Long,
    nextTimestampMs: Long,
    positionMsProvider: () -> Long
) {
    val totalChars = text.length
    val gap = (nextTimestampMs - lineStart).coerceAtLeast(500L)
    val naturalSingDuration = (totalChars * 90L).coerceIn(1000L, 4000L)
    val actualDuration = if (gap < naturalSingDuration + 300L) {
        (gap - 100L).coerceAtLeast(500L)
    } else {
        naturalSingDuration
    }

    val currentPos = positionMsProvider()
    val elapsed = (currentPos - lineStart).coerceAtLeast(0L)
    val rawProgress = (elapsed.toFloat() / actualDuration.toFloat()).coerceIn(0f, 1f)

    val exactChars = totalChars * rawProgress
    val fullCount = exactChars.toInt().coerceIn(0, totalChars)
    val charFraction = (exactChars - fullCount).coerceIn(0f, 1f)

    val sungPart = text.take(fullCount)
    val leadingChar = if (fullCount < totalChars) text.substring(fullCount, fullCount + 1) else ""
    val unsungPart = if (fullCount + 1 < totalChars) text.substring(fullCount + 1) else ""

    val annotatedText = buildAnnotatedString {
        if (sungPart.isNotEmpty()) {
            withStyle(
                SpanStyle(
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    shadow = Shadow(
                        color = Color(0xFF1DB954).copy(alpha = 0.60f),
                        offset = Offset(0f, 1f),
                        blurRadius = 16f
                    )
                )
            ) {
                append(sungPart)
            }
        }
        if (leadingChar.isNotEmpty()) {
            val leadAlpha = 0.38f + (0.62f * charFraction)
            withStyle(
                SpanStyle(
                    color = Color.White.copy(alpha = leadAlpha),
                    fontWeight = FontWeight.ExtraBold,
                    shadow = Shadow(
                        color = Color(0xFF1DB954).copy(alpha = 0.60f * charFraction),
                        offset = Offset(0f, 1f),
                        blurRadius = 16f
                    )
                )
            ) {
                append(leadingChar)
            }
        }
        if (unsungPart.isNotEmpty()) {
            withStyle(
                SpanStyle(
                    color = Color.White.copy(alpha = 0.38f),
                    fontWeight = FontWeight.ExtraBold
                )
            ) {
                append(unsungPart)
            }
        }
    }

    Text(
        text = annotatedText,
        fontSize = 23.sp,
        fontWeight = FontWeight.ExtraBold,
        lineHeight = 32.sp,
        letterSpacing = (-0.4).sp,
        textAlign = TextAlign.Start
    )
}

/**
 * Barra inferior fija:
 * Siempre muestra "LRCLIB 1/1", botón interactivo "文A" y calibrador de tiempo.
 */
@Composable
private fun BottomFloatingControlBar(
    source: String = "LRCLIB",
    syncOffsetMs: Long,
    onOffsetChange: (Long) -> Unit,
    showTranslation: Boolean,
    isTranslating: Boolean,
    onToggleTranslation: () -> Unit,
    showSyncControls: Boolean = true,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = Color(0xFF141419).copy(alpha = 0.88f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        shadowElevation = 12.dp,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Icono del proveedor y nombre fijo sin flechas cambiables
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(modifier = Modifier.size(width = 12.dp, height = 2.dp).clip(CircleShape).background(Color(0xFFFF5E3A)))
                    Box(modifier = Modifier.size(width = 8.dp, height = 2.dp).clip(CircleShape).background(Color.White))
                    Box(modifier = Modifier.size(width = 12.dp, height = 2.dp).clip(CircleShape).background(Color(0xFFFF5E3A)))
                }

                Text(
                    text = source.ifBlank { "LRCLIB" },
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            // Separador vertical
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(18.dp)
                    .background(Color.White.copy(alpha = 0.20f))
            )

            // Botón de Traducción "文A"
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (showTranslation) {
                            Brush.horizontalGradient(
                                listOf(Color(0xFF22C55E), Color(0xFF16A34A))
                            )
                        } else {
                            Brush.linearGradient(
                                listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.05f))
                            )
                        }
                    )
                    .clickable(enabled = !isTranslating) { onToggleTranslation() }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isTranslating) {
                    CircularProgressIndicator(
                        color = Color.White,
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Text(
                        text = "文A",
                        color = if (showTranslation) Color.White else Color.White.copy(alpha = 0.75f),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (showSyncControls) {
                // Separador vertical
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(18.dp)
                        .background(Color.White.copy(alpha = 0.20f))
                )

                // Calibrador de tiempo (Reloj, -, 0.0s, +)
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = "Ajustar sincronización",
                    tint = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.size(16.dp)
                )

                // Botón menos (-)
                Icon(
                    imageVector = Icons.Default.Remove,
                    contentDescription = "Adelantar",
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier
                        .size(18.dp)
                        .clickable { onOffsetChange(syncOffsetMs - 500L) }
                )

                // Texto de offset en segundos
                val offsetSec = syncOffsetMs / 1000.0
                val offsetText = String.format(Locale.US, "%.1fs", offsetSec)
                Text(
                    text = if (syncOffsetMs > 0) "+$offsetText" else offsetText,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )

                // Botón más (+)
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Atrasar",
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier
                        .size(18.dp)
                        .clickable { onOffsetChange(syncOffsetMs + 500L) }
                )
            }
        }
    }
}

/**
 * Fallback de texto plano con soporte real de traducción (sin calibrador de tiempo).
 */
@Composable
private fun PlainLyricsContent(
    plainLyrics: String,
    source: String
) {
    val coroutineScope = rememberCoroutineScope()
    val plainLines = remember(plainLyrics) { plainLyrics.lines() }
    var translatedLines by remember(plainLyrics) { mutableStateOf<List<String>?>(null) }
    var isTranslating by remember { mutableStateOf(false) }
    var showTranslation by remember { mutableStateOf(false) }

    val onToggleTranslation: () -> Unit = {
        if (showTranslation) {
            showTranslation = false
        } else if (translatedLines != null) {
            showTranslation = true
        } else {
            coroutineScope.launch {
                isTranslating = true
                translatedLines = LyricsTranslator.translate(plainLines, targetLang = "es")
                isTranslating = false
                showTranslation = true
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 30.dp, bottom = 100.dp)
        ) {
            items(plainLines.size) { index ->
                val line = plainLines[index]
                val translated = translatedLines?.getOrNull(index)
                Column(modifier = Modifier.padding(bottom = 10.dp)) {
                    Text(
                        text = line.ifBlank { " " },
                        color = Color.White.copy(alpha = 0.90f),
                        fontSize = 20.sp,
                        lineHeight = 30.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (showTranslation && !translated.isNullOrBlank() && translated != line) {
                        Text(
                            text = translated,
                            color = Color(0xFF6EE7B7),
                            fontSize = 15.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        BottomFloatingControlBar(
            source = source,
            syncOffsetMs = 0L,
            onOffsetChange = {},
            showTranslation = showTranslation,
            isTranslating = isTranslating,
            onToggleTranslation = onToggleTranslation,
            showSyncControls = false,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp)
        )
    }
}

@Composable
private fun LoadingLyricsState(accentColor: Color) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.padding(32.dp)
    ) {
        CircularProgressIndicator(
            color = accentColor,
            modifier = Modifier.size(44.dp),
            strokeWidth = 3.5.dp
        )
        Spacer(modifier = Modifier.height(18.dp))
        Text(
            text = "Obteniendo letra sincronizada...",
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun EmptyLyricsState(
    onRefresh: () -> Unit,
    accentColor: Color
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.padding(32.dp)
    ) {
        Icon(
            imageVector = Icons.Default.MusicNote,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.35f),
            modifier = Modifier.size(56.dp)
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "Letra no disponible",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "No se encontraron letras para esta canción.",
            color = Color.White.copy(alpha = 0.6f),
            fontSize = 13.5.sp,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(20.dp))
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = Color.White.copy(alpha = 0.12f),
            modifier = Modifier.clickable { onRefresh() }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Reintentar",
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Buscar de nuevo",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
