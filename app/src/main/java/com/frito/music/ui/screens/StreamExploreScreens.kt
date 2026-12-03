package com.frito.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.frito.music.ui.components.FritoPullRefresh
import com.frito.music.ui.theme.LocalAppColors
import com.frito.music.ui.viewmodels.PlayerViewModel
import com.frito.music.ui.viewmodels.StreamViewModel
import com.frito.music.utils.resize
import com.music.innertube.models.AlbumItem
import com.music.innertube.models.PlaylistItem
import com.music.innertube.models.SongItem
import com.music.innertube.models.YTItem

/**
 * Pantalla "Explorar" dentro de Stream (diseño estilo Apple Music):
 * Cuadrícula de 2 columnas con tarjetas visuales de colores vibrantes + portada difuminada
 * para estados de ánimo (Calma, Concentración, Dormir, Ejercicio, Energía, Fiesta, Gaming, Romance...)
 * y géneros musicales.
 */
@Composable
fun StreamExploreScreen(
    streamViewModel: StreamViewModel,
    onCategoryClick: (StreamViewModel.ExploreCategoryCard) -> Unit,
    onBack: () -> Unit
) {
    val appColors = LocalAppColors.current
    val categories by streamViewModel.exploreCategories.collectAsState()
    val isLoading by streamViewModel.isLoadingExploreCategories.collectAsState()

    LaunchedEffect(Unit) {
        streamViewModel.loadExploreCategories(forceRefresh = false)
    }

    val groupedSections = remember(categories) {
        categories.groupBy { it.sectionTitle }.entries.toList()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appColors.background)
            .statusBarsPadding()
    ) {
        // Barra superior limpia con botón circular atrás + actualizar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(appColors.surface.copy(alpha = 0.85f))
                    .border(1.dp, appColors.textSecondary.copy(alpha = 0.16f), CircleShape)
                    .clickable { onBack() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Volver",
                    tint = appColors.textPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(appColors.surface.copy(alpha = 0.85f))
                    .border(1.dp, appColors.textSecondary.copy(alpha = 0.16f), CircleShape)
                    .clickable { streamViewModel.loadExploreCategories(forceRefresh = true) },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Actualizar categorías",
                    tint = appColors.textPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (isLoading && categories.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = appColors.accent)
            }
        } else {
            FritoPullRefresh(
                isRefreshing = isLoading,
                onRefresh = { streamViewModel.loadExploreCategories(forceRefresh = true) },
                modifier = Modifier.fillMaxSize()
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 130.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "explore_title") {
                        Text(
                            text = "Explorar",
                            color = appColors.textPrimary,
                            fontSize = 34.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.6).sp,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }

                    groupedSections.forEach { (sectionName, sectionCards) ->
                        if (groupedSections.size > 1 && sectionName.isNotBlank()) {
                            item(key = "sec_header_$sectionName") {
                                Text(
                                    text = sectionName,
                                    color = appColors.textSecondary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                                )
                            }
                        }

                        val rows = sectionCards.chunked(2)
                        items(rows, key = { pair -> pair.joinToString("_") { it.id } }) { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                pair.forEach { card ->
                                    ExploreCategoryGridCard(
                                        card = card,
                                        onClick = { onCategoryClick(card) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Tarjeta visual dividida estilo Apple Music:
 * franja de color vibrante a la izquierda + portada atmosférica teñida a la derecha + título en blanco.
 */
@Composable
private fun ExploreCategoryGridCard(
    card: StreamViewModel.ExploreCategoryCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accentColor = remember(card.accentColorHex) { Color(card.accentColorHex) }
    val darkTint = remember(accentColor) {
        Color(
            red = (accentColor.red * 0.42f).coerceIn(0f, 1f),
            green = (accentColor.green * 0.42f).coerceIn(0f, 1f),
            blue = (accentColor.blue * 0.42f).coerceIn(0f, 1f),
            alpha = 1f
        )
    }
    val shape = RoundedCornerShape(18.dp)

    Box(
        modifier = modifier
            .height(112.dp)
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    0.00f to accentColor,
                    0.30f to accentColor,
                    1.00f to darkTint
                )
            )
            .clickable(onClick = onClick)
    ) {
        // Portada real ocupando la zona derecha de la tarjeta (idéntico a la captura de Explorar)
        if (!card.coverImageUrl.isNullOrBlank()) {
            AsyncImage(
                model = card.coverImageUrl.resize(width = 360),
                contentDescription = card.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth(0.74f)
                    .fillMaxHeight()
                    .align(Alignment.CenterEnd)
            )
            // Fundido cromático suave entre la franja izquierda de color y la portada
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.00f to accentColor,
                            0.24f to accentColor.copy(alpha = 0.96f),
                            0.42f to accentColor.copy(alpha = 0.38f),
                            1.00f to Color.Black.copy(alpha = 0.34f)
                        )
                    )
            )
            // Sombra sutil arriba/abajo para máxima legibilidad del título
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.28f),
                            0.55f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = 0.32f)
                        )
                    )
            )
        } else {
            // Respaldo elegante mientras hidrata la portada
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                accentColor,
                                darkTint
                            )
                        )
                    )
            )
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.16f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .size(54.dp)
            )
        }

        // Título principal arriba a la izquierda en blanco nítido
        Text(
            text = card.title,
            style = TextStyle(
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.2).sp,
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.55f),
                    offset = Offset(0f, 2f),
                    blurRadius = 6f
                )
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(horizontal = 13.dp, vertical = 12.dp)
        )

        // Subtítulo sutil de la playlist destacada abajo a la derecha (si existe)
        if (!card.coverSubtitle.isNullOrBlank()) {
            Text(
                text = card.coverSubtitle,
                color = Color.White.copy(alpha = 0.80f),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(start = 46.dp, end = 10.dp, bottom = 9.dp)
            )
        }
    }
}

/**
 * Pantalla de detalle de categoría dentro de Explorar (ej. "Concentración", "Dormir", "Calma"):
 * Muestra sub-géneros / temáticas ordenados en filas horizontales de listas de reproducción
 * listas para abrir, reproducir o descargar completamente.
 */
@Composable
fun StreamExploreCategoryScreen(
    streamViewModel: StreamViewModel,
    playerViewModel: PlayerViewModel,
    onPlaylistClick: (String) -> Unit,
    onAlbumClick: (String) -> Unit,
    onBack: () -> Unit
) {
    val appColors = LocalAppColors.current
    val category by streamViewModel.selectedExploreCategory.collectAsState()
    val shelves by streamViewModel.exploreCategoryShelves.collectAsState()
    val isLoading by streamViewModel.isLoadingExploreCategoryDetail.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appColors.background)
            .statusBarsPadding()
    ) {
        // Barra superior con botón circular atrás (idéntico a la captura 2)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(appColors.surface.copy(alpha = 0.85f))
                    .border(1.dp, appColors.textSecondary.copy(alpha = 0.16f), CircleShape)
                    .clickable { onBack() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Volver",
                    tint = appColors.textPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        if (isLoading && shelves.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
            ) {
                Text(
                    text = category?.title ?: "Explorar",
                    color = appColors.textPrimary,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.6).sp
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = appColors.accent)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 135.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                item(key = "cat_title") {
                    Text(
                        text = category?.title ?: "Explorar",
                        color = appColors.textPrimary,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.6).sp,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }

                if (shelves.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 60.dp, horizontal = 24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No se encontraron listas en esta categoría. Intenta de nuevo.",
                                color = appColors.textSecondary,
                                fontSize = 14.5.sp
                            )
                        }
                    }
                } else {
                    items(shelves, key = { it.title }) { shelf ->
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = shelf.title,
                                color = appColors.textPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )

                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(shelf.items, key = { "${shelf.title}_${it.id}" }) { ytItem ->
                                    ExploreShelfCard(
                                        item = ytItem,
                                        onClick = {
                                            when (ytItem) {
                                                is PlaylistItem -> onPlaylistClick(ytItem.id)
                                                is AlbumItem -> onAlbumClick(ytItem.browseId)
                                                is SongItem -> {
                                                    val songsInShelf = shelf.items.filterIsInstance<SongItem>()
                                                    streamViewModel.playArtistSong(
                                                        song = ytItem,
                                                        playerViewModel = playerViewModel,
                                                        queueSongs = songsInShelf.ifEmpty { listOf(ytItem) }
                                                    )
                                                }
                                                else -> Unit
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExploreShelfCard(
    item: YTItem,
    onClick: () -> Unit
) {
    val appColors = LocalAppColors.current
    val subtitle = remember(item) {
        when (item) {
            is PlaylistItem -> item.author?.name?.takeIf { it.isNotBlank() }?.let { "Lista de reproducción • $it" }
                ?: "Lista de reproducción"
            is AlbumItem -> item.artists?.joinToString(", ") { it.name }?.takeIf { it.isNotBlank() }
                ?: "Álbum"
            is SongItem -> item.artists.joinToString(", ") { it.name }.ifBlank { "Canción" }
            else -> ""
        }
    }

    Column(
        modifier = Modifier
            .width(156.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(156.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(appColors.surface),
            contentAlignment = Alignment.Center
        ) {
            if (!item.thumbnail.isNullOrBlank()) {
                AsyncImage(
                    model = item.thumbnail!!.resize(width = 420),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = appColors.textSecondary.copy(alpha = 0.5f),
                    modifier = Modifier.size(44.dp)
                )
            }

            // Insignia translúcida circular de reproducción en la esquina superior izquierda (como en la captura 2)
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.42f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.90f),
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(7.dp))

        Text(
            text = item.title,
            color = appColors.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        if (subtitle.isNotBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = appColors.textSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
