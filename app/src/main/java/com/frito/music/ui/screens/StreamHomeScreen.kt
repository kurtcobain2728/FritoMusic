package com.frito.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.frito.music.utils.resize
import com.frito.music.data.repository.FavoriteArtistsManager
import com.frito.music.ui.components.BenchoCarousel
import com.frito.music.ui.components.BenchoArtistCarousel
import com.frito.music.ui.components.BenchoAlbumCarousel
import com.frito.music.ui.components.FritoPullRefresh
import com.frito.music.ui.theme.LocalAppColors
import com.frito.music.data.models.HomeShelf
import com.music.innertube.models.AlbumItem
import com.music.innertube.models.ArtistItem
import com.music.innertube.models.SongItem
import com.music.innertube.models.YTItem
import com.music.innertube.pages.ExplorePage
import com.music.innertube.pages.HomePage

@Composable
fun StreamHomeScreen(
    homeShelves: List<HomeShelf> = emptyList(),
    homePage: HomePage? = null,
    explorePage: ExplorePage? = null,
    isLoading: Boolean = false,
    onPlaySong: (SongItem, List<SongItem>) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onSeeAllArtists: () -> Unit = {},
    onSeeAllAlbums: () -> Unit = {},
    onSeeAllVideos: () -> Unit = {},
    onRefresh: () -> Unit = {},
    onNavigateToExplore: (() -> Unit)? = null,
    recentlyPlayed: List<SongItem> = emptyList(),
    suggestedArtists: List<ArtistItem> = emptyList(),
    showAiRecommendations: Boolean = false,
    aiBundle: com.frito.music.data.ai.AiRecommendationBundle? = null,
    isLoadingAi: Boolean = false,
    aiError: String? = null,
    aiProviderLabel: String = "",
    onRefreshAiRecommendations: () -> Unit = {},
    onOpenAiSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val appColors = LocalAppColors.current
    val favoriteArtists by FavoriteArtistsManager.favoriteArtists.collectAsState()
    val favoriteArtistIds = remember(favoriteArtists) {
        favoriteArtists.map { it.id }.filter { it.isNotBlank() }.toSet()
    }
    val listState = rememberSaveable(key = "stream_home_list_state", saver = LazyListState.Saver) {
        LazyListState()
    }

    // Artistas recomendados de respaldo (excluyendo los que ya son favoritos)
    val recommendedArtists = remember(homePage, favoriteArtistIds) {
        homePage?.sections
            ?.flatMap { it.items }
            ?.filterIsInstance<ArtistItem>()
            ?.filterNot { favoriteArtistIds.contains(it.id) }
            ?.distinctBy { it.id }
            .orEmpty()
    }

    if (isLoading && homeShelves.isEmpty()) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = Color(0xFF1DB954))
        }
        return
    }

    FritoPullRefresh(
        isRefreshing = isLoading,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize()
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            // ─── Acceso a "Explorar" dentro del flujo scrolleable (no queda flotando al bajar) ───
            if (onNavigateToExplore != null) {
                item(key = "stream_explore_banner") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        appColors.accent.copy(alpha = 0.18f),
                                        appColors.surface
                                    )
                                )
                            )
                            .clickable { onNavigateToExplore() }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(appColors.accent.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GridView,
                                contentDescription = "Explorar",
                                tint = appColors.accent,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Explorar",
                                color = appColors.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Géneros, calma, dormir, concentración y más",
                                color = appColors.textSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = appColors.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // ─── Apartado exclusivo "FritoMusic IA" (solo aparece si el usuario ingresó API key y marcó el check) ───
            if (showAiRecommendations) {
                item(key = "frito_ai_recommendations_section") {
                    StreamAiRecommendationsSection(
                        bundle = aiBundle,
                        isLoading = isLoadingAi,
                        errorMessage = aiError,
                        providerLabel = aiProviderLabel,
                        onPlaySong = onPlaySong,
                        onRegenerate = onRefreshAiRecommendations,
                        onOpenSettings = onOpenAiSettings
                    )
                }
            }

            if (homeShelves.isNotEmpty()) {
                // ─── Renderizado dinámico de carruseles curados por el algoritmo ───
                homeShelves.forEach { shelf ->
                    // EXCLUSIÓN INTELIGENTE: Filtrar artistas favoritos de las recomendaciones si hay alternativas
                    val isArtistShelf = shelf.id == "popular_artists" || shelf.title.contains("Artistas para ti", ignoreCase = true)
                    val isVideoShelf = shelf.id == "new_music_videos" || shelf.title.contains("video", ignoreCase = true) || shelf.title.contains("vídeo", ignoreCase = true)
                    val displayItems = if (isArtistShelf) {
                        val filtered = shelf.items.filterNot { it is ArtistItem && favoriteArtistIds.contains(it.id) }
                        if (filtered.isNotEmpty()) filtered else shelf.items
                    } else {
                        shelf.items
                    }

                    if (displayItems.isNotEmpty()) {
                        val shelfArtists = displayItems.filterIsInstance<ArtistItem>()
                        val shelfSongs = displayItems.filterIsInstance<SongItem>()
                        val shelfAlbums = displayItems.filterIsInstance<AlbumItem>()

                        // 1. "Artistas para ti" con el carrusel 3D orbital tipo tornamesa
                        if (isArtistShelf && shelfArtists.isNotEmpty()) {
                            item(key = "carousel_artists_${shelf.id}") {
                                BenchoArtistCarousel(
                                    artists = shelfArtists,
                                    onArtistClick = onArtistClick,
                                    onSeeAllArtists = onSeeAllArtists,
                                    title = shelf.title
                                )
                            }
                        } else if (!isArtistShelf && !isVideoShelf && shelfSongs.isNotEmpty() &&
                            (shelf.id == "recently_played" ||
                             shelf.id == "recommendations" ||
                             shelf.title.contains("vuelve", ignoreCase = true) ||
                             shelf.title.contains("recomendac", ignoreCase = true))) {
                            // 2. "Vuelve a escuchar" y "Recomendaciones para ti" con el carrusel 3D orbital
                            item(key = "carousel_songs_${shelf.id}") {
                                BenchoCarousel(
                                    songs = shelfSongs,
                                    onPlaySong = onPlaySong,
                                    title = shelf.title
                                )
                            }
                        } else if ((shelf.id == "new_releases_albums" ||
                                    shelf.title.contains("álbumes y singles", ignoreCase = true) ||
                                    shelf.title.contains("albumes y singles", ignoreCase = true) ||
                                    shelf.title.contains("lanzamientos", ignoreCase = true)) &&
                            shelfAlbums.isNotEmpty()) {
                            // 3. "Álbumes y singles nuevos" con el carrusel 3D orbital
                            item(key = "carousel_albums_${shelf.id}") {
                                BenchoAlbumCarousel(
                                    albums = shelfAlbums,
                                    onAlbumClick = onAlbumClick,
                                    title = shelf.title,
                                    onSeeAll = onSeeAllAlbums
                                )
                            }
                        } else if ((isVideoShelf ||
                                    shelf.id == "new_music_videos" ||
                                    shelf.title.contains("vídeos musicales", ignoreCase = true) ||
                                    shelf.title.contains("videos musicales", ignoreCase = true)) &&
                            shelfSongs.isNotEmpty()) {
                            // 4. "Vídeos musicales nuevos" con el carrusel 3D orbital e insignia VIDEO
                            item(key = "carousel_videos_${shelf.id}") {
                                BenchoCarousel(
                                    songs = shelfSongs,
                                    onPlaySong = onPlaySong,
                                    title = shelf.title,
                                    isVideo = true,
                                    onSeeAll = onSeeAllVideos
                                )
                            }
                        } else {
                            item(key = shelf.id) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = shelf.title,
                                        color = appColors.textPrimary,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isArtistShelf) {
                                        Text(
                                            text = "Ver todo",
                                            color = Color(0xFF1DB954),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier
                                                .clickable { onSeeAllArtists() }
                                                .padding(start = 8.dp, top = 4.dp, bottom = 4.dp)
                                        )
                                    }
                                }
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    itemsIndexed(
                                        displayItems,
                                        key = { index, item ->
                                            when (item) {
                                                is SongItem -> "${shelf.id}_song_${item.id}_$index"
                                                is AlbumItem -> "${shelf.id}_album_${item.browseId}_$index"
                                                is ArtistItem -> "${shelf.id}_artist_${item.id}_$index"
                                                else -> "${shelf.id}_${item.hashCode()}_$index"
                                            }
                                        }
                                    ) { _, item ->
                                        when (item) {
                                            is SongItem -> SongCard(
                                                song = item,
                                                onClick = { onPlaySong(item, shelfSongs) }
                                            )
                                            is AlbumItem -> AlbumCard(
                                                album = item,
                                                onClick = { onAlbumClick(item.browseId) }
                                            )
                                            is ArtistItem -> ArtistCard(
                                                artist = item,
                                                onClick = {
                                                    if (item.id.isNotBlank()) onArtistClick(item.id)
                                                }
                                            )
                                            else -> {}
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // ── Garantía de "Artistas para ti": si no vino en las shelves dinámicas, se muestra aquí ──
                val hasArtistShelf = homeShelves.any { shelf ->
                    (shelf.id == "popular_artists" || shelf.title.contains("Artistas para ti", ignoreCase = true)) &&
                    shelf.items.filterIsInstance<ArtistItem>().isNotEmpty()
                }
                if (!hasArtistShelf) {
                    val fallbackList = if (suggestedArtists.isNotEmpty()) suggestedArtists else recommendedArtists
                    val filteredFallback = fallbackList.filterNot { favoriteArtistIds.contains(it.id) }
                    if (filteredFallback.isNotEmpty()) {
                        item(key = "guaranteed_carousel_artists") {
                            BenchoArtistCarousel(
                                artists = filteredFallback.take(15),
                                onArtistClick = onArtistClick,
                                onSeeAllArtists = onSeeAllArtists,
                                title = "Artistas para ti"
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                    }
                }

                if (isLoading) {
                    item(key = "stream_loading_indicator") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.5.dp,
                                color = Color(0xFF1DB954)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Cargando recomendaciones y artistas...",
                                fontSize = 13.sp,
                                color = appColors.textSecondary
                            )
                        }
                    }
                }
            } else {
                // ─── Fallback original si aún no se han calculado las shelves ───
                // ─── Escuchado recientemente (historial personal, requiere sesión) ───
                if (recentlyPlayed.isNotEmpty()) {
                    item {
                        BenchoCarousel(
                            songs = recentlyPlayed.take(20),
                            onPlaySong = onPlaySong,
                            title = "Vuelve a escuchar"
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }

                // ─── Artistas para ti (recomendados por YT Music según tu cuenta, excluyendo favoritos) ───
                if (recommendedArtists.isNotEmpty()) {
                    item {
                        BenchoArtistCarousel(
                            artists = recommendedArtists.take(15),
                            onArtistClick = onArtistClick,
                            onSeeAllArtists = onSeeAllArtists,
                            title = "Artistas para ti"
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }

                // Tendencias - from homePage
                homePage?.sections?.forEach { section ->
                    item {
                        Text(
                            text = section.title,
                            color = appColors.textPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val sectionSongs = section.items.filterIsInstance<SongItem>().take(10)
                            itemsIndexed(
                                section.items.take(10),
                                key = { index, item ->
                                    when (item) {
                                        is SongItem -> "${section.title}_song_${item.id}_$index"
                                        is AlbumItem -> "${section.title}_album_${item.browseId}_$index"
                                        is ArtistItem -> "${section.title}_artist_${item.id}_$index"
                                        else -> "${section.title}_${item.hashCode()}_$index"
                                    }
                                }
                            ) { _, item ->
                                when (item) {
                                    is SongItem -> SongCard(
                                        song = item,
                                        onClick = { onPlaySong(item, sectionSongs) }
                                    )
                                    is AlbumItem -> AlbumCard(
                                        album = item,
                                        onClick = { onAlbumClick(item.browseId) }
                                    )
                                    is ArtistItem -> ArtistCard(
                                        artist = item,
                                        onClick = {
                                            if (item.id.isNotBlank()) onArtistClick(item.id)
                                        }
                                    )
                                    else -> {}
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }

                // Nuevos Lanzamientos - from explorePage
                explorePage?.let { page ->
                    if (page.newReleaseAlbums.isNotEmpty()) {
                        item {
                            Text(
                                text = "Nuevos Lanzamientos",
                                color = appColors.textPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                itemsIndexed(
                                    page.newReleaseAlbums.take(10),
                                    key = { index, album -> "explore_album_${album.browseId}_$index" }
                                ) { _, album ->
                                    AlbumCard(
                                        album = album,
                                        onClick = { onAlbumClick(album.browseId) }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SongCard(song: SongItem, onClick: () -> Unit) {
    val appColors = LocalAppColors.current

    Column(
        modifier = Modifier
            .width(140.dp)
            .clickable { onClick() }
    ) {
        Box(
            modifier = Modifier
                .size(140.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.DarkGray)
        ) {
            if (song.thumbnail.isNotEmpty()) {
                AsyncImage(
                    model = song.thumbnail.resize(width = 320),
                    contentDescription = song.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = appColors.textSecondary,
                    modifier = Modifier
                        .size(48.dp)
                        .align(Alignment.Center)
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = song.title,
            color = appColors.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = song.artists.joinToString(", ") { it.name },
            color = appColors.textSecondary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ArtistCard(artist: ArtistItem, onClick: () -> Unit) {
    val appColors = LocalAppColors.current

    Column(
        modifier = Modifier
            .width(120.dp)
            .clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(120.dp)
                .clip(CircleShape)
                .background(Color.DarkGray),
            contentAlignment = Alignment.Center
        ) {
            if (!artist.thumbnail.isNullOrEmpty()) {
                AsyncImage(
                    model = artist.thumbnail.resize(width = 240),
                    contentDescription = artist.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    Icons.Default.Person,
                    contentDescription = null,
                    tint = appColors.textSecondary,
                    modifier = Modifier.size(48.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = artist.title,
            color = appColors.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AlbumCard(
    album: AlbumItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.width(140.dp)
) {
    val appColors = LocalAppColors.current

    Column(
        modifier = modifier
            .clickable { onClick() }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.DarkGray)
        ) {
            if (album.thumbnail.isNotEmpty()) {
                AsyncImage(
                    model = album.thumbnail.resize(width = 320),
                    contentDescription = album.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = appColors.textSecondary,
                    modifier = Modifier
                        .size(48.dp)
                        .align(Alignment.Center)
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = album.title,
            color = appColors.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        album.artists?.firstOrNull()?.let { artist ->
            Text(
                text = artist.name,
                color = appColors.textSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun StreamVideoCard(
    title: String,
    subtitle: String,
    imageUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.width(220.dp)
) {
    val appColors = LocalAppColors.current

    Column(
        modifier = modifier
            .clickable { onClick() }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.DarkGray)
        ) {
            if (!imageUrl.isNullOrEmpty()) {
                AsyncImage(
                    model = imageUrl.resize(width = 480),
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = appColors.textSecondary,
                    modifier = Modifier
                        .size(48.dp)
                        .align(Alignment.Center)
                )
            }

            Box(
                modifier = Modifier
                    .padding(8.dp)
                    .align(Alignment.BottomEnd)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.75f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = "VIDEO",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = title,
            color = appColors.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            color = appColors.textSecondary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Apartado exclusivo "FritoMusic IA" dentro de Stream.
 * Solo se muestra si el usuario configuró una clave API propia y activó
 * el check de "Recomendaciones con IA".
 */
@Composable
private fun StreamAiRecommendationsSection(
    bundle: com.frito.music.data.ai.AiRecommendationBundle?,
    isLoading: Boolean,
    errorMessage: String?,
    providerLabel: String,
    onPlaySong: (SongItem, List<SongItem>) -> Unit,
    onRegenerate: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val appColors = LocalAppColors.current
    val aiAccent = Color(0xFF8B5CF6)
    val aiCyan = Color(0xFF06B6D4)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        aiAccent.copy(alpha = if (appColors.isDark) 0.22f else 0.14f),
                        aiCyan.copy(alpha = if (appColors.isDark) 0.12f else 0.08f),
                        appColors.surface
                    )
                )
            )
            .border(
                width = 1.dp,
                color = aiAccent.copy(alpha = 0.34f),
                shape = RoundedCornerShape(22.dp)
            )
            .padding(vertical = 14.dp)
    ) {
        // Header del apartado IA
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(aiAccent.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = "FritoMusic IA",
                    tint = aiAccent,
                    modifier = Modifier.size(19.dp)
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "FritoMusic IA",
                        color = aiAccent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.6.sp
                    )
                    if (providerLabel.isNotBlank()) {
                        Text(
                            text = "• $providerLabel",
                            color = appColors.textSecondary,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Text(
                    text = bundle?.headline ?: "Recomendaciones personalizadas",
                    color = appColors.textPrimary,
                    fontSize = 16.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onRegenerate,
                enabled = !isLoading,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Regenerar con IA",
                    tint = appColors.textPrimary,
                    modifier = Modifier.size(19.dp)
                )
            }

            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = "Ajustes de FritoMusic IA",
                    tint = appColors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        when {
            isLoading && bundle == null -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(
                        color = aiAccent,
                        strokeWidth = 2.4.dp,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "Analizando tu historial y gustos con tu IA...",
                        color = appColors.textSecondary,
                        fontSize = 13.sp
                    )
                }
            }
            errorMessage != null && bundle == null -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = errorMessage,
                        color = Color(0xFFEF9A9A),
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onRegenerate,
                            colors = ButtonDefaults.buttonColors(containerColor = aiAccent),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text("Reintentar", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onOpenSettings,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text("Revisar API", color = appColors.textPrimary, fontSize = 12.5.sp)
                        }
                    }
                }
            }
            bundle != null && bundle.items.isNotEmpty() -> {
                val allSongs = remember(bundle) { bundle.items.map { it.song } }
                if (isLoading) {
                    LinearProgressIndicator(
                        color = aiAccent,
                        trackColor = aiAccent.copy(alpha = 0.15f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 10.dp)
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(2.dp))
                    )
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(bundle.items, key = { idx, item -> "ai_${item.song.id}_$idx" }) { _, rec ->
                        val song = rec.song
                        Column(
                            modifier = Modifier
                                .width(136.dp)
                                .clickable { onPlaySong(song, allSongs) }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(136.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF1A1A22))
                            ) {
                                AsyncImage(
                                    model = song.thumbnail.resize(width = 300),
                                    contentDescription = song.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(7.dp)
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(aiAccent.copy(alpha = 0.92f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = "Reproducir",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(7.dp))
                            Text(
                                text = song.title,
                                color = appColors.textPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = song.artists.joinToString(", ") { it.name }.ifBlank { "Desconocido" },
                                color = appColors.textSecondary,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (rec.reason.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = rec.reason,
                                    color = aiAccent.copy(alpha = 0.95f),
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
            else -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Listo para crear tu mezcla diaria con IA",
                        color = appColors.textSecondary,
                        fontSize = 13.sp
                    )
                    Button(
                        onClick = onRegenerate,
                        colors = ButtonDefaults.buttonColors(containerColor = aiAccent),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("Generar", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
