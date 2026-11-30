package com.frito.music.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.frito.music.ui.theme.Glassmorphism
import com.frito.music.ui.theme.LocalAppColors
import com.frito.music.ui.theme.glowShadow
import com.frito.music.ui.theme.rememberAppHaptics
import com.frito.music.utils.resize
import com.music.innertube.models.AlbumItem
import com.music.innertube.models.ArtistItem
import com.music.innertube.models.SongItem
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private data class OrbitalRenderCard<T>(
    val index: Int,
    val item: T,
    val x: Float,
    val y: Float,
    val scale: Float,
    val rotY: Float,
    val rotZ: Float,
    val depth: Float
)

@Composable
private fun <T> BenchoOrbitalCarousel(
    items: List<T>,
    itemKey: (Int, T) -> Any,
    headerTitle: String?,
    headerSeeAllText: String? = null,
    onSeeAll: (() -> Unit)? = null,
    orbitRadius: Dp,
    leanHeight: Dp,
    backScale: Float,
    pullDistance: Dp,
    stageHeight: Dp,
    cardWidth: Dp,
    cardHeight: Dp,
    cardShape: Shape,
    cardAngles: List<Float> = emptyList(),
    bobDurationMs: Int = 4800,
    bobAmplitudePx: Float = 9f,
    bobPhaseMultiplier: Double = 1.3,
    isArtistMode: Boolean = false,
    onCardClick: (T) -> Unit,
    cardContent: @Composable BoxScope.(item: T, isFront: Boolean) -> Unit,
    bottomBar: @Composable (currentIndex: Int, currentItem: T, glideTo: (Int) -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return

    val appColors = LocalAppColors.current
    val haptics = rememberAppHaptics()
    val coroutineScope = rememberCoroutineScope()
    val isDark = appColors.isDark

    val turnAnim = remember(items.size) { Animatable(0f) }
    val maxTurn = (items.size - 1).coerceAtLeast(0).toFloat()

    val infiniteTransition = rememberInfiniteTransition(label = "orbitalBob")
    val bobProgressState = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(bobDurationMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbitalBobProgress"
    )

    val currentIndex by remember(items.size) {
        derivedStateOf { turnAnim.value.roundToInt().coerceIn(0, items.size - 1) }
    }
    val currentItem = items[currentIndex]

    val glideTo: (Int) -> Unit = { target ->
        val clamped = target.coerceIn(0, items.size - 1).toFloat()
        coroutineScope.launch {
            turnAnim.animateTo(
                targetValue = clamped,
                animationSpec = tween(420, easing = FastOutSlowInEasing)
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        if (headerTitle != null || onSeeAll != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (headerTitle != null) {
                    Text(
                        text = headerTitle,
                        color = appColors.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
                if (onSeeAll != null && headerSeeAllText != null) {
                    Text(
                        text = headerSeeAllText,
                        color = Glassmorphism.emeraldAccent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                haptics.light()
                                onSeeAll()
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }

        val density = LocalDensity.current
        val orbitPx = with(density) { orbitRadius.toPx() }
        val leanPx = with(density) { leanHeight.toPx() }
        val pullPx = with(density) { pullDistance.toPx() }

        var isDragging by remember { mutableStateOf(false) }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(stageHeight)
                .pointerInput(items.size) {
                    var dragStartTurn = 0f
                    var dragStartX = 0f

                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            dragStartX = offset.x
                            dragStartTurn = turnAnim.value
                        },
                        onHorizontalDrag = { change, _ ->
                            val totalDx = change.position.x - dragStartX
                            val rawTurn = dragStartTurn - (totalDx / pullPx)
                            val clampedTurn = rawTurn.coerceIn(0f, maxTurn)
                            coroutineScope.launch {
                                turnAnim.snapTo(clampedTurn)
                            }
                        },
                        onDragEnd = {
                            isDragging = false
                            val target = turnAnim.value.roundToInt().coerceIn(0, items.size - 1)
                            haptics.tick()
                            glideTo(target)
                        },
                        onDragCancel = {
                            isDragging = false
                            val target = turnAnim.value.roundToInt().coerceIn(0, items.size - 1)
                            glideTo(target)
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            val turn = turnAnim.value
            val visibleCards = ArrayList<OrbitalRenderCard<T>>(6)

            for (i in items.indices) {
                val diff = i - turn
                if (abs(diff) > 2.3f) continue

                val th = diff * ((2f * PI.toFloat()) / 5.0f)
                val depth = ((cos(th) + 1.0f) / 2.0f).coerceIn(0f, 1f)

                val x = sin(th) * orbitPx
                val y = -(1.0f - depth) * leanPx
                val s = backScale + (1.0f - backScale) * depth
                val rotY = -sin(th) * 22.0f
                val baseAngle = if (cardAngles.isNotEmpty()) cardAngles[i % cardAngles.size] else 0f
                val rotZ = baseAngle * (1.0f - depth * 0.45f)

                visibleCards.add(
                    OrbitalRenderCard(
                        index = i,
                        item = items[i],
                        x = x,
                        y = y,
                        scale = s,
                        rotY = rotY,
                        rotZ = rotZ,
                        depth = depth
                    )
                )
            }

            visibleCards.forEach { card ->
                key(itemKey(card.index, card.item)) {
                    val isFront = abs(card.index - turn) < 0.45f
                    Box(
                        modifier = Modifier
                            .zIndex(card.depth)
                            .graphicsLayer {
                                cameraDistance = 16f * density.density
                                val bobY = if (isDragging) 0f else sin(bobProgressState.value.toDouble() + card.index * bobPhaseMultiplier).toFloat() * bobAmplitudePx
                                translationX = card.x
                                translationY = card.y + bobY
                                scaleX = card.scale
                                scaleY = card.scale
                                rotationY = card.rotY
                                rotationZ = card.rotZ
                            }
                            .size(width = cardWidth, height = cardHeight)
                            .glowShadow(
                                color = Color.Black,
                                alpha = if (isDark) 0.50f else if (isArtistMode) 0.16f else 0.18f,
                                blurRadius = if (isFront) 24.dp else if (isArtistMode) 12.dp else 14.dp,
                                offsetY = 8.dp,
                                shape = cardShape
                            )
                            .clip(cardShape)
                            .background(appColors.surface)
                            .border(
                                width = if (isArtistMode && isFront) 2.dp else 1.2.dp,
                                color = if (isFront) {
                                    if (isArtistMode) Glassmorphism.emeraldAccent
                                    else Glassmorphism.emeraldAccent.copy(alpha = 0.50f)
                                } else {
                                    Color.White.copy(alpha = if (isDark) 0.12f else 0.20f)
                                },
                                shape = cardShape
                            )
                            .clickable {
                                if (isFront) {
                                    if (isArtistMode) haptics.light() else haptics.medium()
                                    onCardClick(card.item)
                                } else {
                                    haptics.light()
                                    glideTo(card.index)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        cardContent(card.item, isFront)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        bottomBar(currentIndex, currentItem, glideTo)
    }
}

@Composable
private fun OrbitalBottomControlsCard(
    currentIndex: Int,
    itemCount: Int,
    title: String,
    subtitle: String,
    playContentDescription: String,
    onPlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit
) {
    val appColors = LocalAppColors.current
    val isDark = appColors.isDark

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (isDark) Color(0x991E1E22) else Color(0xE6F5F5F7))
            .border(
                width = 1.dp,
                color = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f),
                shape = RoundedCornerShape(16.dp)
            )
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onPrev,
                enabled = currentIndex > 0,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBackIos,
                    contentDescription = "Anterior",
                    tint = if (currentIndex > 0) appColors.textPrimary else appColors.textSecondary.copy(alpha = 0.3f),
                    modifier = Modifier.size(16.dp)
                )
            }

            Spacer(modifier = Modifier.width(6.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = appColors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = appColors.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .size(38.dp)
                    .glowShadow(
                        color = Glassmorphism.emeraldAccent,
                        alpha = 0.38f,
                        blurRadius = 10.dp,
                        offsetY = 3.dp,
                        shape = CircleShape
                    )
                    .clip(CircleShape)
                    .background(Glassmorphism.emeraldAccent)
                    .clickable(onClick = onPlay),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = playContentDescription,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }

            Spacer(modifier = Modifier.width(6.dp))

            IconButton(
                onClick = onNext,
                enabled = currentIndex < itemCount - 1,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                    contentDescription = "Siguiente",
                    tint = if (currentIndex < itemCount - 1) appColors.textPrimary else appColors.textSecondary.copy(alpha = 0.3f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/**
 * Carrusel 3D orbital tipo tornamesa inspirado en Carousel de bencho.dev / Flutter.
 */
@Composable
fun BenchoCarousel(
    songs: List<SongItem>,
    onPlaySong: (SongItem, List<SongItem>) -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    isVideo: Boolean = false,
    onSeeAll: (() -> Unit)? = null
) {
    val haptics = rememberAppHaptics()
    val appColors = LocalAppColors.current
    val context = LocalContext.current

    BenchoOrbitalCarousel(
        items = songs,
        itemKey = { index, item -> "song_${item.id}_$index" },
        headerTitle = title,
        headerSeeAllText = if (onSeeAll != null) "Ver más" else null,
        onSeeAll = onSeeAll,
        orbitRadius = 115.dp,
        leanHeight = 26.dp,
        backScale = 0.68f,
        pullDistance = 140.dp,
        stageHeight = 240.dp,
        cardWidth = 145.dp,
        cardHeight = 200.dp,
        cardShape = RoundedCornerShape(20.dp),
        cardAngles = remember { listOf(-3.8f, 2.4f, -1.8f, 3.2f, 1.2f) },
        bobDurationMs = 4800,
        bobAmplitudePx = 10f,
        bobPhaseMultiplier = 1.4,
        onCardClick = { song -> onPlaySong(song, songs) },
        cardContent = { song, isFront ->
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = null,
                tint = appColors.textSecondary.copy(alpha = 0.35f),
                modifier = Modifier.size(64.dp).align(Alignment.Center)
            )
            val thumbUrl = song.thumbnail
            val req = remember(thumbUrl, context) {
                ImageRequest.Builder(context)
                    .data(thumbUrl.resize(width = 250))
                    .crossfade(200)
                    .build()
            }
            AsyncImage(
                model = req,
                contentDescription = song.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            if (isVideo) {
                Surface(
                    color = Color(0xCC000000),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.padding(8.dp).align(Alignment.TopStart)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = Glassmorphism.emeraldAccent,
                            modifier = Modifier.size(10.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = "VIDEO",
                            color = Color.White,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            if (isFront) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(Glassmorphism.emeraldAccent)
                            .glowShadow(
                                color = Glassmorphism.emeraldAccent,
                                alpha = 0.45f,
                                blurRadius = 14.dp,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Reproducir",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }
        },
        bottomBar = { currentIndex, currentSong, glideTo ->
            OrbitalBottomControlsCard(
                currentIndex = currentIndex,
                itemCount = songs.size,
                title = currentSong.title,
                subtitle = currentSong.artists.joinToString(", ") { it.name }.ifBlank { "Stream" },
                playContentDescription = "Reproducir",
                onPlay = {
                    haptics.medium()
                    onPlaySong(currentSong, songs)
                },
                onPrev = {
                    if (currentIndex > 0) {
                        haptics.light()
                        glideTo(currentIndex - 1)
                    }
                },
                onNext = {
                    if (currentIndex < songs.size - 1) {
                        haptics.light()
                        glideTo(currentIndex + 1)
                    }
                }
            )
        },
        modifier = modifier
    )
}

/**
 * Carrusel 3D orbital tipo tornamesa para Artistas recomendados.
 */
@Composable
fun BenchoArtistCarousel(
    artists: List<ArtistItem>,
    onArtistClick: (String) -> Unit,
    onSeeAllArtists: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null
) {
    val haptics = rememberAppHaptics()
    val appColors = LocalAppColors.current
    val isDark = appColors.isDark
    val context = LocalContext.current

    BenchoOrbitalCarousel(
        items = artists,
        itemKey = { index, item -> "artist_${item.id}_$index" },
        headerTitle = title ?: "Artistas para ti",
        headerSeeAllText = "Ver todo",
        onSeeAll = onSeeAllArtists,
        orbitRadius = 110.dp,
        leanHeight = 24.dp,
        backScale = 0.70f,
        pullDistance = 150.dp,
        stageHeight = 200.dp,
        cardWidth = 130.dp,
        cardHeight = 130.dp,
        cardShape = CircleShape,
        bobDurationMs = 5200,
        bobAmplitudePx = 8f,
        bobPhaseMultiplier = 1.3,
        isArtistMode = true,
        onCardClick = { artist -> onArtistClick(artist.id) },
        cardContent = { artist, _ ->
            Icon(
                imageVector = Icons.Default.Person,
                contentDescription = null,
                tint = appColors.textSecondary.copy(alpha = 0.35f),
                modifier = Modifier.size(54.dp)
            )
            val thumbUrl = artist.thumbnail
            if (thumbUrl != null) {
                val req = remember(thumbUrl, context) {
                    ImageRequest.Builder(context)
                        .data(thumbUrl.resize(width = 200))
                        .crossfade(200)
                        .build()
                }
                AsyncImage(
                    model = req,
                    contentDescription = artist.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }
        },
        bottomBar = { _, currentArtist, _ ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isDark) Color(0x991E1E22) else Color(0xE6F5F5F7))
                        .clickable {
                            haptics.light()
                            onArtistClick(currentArtist.id)
                        }
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = currentArtist.title,
                        color = appColors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        modifier = modifier
    )
}

/**
 * Carrusel 3D orbital tipo tornamesa para "Álbumes y singles nuevos".
 */
@Composable
fun BenchoAlbumCarousel(
    albums: List<AlbumItem>,
    onAlbumClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    onSeeAll: (() -> Unit)? = null
) {
    val haptics = rememberAppHaptics()
    val appColors = LocalAppColors.current
    val context = LocalContext.current

    BenchoOrbitalCarousel(
        items = albums,
        itemKey = { index, item -> "album_${item.browseId}_$index" },
        headerTitle = title,
        headerSeeAllText = if (onSeeAll != null) "Ver más" else null,
        onSeeAll = onSeeAll,
        orbitRadius = 115.dp,
        leanHeight = 26.dp,
        backScale = 0.68f,
        pullDistance = 140.dp,
        stageHeight = 240.dp,
        cardWidth = 145.dp,
        cardHeight = 200.dp,
        cardShape = RoundedCornerShape(20.dp),
        cardAngles = remember { listOf(-3.8f, 2.4f, -1.8f, 3.2f, 1.2f) },
        bobDurationMs = 4800,
        bobAmplitudePx = 10f,
        bobPhaseMultiplier = 1.4,
        onCardClick = { album -> onAlbumClick(album.browseId) },
        cardContent = { album, isFront ->
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = null,
                tint = appColors.textSecondary.copy(alpha = 0.35f),
                modifier = Modifier.size(64.dp).align(Alignment.Center)
            )
            val thumbUrl = album.thumbnail
            val req = remember(thumbUrl, context) {
                ImageRequest.Builder(context)
                    .data(thumbUrl.resize(width = 250))
                    .crossfade(200)
                    .build()
            }
            AsyncImage(
                model = req,
                contentDescription = album.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            if (isFront) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(Glassmorphism.emeraldAccent)
                            .glowShadow(
                                color = Glassmorphism.emeraldAccent,
                                alpha = 0.45f,
                                blurRadius = 14.dp,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Ver álbum",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }
        },
        bottomBar = { currentIndex, currentAlbum, glideTo ->
            OrbitalBottomControlsCard(
                currentIndex = currentIndex,
                itemCount = albums.size,
                title = currentAlbum.title,
                subtitle = currentAlbum.artists?.joinToString(", ") { it.name }?.ifBlank { null }
                    ?: (currentAlbum.year?.toString() ?: "Álbum"),
                playContentDescription = "Ver álbum",
                onPlay = {
                    haptics.medium()
                    onAlbumClick(currentAlbum.browseId)
                },
                onPrev = {
                    if (currentIndex > 0) {
                        haptics.light()
                        glideTo(currentIndex - 1)
                    }
                },
                onNext = {
                    if (currentIndex < albums.size - 1) {
                        haptics.light()
                        glideTo(currentIndex + 1)
                    }
                }
            )
        },
        modifier = modifier
    )
}
