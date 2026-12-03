package com.frito.music.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.frito.music.data.models.LyricLine
import com.frito.music.data.models.LyricsUiState
import com.frito.music.ui.theme.rememberAppHaptics
import com.frito.music.utils.LyricsTranslator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

private const val MAX_SHARE_LYRIC_LINES = 7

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
    audioPath: String = "",
    videoId: String? = null,
    durationMs: Long = 0L,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val shareScope = rememberCoroutineScope()
    val haptics = rememberAppHaptics()
    var syncOffsetMs by remember(title, artist) { mutableLongStateOf(0L) }
    var isShareSelectionMode by remember(title, artist) { mutableStateOf(false) }
    val selectedLineIndices = remember(title, artist, lyricsState) { mutableStateListOf<Int>() }
    var activeTranslatedLines by remember(title, artist, lyricsState) { mutableStateOf<List<String>?>(null) }
    var isTranslationVisible by remember(title, artist, lyricsState) { mutableStateOf(false) }
    var showExportSheet by remember(title, artist) { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(0f) }
    var exportStatusLabel by remember { mutableStateOf("") }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    val effectivePositionMs = (positionMs + syncOffsetMs).coerceAtLeast(0L)

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
        isExporting = false
        exportProgress = 0f
        exportStatusLabel = ""
    }

    // Botón atrás cancela exportación activa o sale del modo selección antes de cerrar la vista de letra
    BackHandler(enabled = isShareSelectionMode || isExporting) {
        if (isExporting) {
            cancelExport()
        } else {
            isShareSelectionMode = false
            showExportSheet = false
            selectedLineIndices.clear()
        }
    }

    val rawLinesForShare = remember(lyricsState) {
        when (lyricsState) {
            is LyricsUiState.Success -> {
                if (lyricsState.lyrics.lines.isNotEmpty()) {
                    lyricsState.lyrics.lines.map { it.text.trim() }
                } else {
                    lyricsState.lyrics.plainLyrics.orEmpty().lines().map { it.trim() }
                }
            }
            else -> emptyList()
        }
    }
    val hasShareableLyrics = remember(rawLinesForShare) { rawLinesForShare.any { it.isNotBlank() } }

    fun toggleLineSelection(index: Int) {
        val text = rawLinesForShare.getOrNull(index).orEmpty()
        if (text.isBlank()) return
        if (selectedLineIndices.contains(index)) {
            haptics.tick()
            selectedLineIndices.remove(index)
        } else if (selectedLineIndices.size < MAX_SHARE_LYRIC_LINES) {
            haptics.tick()
            selectedLineIndices.add(index)
        } else {
            haptics.light()
            android.widget.Toast.makeText(
                context,
                "Máximo $MAX_SHARE_LYRIC_LINES líneas por tarjeta o video",
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun enterSelectionWithLine(index: Int?) {
        haptics.medium()
        isShareSelectionMode = true
        selectedLineIndices.clear()
        if (index != null && rawLinesForShare.getOrNull(index)?.isNotBlank() == true) {
            selectedLineIndices.add(index)
        }
    }

    fun buildTimedSegments(
        orderedIndices: List<Int>,
        translationsForSelection: List<String>
    ): List<com.frito.music.utils.TimedLyricSegment> {
        val synced = (lyricsState as? LyricsUiState.Success)?.lyrics?.lines.orEmpty()
        if (synced.isNotEmpty()) {
            return orderedIndices.mapIndexedNotNull { pos, idx ->
                val line = synced.getOrNull(idx) ?: return@mapIndexedNotNull null
                val startMs = (line.timestampMs - syncOffsetMs).coerceAtLeast(0L)
                val nextStartMs = synced.getOrNull(idx + 1)?.let { (it.timestampMs - syncOffsetMs).coerceAtLeast(startMs + 600L) }
                    ?: (if (durationMs > startMs + 500L) minOf(durationMs, startMs + 4500L) else startMs + 4000L)
                val endMs = nextStartMs.coerceAtLeast(startMs + 700L)
                com.frito.music.utils.TimedLyricSegment(
                    text = line.text.trim(),
                    translatedText = translationsForSelection.getOrNull(pos)?.takeIf { it.isNotBlank() },
                    startMs = startMs,
                    endMs = endMs
                )
            }
        }
        // Fallback para letras planas (sin timestamps): usa el tramo actual de la canción
        val baseStart = positionMs.coerceAtLeast(0L)
        val perLineMs = 3200L
        return orderedIndices.mapIndexedNotNull { pos, idx ->
            val txt = rawLinesForShare.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
            val start = baseStart + pos * perLineMs
            com.frito.music.utils.TimedLyricSegment(
                text = txt,
                translatedText = translationsForSelection.getOrNull(pos)?.takeIf { it.isNotBlank() },
                startMs = start,
                endMs = start + perLineMs
            )
        }
    }

    fun runExport(asVideo: Boolean, saveToGallery: Boolean, includeTranslation: Boolean, extraTranslations: List<String>) {
        if (selectedLineIndices.isEmpty() || isExporting) return
        val orderedIndices = selectedLineIndices.sorted()
        val orderedLines = orderedIndices.mapNotNull { idx ->
            rawLinesForShare.getOrNull(idx)?.takeIf { it.isNotBlank() }
        }
        if (orderedLines.isEmpty()) return
        val effectiveTranslations = if (includeTranslation) extraTranslations else emptyList()

        isExporting = true
        exportProgress = 0.05f
        exportStatusLabel = if (asVideo) "Generando video con audio..." else "Generando imagen..."

        exportJob = shareScope.launch {
            try {
                if (!asVideo) {
                    val imgFile = com.frito.music.utils.LyricCardShareHelper.generateCardFile(
                        context = context,
                        title = title,
                        artist = artist,
                        albumArtUri = albumArtUri,
                        selectedLines = orderedLines,
                        accentColorInt = accentColor.toArgb(),
                        translatedLines = effectiveTranslations
                    )
                    val ok = if (imgFile != null) {
                        if (saveToGallery) {
                            com.frito.music.utils.LyricCardShareHelper.saveImageToGallery(context, imgFile, title)
                        } else {
                            com.frito.music.utils.LyricCardShareHelper.shareImageFile(context, imgFile, title, artist)
                        }
                    } else false

                    showExportSheet = false
                    isShareSelectionMode = false
                    selectedLineIndices.clear()

                    val msg = when {
                        !ok -> "No se pudo generar la imagen de letra"
                        saveToGallery -> "Imagen guardada en Galería (Pictures/FritoMusic)"
                        else -> null
                    }
                    if (msg != null) {
                        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
                    }
                } else {
                    val segments = buildTimedSegments(orderedIndices, effectiveTranslations)
                    val mp4File = com.frito.music.utils.LyricVideoExporter.exportLyricVideo(
                        context = context,
                        title = title,
                        artist = artist,
                        albumArtUri = albumArtUri,
                        audioPath = audioPath,
                        videoId = videoId,
                        segments = segments,
                        accentColorInt = accentColor.toArgb(),
                        onProgress = { pct ->
                            exportProgress = pct
                            exportStatusLabel = "Generando video con audio... ${(pct * 100).toInt()}%"
                        }
                    )
                    val ok = if (mp4File != null) {
                        if (saveToGallery) {
                            com.frito.music.utils.LyricVideoExporter.saveVideoToGallery(context, mp4File, title)
                        } else {
                            com.frito.music.utils.LyricVideoExporter.shareVideoFile(context, mp4File, title, artist)
                        }
                    } else false

                    showExportSheet = false
                    isShareSelectionMode = false
                    selectedLineIndices.clear()

                    val msg = when {
                        !ok -> "No se pudo generar el video de letra"
                        saveToGallery -> "Video guardado en Galería (Movies/FritoMusic)"
                        else -> null
                    }
                    if (msg != null) {
                        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                isExporting = false
                exportProgress = 0f
                exportStatusLabel = ""
                exportJob = null
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0C0C0E))
    ) {
        // 1. Fondo ambiental ultra-ligero con bokeh de la carátula
        LyricsAmbientBackdrop(albumArtUri = albumArtUri)

        // 2. Contenido Principal
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            // Tirador superior limpio estilo Apple Music
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(40.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.42f))
                        .clickable { onClose() }
                )
            }

            // ── BARRA SUPERIOR: Carátula + Título/Artista + Compartir inline + Cerrar (×) ──
            LyricsTopBar(
                title = title,
                artist = artist,
                albumArtUri = albumArtUri,
                onClose = onClose,
                canShare = hasShareableLyrics,
                isSelectionMode = isShareSelectionMode,
                selectedCount = selectedLineIndices.size,
                onShareClick = {
                    if (isShareSelectionMode) {
                        isShareSelectionMode = false
                        selectedLineIndices.clear()
                    } else {
                        val activeIdx = (lyricsState as? LyricsUiState.Success)
                            ?.lyrics?.lines
                            ?.takeIf { it.isNotEmpty() }
                            ?.indexOfLast { it.timestampMs <= effectivePositionMs }
                            ?.coerceAtLeast(0)
                        enterSelectionWithLine(activeIdx)
                    }
                }
            )

            Spacer(modifier = Modifier.height(4.dp))

            // ── CUERPO DE LAS LETRAS (con selección inline directamente sobre las líneas) ──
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
                                playbackSpeed = playbackSpeed,
                                isSelectionMode = isShareSelectionMode,
                                selectedIndices = selectedLineIndices,
                                onToggleSelectLine = ::toggleLineSelection,
                                onLongPressLine = { idx -> enterSelectionWithLine(idx) },
                                onTranslationStateChanged = { visible, translated ->
                                    isTranslationVisible = visible
                                    activeTranslatedLines = translated
                                }
                            )
                        } else if (!lyrics.plainLyrics.isNullOrBlank()) {
                            PlainLyricsContent(
                                plainLyrics = lyrics.plainLyrics,
                                source = lyrics.source,
                                isSelectionMode = isShareSelectionMode,
                                selectedIndices = selectedLineIndices,
                                onToggleSelectLine = ::toggleLineSelection,
                                onLongPressLine = { idx -> enterSelectionWithLine(idx) },
                                onTranslationStateChanged = { visible, translated ->
                                    isTranslationVisible = visible
                                    activeTranslatedLines = translated
                                }
                            )
                        } else {
                            EmptyLyricsState(onRefresh = onRefresh, accentColor = accentColor)
                        }
                    }
                }

                // ── Píldora flotante inferior estilo Apple Music: [ ✕ Cancelar ] [ ⬆ Compartir ] ──
                androidx.compose.animation.AnimatedVisibility(
                    visible = isShareSelectionMode && !showExportSheet,
                    enter = slideInVertically(initialOffsetY = { it / 2 }, animationSpec = tween(260)) + fadeIn(tween(200)),
                    exit = slideOutVertically(targetOffsetY = { it / 2 }, animationSpec = tween(200)) + fadeOut(tween(160)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 18.dp)
                ) {
                    ShareSelectionFloatingPill(
                        selectedCount = selectedLineIndices.size,
                        isSharing = isExporting,
                        onCancel = {
                            if (!isExporting) {
                                haptics.light()
                                isShareSelectionMode = false
                                selectedLineIndices.clear()
                            }
                        },
                        onShare = {
                            if (selectedLineIndices.isNotEmpty()) {
                                haptics.light()
                                showExportSheet = true
                            }
                        }
                    )
                }
            }
        }
    }

    // ── Hoja de Exportación: Imagen vs Video con Audio + Traducción + Guardar en Galería / Compartir ──
    if (showExportSheet && selectedLineIndices.isNotEmpty()) {
        val orderedIndices = remember(selectedLineIndices.toList()) { selectedLineIndices.sorted() }
        val previewLines = remember(orderedIndices, rawLinesForShare) {
            orderedIndices.mapNotNull { idx -> rawLinesForShare.getOrNull(idx)?.takeIf { it.isNotBlank() } }
        }
        val initialTranslations = remember(orderedIndices, activeTranslatedLines) {
            orderedIndices.map { idx -> activeTranslatedLines?.getOrNull(idx).orEmpty() }
        }
        var exportAsVideo by remember { mutableStateOf(false) }
        var includeTranslation by remember(isTranslationVisible) {
            mutableStateOf(isTranslationVisible && initialTranslations.any { it.isNotBlank() })
        }
        var sheetTranslations by remember(initialTranslations) { mutableStateOf(initialTranslations) }
        var isTranslatingOnDemand by remember { mutableStateOf(false) }

        val estimatedDurationSec = remember(orderedIndices, lyricsState, syncOffsetMs, durationMs) {
            val segs = buildTimedSegments(orderedIndices, sheetTranslations)
            if (segs.isEmpty()) 0 else {
                val ms = ((segs.last().endMs + 400L) - segs.first().startMs).coerceIn(2500L, 30_000L)
                (ms / 1000L).toInt()
            }
        }

        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                if (isExporting) cancelExport()
                showExportSheet = false
            },
            sheetState = sheetState,
            containerColor = Color(0xFF15151B),
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                // 1. Selector de formato: Imagen vs Video con Audio
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.07f))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val formats = listOf(
                        Triple(false, "Imagen", Icons.Rounded.Image),
                        Triple(true, "Video con audio", Icons.Rounded.Movie)
                    )
                    formats.forEach { (isVid, label, icon) ->
                        val active = exportAsVideo == isVid
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) Color.White else Color.Transparent)
                                .clickable(enabled = !isExporting) {
                                    haptics.tick()
                                    exportAsVideo = isVid
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = label,
                                tint = if (active) Color(0xFF141418) else Color.White.copy(alpha = 0.72f),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = label,
                                color = if (active) Color(0xFF141418) else Color.White.copy(alpha = 0.78f),
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }

                // 2. Vista previa en vivo de la tarjeta/video (estilo exacto del video de referencia)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    accentColor.copy(alpha = 0.34f),
                                    Color(0xFF1A171C)
                                )
                            )
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (exportAsVideo) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.14f))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Movie,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "MP4 HD • ~${estimatedDurationSec}s con audio sincronizado",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    previewLines.forEachIndexed { idx, line ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = line,
                                color = if (exportAsVideo && idx > 0) Color.White.copy(alpha = 0.55f) else Color.White,
                                fontSize = if (previewLines.size >= 5) 14.sp else 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                                lineHeight = if (previewLines.size >= 5) 18.sp else 21.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val tr = sheetTranslations.getOrNull(idx).orEmpty()
                            if (includeTranslation && tr.isNotBlank() && !tr.equals(line, ignoreCase = true)) {
                                Text(
                                    text = tr,
                                    color = if (exportAsVideo && idx > 0) Color.White.copy(alpha = 0.38f) else Color.White.copy(alpha = 0.78f),
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    // Pie con carátula + título + artista
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(Color.White.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (!albumArtUri.isNullOrBlank()) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context).data(albumArtUri).size(96).build(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(title, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(artist, color = Color.White.copy(alpha = 0.68f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("Frito Music", color = Color.White.copy(alpha = 0.65f), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // 3. Interruptor bilingüe: incluir traducción al español en la imagen o video
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Incluir traducción (Original + Español)",
                            color = Color.White,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (isTranslatingOnDemand) "Traduciendo líneas seleccionadas..." else "Muestra ambos idiomas al mismo tiempo",
                            color = Color.White.copy(alpha = 0.60f),
                            fontSize = 11.5.sp
                        )
                    }
                    if (isTranslatingOnDemand) {
                        CircularProgressIndicator(
                            color = accentColor,
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Switch(
                            checked = includeTranslation,
                            enabled = !isExporting,
                            onCheckedChange = { wantTranslation ->
                                if (!wantTranslation) {
                                    includeTranslation = false
                                } else if (sheetTranslations.any { it.isNotBlank() }) {
                                    includeTranslation = true
                                } else {
                                    // Traducir las frases seleccionadas al vuelo si aún no se había pulsado 文A
                                    shareScope.launch {
                                        isTranslatingOnDemand = true
                                        val translated = LyricsTranslator.translate(previewLines, targetLang = "es")
                                        sheetTranslations = translated
                                        isTranslatingOnDemand = false
                                        includeTranslation = true
                                    }
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = accentColor
                            )
                        )
                    }
                }
                }

                // 4. Barra de progreso durante la exportación de video/imagen
                if (isExporting) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = exportStatusLabel,
                                color = Color.White.copy(alpha = 0.88f),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "Cancelar",
                                color = Color(0xFFFF7A7A),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        haptics.light()
                                        cancelExport()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        LinearProgressIndicator(
                            progress = { exportProgress.coerceIn(0f, 1f) },
                            color = accentColor,
                            trackColor = Color.White.copy(alpha = 0.16f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                    }
                }

                // 5. Botones principales: Guardar en Galería + Compartir (WhatsApp / IG / otras apps)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.12f))
                            .clickable(enabled = !isExporting && !isTranslatingOnDemand) {
                                haptics.light()
                                runExport(
                                    asVideo = exportAsVideo,
                                    saveToGallery = true,
                                    includeTranslation = includeTranslation,
                                    extraTranslations = sheetTranslations
                                )
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "Guardar en galería",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Guardar",
                            color = Color.White,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (!isExporting) Color.White else Color.White.copy(alpha = 0.35f))
                            .clickable(enabled = !isExporting && !isTranslatingOnDemand) {
                                haptics.medium()
                                runExport(
                                    asVideo = exportAsVideo,
                                    saveToGallery = false,
                                    includeTranslation = includeTranslation,
                                    extraTranslations = sheetTranslations
                                )
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.IosShare,
                            contentDescription = "Compartir",
                            tint = Color(0xFF141418),
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            text = "Compartir",
                            color = Color(0xFF141418),
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

/**
 * Cápsula flotante translúcida estilo Apple Music para confirmar o cancelar
 * la selección de frases directamente sobre la letra en reproducción.
 */
@Composable
private fun ShareSelectionFloatingPill(
    selectedCount: Int,
    isSharing: Boolean,
    onCancel: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier
) {
    val canShareNow = selectedCount > 0 && !isSharing
    Surface(
        shape = RoundedCornerShape(30.dp),
        color = Color(0xE618181D),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
        shadowElevation = 18.dp,
        modifier = modifier.widthIn(min = 280.dp, max = 340.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Botón izquierdo: Cancelar
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .clip(RoundedCornerShape(23.dp))
                    .background(Color.White.copy(alpha = 0.11f))
                    .clickable(enabled = !isSharing, onClick = onCancel)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Cancelar",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Cancelar",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            }

            // Botón derecho: Compartir
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .clip(RoundedCornerShape(23.dp))
                    .background(
                        if (canShareNow) Color.White.copy(alpha = 0.90f)
                        else Color.White.copy(alpha = 0.22f)
                    )
                    .clickable(enabled = canShareNow, onClick = onShare)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
            ) {
                if (isSharing) {
                    CircularProgressIndicator(
                        color = Color(0xFF141418),
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.IosShare,
                        contentDescription = "Compartir",
                        tint = if (canShareNow) Color(0xFF141418) else Color.White.copy(alpha = 0.45f),
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (selectedCount > 0) "Compartir" else "Compartir",
                        color = if (canShareNow) Color(0xFF141418) else Color.White.copy(alpha = 0.45f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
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
 * Barra superior estilo Apple Music:
 * Miniatura de carátula + Título y Artista + botones circulares Compartir (inline) y Cerrar (×).
 */
@Composable
private fun LyricsTopBar(
    title: String,
    artist: String,
    albumArtUri: String?,
    onClose: () -> Unit,
    canShare: Boolean = false,
    isSelectionMode: Boolean = false,
    selectedCount: Int = 0,
    onShareClick: () -> Unit = {}
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Miniatura redondeada de la carátula
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            if (!albumArtUri.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(albumArtUri)
                        .size(120)
                        .crossfade(200)
                        .build(),
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.6f),
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        // Título + Artista (o contador de frases seleccionadas en modo compartir)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title.ifBlank { "Letra" },
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (isSelectionMode) {
                    "Selecciona frases ($selectedCount/$MAX_SHARE_LYRIC_LINES)"
                } else {
                    artist.ifBlank { "Letra sincronizada" }
                },
                color = if (isSelectionMode) Color.White.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.65f),
                fontSize = 13.sp,
                fontWeight = if (isSelectionMode) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Botón circular Compartir (entra/sale del modo selección inline)
        if (canShare) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(
                        if (isSelectionMode) Color.White.copy(alpha = 0.90f)
                        else Color.White.copy(alpha = 0.16f)
                    )
                    .clickable { onShareClick() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.IosShare,
                    contentDescription = "Seleccionar letra para compartir",
                    tint = if (isSelectionMode) Color(0xFF141418) else Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Botón circular Cerrar (×)
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.16f))
                .clickable { onClose() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Cerrar letra",
                tint = Color.White,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

/**
 * Contenido ultra-optimizado de letras sincronizadas con selección inline estilo Apple Music:
 * - Mantén pulsada cualquier línea (o toca el botón Compartir) para seleccionar frases
 *   directamente sobre la letra viva en tarjetas translúcidas.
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
    playbackSpeed: Float,
    isSelectionMode: Boolean,
    selectedIndices: List<Int>,
    onToggleSelectLine: (Int) -> Unit,
    onLongPressLine: (Int) -> Unit,
    onTranslationStateChanged: (Boolean, List<String>?) -> Unit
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
        onTranslationStateChanged(false, null)
    }

    LaunchedEffect(showTranslation, translatedLines) {
        onTranslationStateChanged(showTranslation, translatedLines)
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

    // Auto-resincronización tras 4 segundos de inactividad de scroll manual (pausada en modo selección)
    LaunchedEffect(userHasScrolledManually, isDragged, isSelectionMode) {
        if (!isSelectionMode && userHasScrolledManually && !isDragged) {
            delay(4000L)
            userHasScrolledManually = false
        }
    }

    LaunchedEffect(lines) {
        userHasScrolledManually = false
        listState.scrollToItem(0)
    }

    // Auto-scroll interpolado suave por píxeles (pausado mientras el usuario selecciona frases)
    LaunchedEffect(activeIndex, userHasScrolledManually, isSelectionMode) {
        if (!isSelectionMode && !userHasScrolledManually && activeIndex in lines.indices) {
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
            verticalArrangement = Arrangement.spacedBy(if (isSelectionMode) 10.dp else 4.dp),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = if (isSelectionMode) 14.dp else 140.dp,
                bottom = 160.dp
            )
        ) {
            itemsIndexed(
                items = lines,
                key = { index, line -> "$index-${line.timestampMs}" }
            ) { index, line ->
                val isActive = index == activeIndex
                val isPast = index < activeIndex
                val isSelectedForShare = selectedIndices.contains(index)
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
                    isSelectionMode = isSelectionMode,
                    isSelectedForShare = isSelectedForShare,
                    positionMsProvider = { smoothPositionMsState.longValue },
                    translatedText = translatedText,
                    showTranslation = showTranslation,
                    onClick = {
                        if (isSelectionMode) {
                            onToggleSelectLine(index)
                        } else {
                            onSeekTo(line.timestampMs)
                            userHasScrolledManually = false
                        }
                    },
                    onLongClick = {
                        if (!isSelectionMode) {
                            onLongPressLine(index)
                        } else {
                            onToggleSelectLine(index)
                        }
                    }
                )
            }
        }

        // Botón flotante para re-sincronizar tras scroll manual (oculto en modo selección)
        AnimatedVisibility(
            visible = userHasScrolledManually && !isSelectionMode,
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

        AnimatedVisibility(
            visible = !isSelectionMode,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            BottomFloatingControlBar(
                source = source,
                syncOffsetMs = syncOffsetMs,
                onOffsetChange = onOffsetChange,
                showTranslation = showTranslation,
                isTranslating = isTranslating,
                onToggleTranslation = onToggleTranslation
            )
        }
    }
}

/**
 * Fila unificada de letra:
 * - En modo normal: escala fluida por GPU + barrido karaoke a 60/120 FPS + mantén pulsado para compartir.
 * - En modo selección inline (estilo Apple Music): cada línea se convierte en tarjeta translúcida
 *   tocable; las seleccionadas iluminan su texto y elevan su cristal.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SyncedLyricLineRow(
    line: LyricLine,
    nextTimestampMs: Long,
    isActive: Boolean,
    isPast: Boolean,
    isSelectionMode: Boolean,
    isSelectedForShare: Boolean,
    positionMsProvider: () -> Long,
    translatedText: String?,
    showTranslation: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val lineScale by animateFloatAsState(
        targetValue = when {
            isSelectionMode -> 1.0f
            isActive -> 1.04f
            else -> 1.0f
        },
        animationSpec = spring(
            dampingRatio = 0.85f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "lyricLineScale"
    )
    val targetCardColor = when {
        isSelectionMode && isSelectedForShare -> Color.White.copy(alpha = 0.15f)
        isSelectionMode -> Color.White.copy(alpha = 0.055f)
        isActive -> Color.White.copy(alpha = 0.07f)
        else -> Color.Transparent
    }
    val animatedCardColor by animateColorAsState(
        targetValue = targetCardColor,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "lyricCardBg"
    )
    val rawText = line.text.ifBlank { "♪" }
    val cardShape = RoundedCornerShape(18.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = lineScale
                scaleY = lineScale
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .clip(cardShape)
            .background(animatedCardColor)
            .then(
                if (isSelectionMode && isSelectedForShare) {
                    Modifier.border(1.dp, Color.White.copy(alpha = 0.28f), cardShape)
                } else Modifier
            )
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(
                horizontal = 18.dp,
                vertical = if (isSelectionMode) 15.dp else 10.dp
            )
    ) {
        Column {
            if (isSelectionMode) {
                Text(
                    text = rawText,
                    color = if (isSelectedForShare) Color.White else Color.White.copy(alpha = 0.44f),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 32.sp,
                    letterSpacing = (-0.4).sp,
                    textAlign = TextAlign.Start
                )
            } else if (isActive) {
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
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = translatedText,
                    color = when {
                        isSelectionMode && isSelectedForShare -> Color.White.copy(alpha = 0.84f)
                        isSelectionMode -> Color.White.copy(alpha = 0.34f)
                        isActive -> Color(0xFF6EE7B7)
                        isPast -> Color(0xFF6EE7B7).copy(alpha = 0.55f)
                        else -> Color(0xFF6EE7B7).copy(alpha = 0.25f)
                    },
                    fontSize = if (isActive || isSelectionMode) 16.5.sp else 15.sp,
                    fontWeight = if (isActive || isSelectedForShare) FontWeight.SemiBold else FontWeight.Normal,
                    lineHeight = if (isActive || isSelectionMode) 22.sp else 20.sp,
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
 * Fallback de texto plano con soporte real de traducción y selección inline estilo Apple Music.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlainLyricsContent(
    plainLyrics: String,
    source: String,
    isSelectionMode: Boolean,
    selectedIndices: List<Int>,
    onToggleSelectLine: (Int) -> Unit,
    onLongPressLine: (Int) -> Unit,
    onTranslationStateChanged: (Boolean, List<String>?) -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val plainLines = remember(plainLyrics) { plainLyrics.lines() }
    var translatedLines by remember(plainLyrics) { mutableStateOf<List<String>?>(null) }
    var isTranslating by remember { mutableStateOf(false) }
    var showTranslation by remember { mutableStateOf(false) }

    LaunchedEffect(plainLyrics) {
        onTranslationStateChanged(false, null)
    }

    LaunchedEffect(showTranslation, translatedLines) {
        onTranslationStateChanged(showTranslation, translatedLines)
    }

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
            verticalArrangement = Arrangement.spacedBy(if (isSelectionMode) 10.dp else 6.dp),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 150.dp)
        ) {
            items(plainLines.size) { index ->
                val line = plainLines[index]
                val translated = translatedLines?.getOrNull(index)
                if (line.isBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                } else {
                    val isSelected = selectedIndices.contains(index)
                    val cardShape = RoundedCornerShape(18.dp)
                    val bgColor by animateColorAsState(
                        targetValue = when {
                            isSelectionMode && isSelected -> Color.White.copy(alpha = 0.15f)
                            isSelectionMode -> Color.White.copy(alpha = 0.055f)
                            else -> Color.Transparent
                        },
                        animationSpec = tween(200),
                        label = "plainLyricBg"
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(cardShape)
                            .background(bgColor)
                            .then(
                                if (isSelectionMode && isSelected) {
                                    Modifier.border(1.dp, Color.White.copy(alpha = 0.28f), cardShape)
                                } else Modifier
                            )
                            .combinedClickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { if (isSelectionMode) onToggleSelectLine(index) },
                                onLongClick = {
                                    if (!isSelectionMode) onLongPressLine(index)
                                    else onToggleSelectLine(index)
                                }
                            )
                            .padding(
                                horizontal = if (isSelectionMode) 18.dp else 8.dp,
                                vertical = if (isSelectionMode) 14.dp else 4.dp
                            )
                    ) {
                        Text(
                            text = line,
                            color = when {
                                isSelectionMode && isSelected -> Color.White
                                isSelectionMode -> Color.White.copy(alpha = 0.44f)
                                else -> Color.White.copy(alpha = 0.90f)
                            },
                            fontSize = if (isSelectionMode) 22.sp else 20.sp,
                            lineHeight = 30.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        if (showTranslation && !translated.isNullOrBlank() && translated != line) {
                            Spacer(modifier = Modifier.height(5.dp))
                            Text(
                                text = translated,
                                color = when {
                                    isSelectionMode && isSelected -> Color.White.copy(alpha = 0.84f)
                                    isSelectionMode -> Color.White.copy(alpha = 0.34f)
                                    else -> Color(0xFF6EE7B7)
                                },
                                fontSize = 15.5.sp,
                                lineHeight = 22.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = !isSelectionMode,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            BottomFloatingControlBar(
                source = source,
                syncOffsetMs = 0L,
                onOffsetChange = {},
                showTranslation = showTranslation,
                isTranslating = isTranslating,
                onToggleTranslation = onToggleTranslation,
                showSyncControls = false
            )
        }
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
