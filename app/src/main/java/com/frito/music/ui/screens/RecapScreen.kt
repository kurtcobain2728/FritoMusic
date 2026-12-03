package com.frito.music.ui.screens

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.frito.music.data.repository.RecapEligibility
import com.frito.music.data.repository.RecapManager
import com.frito.music.data.repository.RecapPeriod
import com.frito.music.data.repository.RecapSummary
import com.frito.music.data.repository.TopArtistStat
import com.frito.music.data.repository.TopSongStat
import com.frito.music.ui.theme.AppColors
import com.frito.music.ui.theme.Glassmorphism
import com.frito.music.ui.theme.LocalAppColors
import com.frito.music.ui.theme.glowShadow
import com.frito.music.ui.theme.rememberAppHaptics
import com.frito.music.ui.theme.textColorForBackground
import com.frito.music.utils.ImageUtils
import com.frito.music.utils.RecapCardGenerator
import com.frito.music.utils.RecapSlideCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun RecapScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    val isDark = appColors.isDark
    val haptics = rememberAppHaptics()
    val scope = rememberCoroutineScope()

    var selectedPeriod by remember { mutableStateOf(RecapPeriod.DAILY) }
    val events by RecapManager.events.collectAsState()
    val eligibilityVersion by RecapManager.eligibilityVersion.collectAsState()

    val eligibility = remember(selectedPeriod, events, eligibilityVersion) {
        RecapManager.getEligibility(selectedPeriod)
    }
    val summary = remember(selectedPeriod, events) {
        RecapManager.getSummary(selectedPeriod)
    }

    var isGeneratingSlides by remember { mutableStateOf(false) }
    var activeSlides by remember { mutableStateOf<List<RecapSlideCard>>(emptyList()) }
    var activePresentationPeriod by remember { mutableStateOf(RecapPeriod.DAILY) }
    var showStoryViewer by remember { mutableStateOf(false) }

    fun launchStoryViewer(targetSummary: RecapSummary, period: RecapPeriod) {
        if (isGeneratingSlides) return
        scope.launch {
            isGeneratingSlides = true
            try {
                val slides = RecapCardGenerator.generateRecapSlides(
                    context = context,
                    summary = targetSummary,
                    accentColorInt = appColors.accent.toArgb()
                )
                if (slides.isNotEmpty()) {
                    activeSlides = slides
                    activePresentationPeriod = period
                    showStoryViewer = true
                } else {
                    Toast.makeText(context, "No se pudo generar la presentación del Recap", Toast.LENGTH_SHORT).show()
                }
            } finally {
                isGeneratingSlides = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .background(Color.Transparent)
    ) {
        // Barra Superior
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f))
                    .clickable { onBack() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Atrás",
                    tint = appColors.textPrimary,
                    modifier = Modifier.size(24.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column {
                Text(
                    text = "Recap Musical",
                    color = appColors.textPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.5).sp
                )
                Text(
                    text = "Presentaciones en tarjetas para tus Stories",
                    color = appColors.textSecondary,
                    fontSize = 12.sp
                )
            }
        }

        // Selector de Período (Diario, Mensual, Anual)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(if (isDark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.04f))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            PeriodTabItem(
                title = "Diario",
                selected = selectedPeriod == RecapPeriod.DAILY,
                onClick = {
                    haptics.tick()
                    selectedPeriod = RecapPeriod.DAILY
                },
                modifier = Modifier.weight(1f),
                appColors = appColors
            )
            PeriodTabItem(
                title = "Mensual",
                selected = selectedPeriod == RecapPeriod.MONTHLY,
                onClick = {
                    haptics.tick()
                    selectedPeriod = RecapPeriod.MONTHLY
                },
                modifier = Modifier.weight(1f),
                appColors = appColors
            )
            PeriodTabItem(
                title = "Anual",
                selected = selectedPeriod == RecapPeriod.ANNUAL,
                onClick = {
                    haptics.tick()
                    selectedPeriod = RecapPeriod.ANNUAL
                },
                modifier = Modifier.weight(1f),
                appColors = appColors
            )
        }

        AnimatedContent(
            targetState = Pair(summary, eligibility),
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "recapContent"
        ) { (currentSummary, currentEligibility) ->
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. Tarjeta Generadora Principal con Cuenta Regresiva Real y Botón Grande
                item {
                    RecapGeneratorHeroCard(
                        period = currentSummary.period,
                        summary = currentSummary,
                        eligibility = currentEligibility,
                        isGenerating = isGeneratingSlides,
                        onGenerateClick = {
                            haptics.medium()
                            val generated = RecapManager.generateAndLockRecap(currentSummary.period)
                            if (generated != null) {
                                launchStoryViewer(generated, currentSummary.period)
                            } else {
                                Toast.makeText(context, currentEligibility.statusDetail, Toast.LENGTH_SHORT).show()
                            }
                        },
                        onViewLastClick = {
                            haptics.light()
                            val saved = RecapManager.getLastSavedSummary(currentSummary.period)
                            if (saved != null) {
                                launchStoryViewer(saved, currentSummary.period)
                            }
                        }
                    )
                }

                // 2. Tarjeta de Actividad en vivo del período
                item {
                    LiveStatsSummaryCard(summary = currentSummary)
                }

                // 3. Tarjeta de Artista Top
                if (currentSummary.topArtists.isNotEmpty()) {
                    val topArtist = currentSummary.topArtists.first()
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(appColors.surface)
                                .border(
                                    width = 1.dp,
                                    color = Color.White.copy(alpha = if (isDark) 0.08f else 0.12f),
                                    shape = RoundedCornerShape(20.dp)
                                )
                                .padding(18.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(CircleShape)
                                        .background(
                                            Brush.linearGradient(
                                                colors = listOf(
                                                    appColors.accent,
                                                    Glassmorphism.emeraldAccent
                                                )
                                            )
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (!topArtist.artworkUri.isNullOrBlank()) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data(ImageUtils.highRes(topArtist.artworkUri))
                                                .crossfade(true)
                                                .build(),
                                            contentDescription = topArtist.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Person,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(36.dp)
                                        )
                                    }
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(appColors.accent.copy(alpha = 0.15f))
                                            .padding(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "TU ARTISTA TOP",
                                            color = appColors.accent,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 1.sp
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = topArtist.name,
                                        color = appColors.textPrimary,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${topArtist.playCount} canciones reproducidas (${topArtist.minutesPlayed} min)",
                                        color = appColors.textSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. Sección: Top Canciones
                item {
                    Text(
                        text = "Tus Canciones Más Escuchadas",
                        color = appColors.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                if (currentSummary.topSongs.isEmpty()) {
                    item {
                        Text(
                            text = "Aún no hay reproducciones registradas para este período.",
                            color = appColors.textSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                } else {
                    itemsIndexed(
                        currentSummary.topSongs,
                        key = { index, song -> "top_song_${song.title}_${song.artist}_$index" }
                    ) { index, song ->
                        TopSongRow(rank = index + 1, song = song, appColors = appColors)
                    }
                }

                // 5. Sección: Top Artistas
                item {
                    Text(
                        text = "Tus Artistas Principales",
                        color = appColors.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }

                if (currentSummary.topArtists.isEmpty()) {
                    item {
                        Text(
                            text = "Aún no hay suficientes datos de artistas.",
                            color = appColors.textSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                } else {
                    itemsIndexed(
                        currentSummary.topArtists,
                        key = { index, artist -> "top_artist_${artist.name}_$index" }
                    ) { index, artist ->
                        TopArtistRow(rank = index + 1, artist = artist, appColors = appColors)
                    }
                }

                item {
                    Spacer(modifier = Modifier.navigationBarsPadding().height(20.dp))
                }
            }
        }
    }

    if (showStoryViewer && activeSlides.isNotEmpty()) {
        RecapStoryViewerDialog(
            slides = activeSlides,
            period = activePresentationPeriod,
            onDismiss = { showStoryViewer = false }
        )
    }
}

@Composable
private fun RecapGeneratorHeroCard(
    period: RecapPeriod,
    summary: RecapSummary,
    eligibility: RecapEligibility,
    isGenerating: Boolean,
    onGenerateClick: () -> Unit,
    onViewLastClick: () -> Unit
) {
    val (gradColors, periodAccent, badgeLabel, buttonLabel) = when (period) {
        RecapPeriod.DAILY -> listOf(
            Color(0xFF0E3A2A), Color(0xFF132420)
        ) to Color(0xFF22D376) withLabels ("RECAP DIARIO" to "Generar Recap Diario")
        RecapPeriod.MONTHLY -> listOf(
            Color(0xFF231842), Color(0xFF15192B)
        ) to Color(0xFFA78BFA) withLabels ("RECAP MENSUAL" to "Generar Recap Mensual")
        RecapPeriod.ANNUAL -> listOf(
            Color(0xFF3E2212), Color(0xFF1F161A)
        ) to Color(0xFFFBBF24) withLabels ("RECAP ANUAL" to "Generar Recap Anual")
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .glowShadow(
                color = periodAccent,
                alpha = if (eligibility.canGenerate) 0.30f else 0.14f,
                blurRadius = 24.dp,
                offsetY = 6.dp,
                shape = RoundedCornerShape(24.dp)
            )
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(colors = gradColors))
            .border(
                width = 1.dp,
                color = periodAccent.copy(alpha = if (eligibility.canGenerate) 0.50f else 0.25f),
                shape = RoundedCornerShape(24.dp)
            )
            .padding(20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = periodAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = badgeLabel,
                        color = periodAccent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.2.sp
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(periodAccent.copy(alpha = 0.18f))
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = summary.periodLabel.ifBlank { "En curso" },
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Bloque visible de cuenta regresiva encima del botón
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.26f))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (eligibility.canGenerate) Icons.Rounded.AutoAwesome else Icons.Rounded.Schedule,
                        contentDescription = null,
                        tint = if (eligibility.canGenerate) periodAccent else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = eligibility.statusHeadline,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-0.3).sp
                    )
                }

                Text(
                    text = eligibility.statusDetail,
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp
                )

                if (eligibility.requiredDays > 1 || eligibility.daysRemaining > 0) {
                    val progress = (eligibility.elapsedDays.toFloat() / eligibility.requiredDays.coerceAtLeast(1).toFloat())
                        .coerceIn(0f, 1f)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(
                            progress = { progress },
                            color = periodAccent,
                            trackColor = Color.White.copy(alpha = 0.16f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Progreso: ${eligibility.elapsedDays} / ${eligibility.requiredDays} ${if (eligibility.requiredDays == 1) "día" else "días"}",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                            if (eligibility.daysRemaining > 0) {
                                Text(
                                    text = if (eligibility.daysRemaining == 1) "Falta 1 día" else "Faltan ${eligibility.daysRemaining} días",
                                    color = periodAccent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Botón principal grande
            Button(
                onClick = onGenerateClick,
                enabled = eligibility.canGenerate && !isGenerating,
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = periodAccent,
                    contentColor = Color(0xFF0C1110),
                    disabledContainerColor = Color.White.copy(alpha = 0.10f),
                    disabledContentColor = Color.White.copy(alpha = 0.45f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                if (isGenerating) {
                    CircularProgressIndicator(
                        color = Color.White,
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.5.dp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Creando presentación...",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                } else {
                    Icon(
                        imageVector = if (eligibility.canGenerate) Icons.Rounded.AutoAwesome else Icons.Rounded.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = buttonLabel,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            // Acceso rápido a la última presentación generada sin reiniciar la espera
            if (eligibility.hasSavedSnapshot) {
                OutlinedButton(
                    onClick = onViewLastClick,
                    enabled = !isGenerating,
                    shape = RoundedCornerShape(14.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, periodAccent.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Ver último Recap generado",
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

private data class HeroThemeMeta(
    val gradColors: List<Color>,
    val accent: Color,
    val badge: String,
    val buttonText: String
)

private infix fun Pair<List<Color>, Color>.withLabels(labels: Pair<String, String>): HeroThemeMeta =
    HeroThemeMeta(first, second, labels.first, labels.second)

@Composable
private fun LiveStatsSummaryCard(summary: RecapSummary) {
    val appColors = LocalAppColors.current
    val isDark = appColors.isDark
    val windowLabel = when (summary.period) {
        RecapPeriod.DAILY -> "Hoy"
        RecapPeriod.MONTHLY -> "Últimos 30 días"
        RecapPeriod.ANNUAL -> "Últimos 365 días"
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(appColors.surface)
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = if (isDark) 0.08f else 0.12f),
                shape = RoundedCornerShape(20.dp)
            )
            .padding(18.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "ACTIVIDAD REGISTRADA ($windowLabel)",
                    color = appColors.textSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = "${summary.totalMinutes} min",
                    color = appColors.accent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MiniMetricBox(
                    label = "Reproducciones",
                    value = "${summary.totalPlays}",
                    appColors = appColors,
                    modifier = Modifier.weight(1f)
                )
                MiniMetricBox(
                    label = "Pistas únicas",
                    value = "${summary.uniqueTracksCount}",
                    appColors = appColors,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecapStoryViewerDialog(
    slides: List<RecapSlideCard>,
    period: RecapPeriod,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val haptics = rememberAppHaptics()
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(pageCount = { slides.size })
    var isActionBusy by remember { mutableStateOf(false) }

    val periodName = when (period) {
        RecapPeriod.DAILY -> "Diario"
        RecapPeriod.MONTHLY -> "Mensual"
        RecapPeriod.ANNUAL -> "Anual"
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler(enabled = true) { onDismiss() }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0A0A0E))
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Indicador de progreso estilo Stories + título de tarjeta + cerrar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                slides.indices.forEach { idx ->
                    val active = idx <= pagerState.currentPage
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                if (active) Color.White else Color.White.copy(alpha = 0.25f)
                            )
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val currentSlide = slides.getOrNull(pagerState.currentPage)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Recap $periodName • ${pagerState.currentPage + 1}/${slides.size}",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = currentSlide?.title.orEmpty(),
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Cerrar",
                        tint = Color.White
                    )
                }
            }

            // 2. Pager central con tap izquierda/derecha y swipe nativo
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    beyondBoundsPageCount = 1
                ) { page ->
                    val slide = slides[page]
                    val decodedBitmap: ImageBitmap? by produceState<ImageBitmap?>(initialValue = null, slide.file.absolutePath) {
                        value = withContext(Dispatchers.IO) {
                            runCatching {
                                BitmapFactory.decodeFile(slide.file.absolutePath)?.asImageBitmap()
                            }.getOrNull()
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .aspectRatio(9f / 16f, matchHeightConstraintsFirst = true)
                                .clip(RoundedCornerShape(22.dp))
                                .background(Color(0xFF14141A))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(22.dp))
                                .pointerInput(slides.size, page) {
                                    detectTapGestures { offset ->
                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        if (offset.x < w * 0.30f && page > 0) {
                                            scope.launch { pagerState.animateScrollToPage(page - 1) }
                                        } else if (offset.x > w * 0.68f && page < slides.lastIndex) {
                                            scope.launch { pagerState.animateScrollToPage(page + 1) }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            val bmp = decodedBitmap
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = slide.title,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                CircularProgressIndicator(color = Color.White)
                            }
                        }
                    }
                }
            }

            // 3. Dos botones fijos abajo para la diapositiva visible: Descargar + Subir a Story
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val activeSlide = slides.getOrNull(pagerState.currentPage)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.14f))
                        .clickable(
                            enabled = !isActionBusy && activeSlide != null,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            val slide = activeSlide ?: return@clickable
                            haptics.light()
                            scope.launch {
                                isActionBusy = true
                                val saved = RecapCardGenerator.saveSlideToGallery(
                                    context = context,
                                    imageFile = slide.file,
                                    slideTitle = slide.title
                                )
                                isActionBusy = false
                                val msg = if (saved) {
                                    "Imagen guardada en Galería (Pictures/FritoMusic)"
                                } else {
                                    "No se pudo guardar la imagen"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = "Descargar",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Descargar",
                        color = Color.White,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White)
                        .clickable(
                            enabled = !isActionBusy && activeSlide != null,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            val slide = activeSlide ?: return@clickable
                            haptics.medium()
                            scope.launch {
                                isActionBusy = true
                                val shared = RecapCardGenerator.shareSlideToStory(
                                    context = context,
                                    imageFile = slide.file,
                                    periodName = periodName
                                )
                                isActionBusy = false
                                if (!shared) {
                                    Toast.makeText(context, "No se pudo abrir el selector para compartir", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.IosShare,
                        contentDescription = "Subir a Story",
                        tint = Color(0xFF111116),
                        modifier = Modifier.size(19.dp)
                    )
                    Text(
                        text = "Subir a Story",
                        color = Color(0xFF111116),
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun PeriodTabItem(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    appColors: AppColors
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) appColors.accent
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            color = if (selected) textColorForBackground(appColors.accent) else appColors.textSecondary,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun MiniMetricBox(
    label: String,
    value: String,
    appColors: AppColors,
    modifier: Modifier = Modifier
) {
    val isDark = appColors.isDark
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (isDark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.04f))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Column {
            Text(
                text = value,
                color = appColors.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = label,
                color = appColors.textSecondary,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun TopSongRow(
    rank: Int,
    song: TopSongStat,
    appColors: AppColors
) {
    val context = LocalContext.current
    val rankColor = when (rank) {
        1 -> Color(0xFFFFD700)
        2 -> Color(0xFFC0C0C0)
        3 -> Color(0xFFCD7F32)
        else -> appColors.textSecondary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(appColors.surface)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "#$rank",
            color = rankColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.width(32.dp)
        )

        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(appColors.background),
            contentAlignment = Alignment.Center
        ) {
            if (!song.albumUri.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(ImageUtils.highRes(song.albumUri))
                        .crossfade(true)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = appColors.textSecondary.copy(alpha = 0.5f),
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                color = appColors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = song.artist,
                color = appColors.textSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "${song.playCount}x",
                color = appColors.accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "${song.minutesPlayed} min",
                color = appColors.textSecondary,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun TopArtistRow(
    rank: Int,
    artist: TopArtistStat,
    appColors: AppColors
) {
    val context = LocalContext.current
    val rankColor = when (rank) {
        1 -> Color(0xFFFFD700)
        2 -> Color(0xFFC0C0C0)
        3 -> Color(0xFFCD7F32)
        else -> appColors.textSecondary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(appColors.surface)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "#$rank",
            color = rankColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.width(32.dp)
        )

        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(appColors.accent.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) {
            if (!artist.artworkUri.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(ImageUtils.highRes(artist.artworkUri))
                        .crossfade(true)
                        .build(),
                    contentDescription = artist.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = null,
                    tint = appColors.accent,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = artist.name,
                color = appColors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${artist.playCount} reproducciones",
                color = appColors.textSecondary,
                fontSize = 12.sp
            )
        }

        Text(
            text = "${artist.percentage}%",
            color = appColors.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
