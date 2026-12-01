package com.frito.music.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import com.frito.music.data.repository.FavoriteArtistsManager
import com.frito.music.ui.components.StreamSongContextSheet
import com.frito.music.ui.theme.LocalAppColors
import com.frito.music.ui.viewmodels.PlayerViewModel
import com.frito.music.ui.viewmodels.StreamViewModel
import com.frito.music.utils.ImageUtils
import com.frito.music.utils.resize
import com.music.innertube.models.AlbumItem
import com.music.innertube.models.ArtistItem
import com.music.innertube.models.SongItem
import androidx.compose.material.icons.filled.Person
import androidx.compose.ui.text.style.TextAlign
import com.frito.music.ui.theme.AppColors
import com.frito.music.ui.theme.rememberAppHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun StreamArtistDetailScreen(
    artistId: String,
    streamViewModel: StreamViewModel,
    playerViewModel: PlayerViewModel,
    onNavigateToAlbum: (String) -> Unit = {},
    onNavigateToArtist: (String) -> Unit = {},
    onNavigateToArtistVideos: (String, String) -> Unit = { _, _ -> },
    onBack: () -> Unit
) {
    val appColors = LocalAppColors.current
    val haptics = rememberAppHaptics()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val favoriteArtists by FavoriteArtistsManager.favoriteArtists.collectAsState()
    val isFavorite = favoriteArtists.any { it.id == artistId }

    val subscribedChannelIds by streamViewModel.subscribedChannelIds.collectAsState()
    val artistPage by streamViewModel.selectedArtist.collectAsState()
    val isLoading by streamViewModel.isLoadingArtist.collectAsState()
    val errorMessage by streamViewModel.errorMessage.collectAsState()

    val listState = rememberSaveable(key = "artist_$artistId", saver = LazyListState.Saver) {
        LazyListState()
    }
    var contextMenuSong by remember { mutableStateOf<SongItem?>(null) }

    contextMenuSong?.let { selected ->
        StreamSongContextSheet(
            song = selected,
            playerViewModel = playerViewModel,
            streamViewModel = streamViewModel,
            onNavigateToArtist = onNavigateToArtist,
            onNavigateToAlbum = onNavigateToAlbum,
            onDismiss = { contextMenuSong = null }
        )
    }

    LaunchedEffect(artistId) {
        streamViewModel.loadArtistDetails(artistId)
        streamViewModel.loadSubscribedArtists()
    }

    Scaffold(
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = if (appColors.isDark) Color(0xFF22222E) else Color(0xFF33333E),
                    contentColor = Color.White,
                    shape = RoundedCornerShape(12.dp)
                )
            }
        },
        containerColor = appColors.background
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .background(appColors.background)
        ) {
            if (isLoading) {
                Box(modifier = Modifier.fillMaxSize()) {
                    CircularProgressIndicator(
                        color = Color(0xFF1DB954),
                        modifier = Modifier.align(Alignment.Center)
                    )
                    Box(
                        modifier = Modifier
                            .padding(top = 12.dp, start = 16.dp)
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(appColors.surface)
                            .clickable { onBack() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Volver",
                            tint = appColors.textPrimary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            } else if (errorMessage != null) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Text(
                            text = errorMessage ?: "",
                            color = Color.Red,
                            modifier = Modifier.padding(16.dp)
                        )
                        Button(
                            onClick = { streamViewModel.loadArtistDetails(artistId) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF1DB954)
                            )
                        ) {
                            Text("Reintentar", color = Color.White)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .padding(top = 12.dp, start = 16.dp)
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(appColors.surface)
                            .clickable { onBack() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Volver",
                            tint = appColors.textPrimary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
        } else if (artistPage != null) {
            val page = artistPage!!
            val artist = page.artist
            val sections = page.sections

            // Find songs section (usually the first one with title "Songs" or similar)
            val songsSection = sections.firstOrNull { section ->
                section.items.any { it is SongItem }
            }
            val songs = songsSection?.items?.filterIsInstance<SongItem>()?.take(10) ?: emptyList()

            // Find album sections
            val albumSections = sections.filter { section ->
                section.items.any { it is AlbumItem }
            }

            // Find direct videos from artist sections
            val directVideoSection = sections.find { section ->
                val t = section.title.lowercase()
                (t.contains("video") || t.contains("vídeo")) && section.items.any { it is SongItem }
            }
            val directVideos = directVideoSection?.items?.filterIsInstance<SongItem>().orEmpty()

            var officialVideos by remember(artist.id, artist.title) { mutableStateOf<List<SongItem>>(directVideos) }
            LaunchedEffect(artist.id, artist.title) {
                if (officialVideos.isEmpty()) {
                    officialVideos = streamViewModel.getArtistVideos(artist.title)
                }
            }

            // Find related artists sections ("Fans might also like" / "Artistas similares")
            val relatedArtistsSections = sections.filter { section ->
                section.items.any { it is ArtistItem }
            }

            var fallbackRelatedArtists by remember(artist.id, artist.title) { mutableStateOf<List<ArtistItem>>(emptyList()) }
            LaunchedEffect(artist.id, artist.title) {
                if (relatedArtistsSections.isEmpty()) {
                    fallbackRelatedArtists = streamViewModel.getRelatedArtists(artist.title, artist.id)
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize()
            ) {
                // Header
                item {
                    Box(modifier = Modifier.fillMaxWidth().height(340.dp)) {
                        Box(modifier = Modifier.fillMaxSize().background(Color.DarkGray)) {
                            if (!artist.thumbnail.isNullOrEmpty()) {
                                AsyncImage(
                                    model = artist.thumbnail.resize(width = 500),
                                    contentDescription = artist.title,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .padding(top = 12.dp, start = 16.dp)
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.5f))
                                .clickable { onBack() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .align(Alignment.BottomCenter)
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.Transparent,
                                        0.45f to appColors.background.copy(alpha = 0.72f),
                                        1f to appColors.background
                                    )
                                )
                        )
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 24.dp, end = 24.dp, bottom = 20.dp)
                        ) {
                            Text(
                                text = artist.title,
                                color = appColors.textPrimary,
                                fontSize = 32.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            val statsText = listOfNotNull(
                                page.subscriberCountText?.takeIf { it.isNotBlank() },
                                page.monthlyListenerCount?.takeIf { it.isNotBlank() }
                            ).joinToString(" • ")
                            if (statsText.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = statsText,
                                    color = appColors.textSecondary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                // Actions Bar: Suscribirse + Favorito
                item {
                    val channelId = artist.channelId?.takeIf { it.isNotBlank() } ?: artist.id
                    val isSubscribed = streamViewModel.isSubscribed(artist.id, channelId)
                    var isSubscribing by remember { mutableStateOf(false) }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Subscribe / Unsubscribe Button
                        val subContentColor = if (isSubscribed) appColors.textPrimary else Color.White
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = if (isSubscribed) appColors.surface else Color(0xFFFF0000),
                            border = if (isSubscribed) BorderStroke(1.dp, appColors.textSecondary.copy(alpha = 0.25f)) else null,
                            modifier = Modifier
                                .clip(RoundedCornerShape(24.dp))
                                .clickable(enabled = !isSubscribing) {
                                    haptics.medium()
                                    isSubscribing = true
                                    scope.launch {
                                        val newState = streamViewModel.toggleSubscribeArtist(artist)
                                        isSubscribing = false
                                        snackbarHostState.showSnackbar(
                                            if (newState) "Te has suscrito a ${artist.title}" else "Suscripción cancelada"
                                        )
                                    }
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                            ) {
                                if (isSubscribing) {
                                    CircularProgressIndicator(
                                        color = subContentColor,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(16.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isSubscribed) Icons.Rounded.Check else Icons.Rounded.Subscriptions,
                                        contentDescription = null,
                                        tint = subContentColor,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                Text(
                                    text = if (isSubscribed) "Suscrito" else "Suscribirse",
                                    color = subContentColor,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // Favorite Star Button
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = if (isFavorite) Color(0xFFFFD700).copy(alpha = 0.15f) else appColors.surface,
                            border = BorderStroke(1.dp, if (isFavorite) Color(0xFFFFD700) else appColors.textSecondary.copy(alpha = 0.25f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(24.dp))
                                .clickable {
                                    haptics.light()
                                    FavoriteArtistsManager.toggleFavorite(artist)
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                            ) {
                                Icon(
                                    imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                    contentDescription = if (isFavorite) "Quitar de favoritos" else "Guardar en favoritos",
                                    tint = if (isFavorite) Color(0xFFFFD700) else appColors.textPrimary,
                                    modifier = Modifier.size(17.dp)
                                )
                                Text(
                                    text = if (isFavorite) "Favorito" else "Añadir",
                                    color = if (isFavorite) Color(0xFFFFD700) else appColors.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                // Top Songs
                if (songs.isNotEmpty()) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "Populares",
                                color = appColors.textPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    itemsIndexed(songs, key = { index, song -> "${song.id}_$index" }) { index, song ->
                        StreamArtistSongItem(
                            index = index + 1,
                            song = song,
                            onClick = { streamViewModel.playArtistSong(song, playerViewModel, queueSongs = songs) },
                            onMoreClick = { contextMenuSong = song }
                        )
                    }

                    item {
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }

                // Album Sections
                albumSections.forEach { section ->
                    val albums = section.items.filterIsInstance<AlbumItem>()
                    if (albums.isNotEmpty()) {
                        item {
                            Text(
                                text = section.title.ifEmpty { "Álbumes" },
                                color = appColors.textPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                itemsIndexed(albums, key = { index, album -> "${album.browseId}_$index" }) { _, album ->
                                    StreamAlbumCard(
                                        title = album.title,
                                        subtitle = album.artists?.joinToString(", ") { it.name } ?: "Álbum",
                                        imageUrl = album.thumbnail,
                                        onClick = { onNavigateToAlbum(album.browseId) }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(24.dp))
                        }
                    }
                }

                // Videos oficiales (Vevo, videoclips oficiales, directos y presentaciones)
                if (officialVideos.isNotEmpty()) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "Videos oficiales",
                                color = appColors.textPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "Ver más",
                                color = Color(0xFF1DB954),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        onNavigateToArtistVideos(artist.id, artist.title)
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            itemsIndexed(officialVideos, key = { index, videoSong -> "artist_video_${videoSong.id}_$index" }) { _, videoSong ->
                                StreamVideoCard(
                                    title = videoSong.title,
                                    subtitle = videoSong.artists.joinToString(", ") { it.name }.ifEmpty { artist.title },
                                    imageUrl = videoSong.thumbnail,
                                    onClick = {
                                        streamViewModel.playArtistSong(
                                            song = videoSong,
                                            playerViewModel = playerViewModel,
                                            queueSongs = officialVideos
                                        )
                                    }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }

                // Biografía / Sobre el artista o banda
                item {
                    ArtistBioCard(
                        artistName = artist.title,
                        initialBio = page.description,
                        subscriberCount = page.subscriberCountText,
                        monthlyListeners = page.monthlyListenerCount,
                        appColors = appColors
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }

                // Artistas Relacionados / Fans también escuchan
                if (relatedArtistsSections.isNotEmpty()) {
                    relatedArtistsSections.forEach { section ->
                        val relatedArtists = section.items.filterIsInstance<ArtistItem>().filter { !it.thumbnail.isNullOrBlank() }
                        if (relatedArtists.isNotEmpty()) {
                            item {
                                val sectionTitle = if (section.title.contains("fan", ignoreCase = true) ||
                                    section.title.contains("similar", ignoreCase = true) ||
                                    section.title.contains("gusta", ignoreCase = true) ||
                                    section.title.isEmpty()
                                ) {
                                    "Fans también escuchan"
                                } else {
                                    section.title
                                }
                                Text(
                                    text = sectionTitle,
                                    color = appColors.textPrimary,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    itemsIndexed(relatedArtists, key = { index, relatedArtist -> "${relatedArtist.id}_$index" }) { _, relatedArtist ->
                                        StreamRelatedArtistCard(
                                            title = relatedArtist.title,
                                            imageUrl = relatedArtist.thumbnail,
                                            onClick = { onNavigateToArtist(relatedArtist.id) }
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(24.dp))
                            }
                        }
                    }
                } else if (fallbackRelatedArtists.isNotEmpty()) {
                    item {
                        Text(
                            text = "Fans también escuchan",
                            color = appColors.textPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            itemsIndexed(fallbackRelatedArtists, key = { index, relatedArtist -> "fallback_${relatedArtist.id}_$index" }) { _, relatedArtist ->
                                StreamRelatedArtistCard(
                                    title = relatedArtist.title,
                                    imageUrl = relatedArtist.thumbnail,
                                    onClick = { onNavigateToArtist(relatedArtist.id) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }

                // Bottom spacing
                item { Spacer(modifier = Modifier.height(90.dp)) }
            }
        }
    }
}
}

@Composable
fun StreamArtistSongItem(
    index: Int,
    song: SongItem,
    onClick: () -> Unit,
    onMoreClick: (() -> Unit)? = null
) {
    val appColors = LocalAppColors.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "$index",
            color = appColors.textSecondary,
            fontSize = 16.sp,
            modifier = Modifier.width(24.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color.DarkGray)
        ) {
            if (song.thumbnail.isNotEmpty()) {
                AsyncImage(
                    model = song.thumbnail.resize(width = 112),
                    contentDescription = song.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = appColors.textSecondary,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                color = appColors.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = song.album?.name ?: song.artists.joinToString(", ") { it.name },
                color = appColors.textSecondary,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        if (onMoreClick != null) {
            IconButton(onClick = onMoreClick, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "Más opciones",
                    tint = appColors.textSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(4.dp))
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color(0xFF1DB954))
                .clickable { onClick() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = "Play",
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun StreamAlbumCard(
    title: String,
    subtitle: String,
    imageUrl: String?,
    onClick: () -> Unit
) {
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
            if (!imageUrl.isNullOrEmpty()) {
                AsyncImage(
                    model = imageUrl.resize(width = 320),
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
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = title,
            color = appColors.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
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

@Composable
fun StreamRelatedArtistCard(
    title: String,
    imageUrl: String?,
    onClick: () -> Unit
) {
    val appColors = LocalAppColors.current

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(110.dp)
            .clickable { onClick() }
    ) {
        Box(
            modifier = Modifier
                .size(100.dp)
                .clip(CircleShape)
                .background(Color.DarkGray)
        ) {
            if (!imageUrl.isNullOrEmpty()) {
                AsyncImage(
                    model = imageUrl.resize(width = 240),
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    Icons.Default.Person,
                    contentDescription = null,
                    tint = appColors.textSecondary,
                    modifier = Modifier
                        .size(40.dp)
                        .align(Alignment.Center)
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = title,
            color = appColors.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            text = "Artista",
            color = appColors.textSecondary,
            fontSize = 12.sp,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun ArtistBioCard(
    artistName: String,
    initialBio: String?,
    subscriberCount: String?,
    monthlyListeners: String?,
    appColors: AppColors
) {
    var bioText by remember(initialBio, artistName) { mutableStateOf(initialBio) }
    var isExpanded by remember { mutableStateOf(false) }
    var isLoadingBio by remember { mutableStateOf(false) }

    LaunchedEffect(artistName, initialBio) {
        if (bioText.isNullOrBlank()) {
            isLoadingBio = true
            bioText = com.frito.music.data.repository.ArtistBioRepository.fetchWikipediaBio(artistName)
            isLoadingBio = false
        }
    }

    if (!bioText.isNullOrBlank() || !subscriberCount.isNullOrBlank() || !monthlyListeners.isNullOrBlank()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = "Sobre $artistName",
                color = appColors.textPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 12.dp)
            )

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = appColors.surface,
                border = BorderStroke(1.dp, appColors.textSecondary.copy(alpha = 0.14f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp)
                ) {
                    // Estadísticas (Oyentes / Suscriptores) si existen
                    if (!monthlyListeners.isNullOrBlank() || !subscriberCount.isNullOrBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier.padding(bottom = 12.dp)
                        ) {
                            if (!monthlyListeners.isNullOrBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.MusicNote,
                                        contentDescription = null,
                                        tint = Color(0xFF1DB954),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = monthlyListeners,
                                        color = appColors.textPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            if (!subscriberCount.isNullOrBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Person,
                                        contentDescription = null,
                                        tint = appColors.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = subscriberCount,
                                        color = appColors.textSecondary,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }

                    if (!bioText.isNullOrBlank()) {
                        Text(
                            text = bioText!!,
                            color = appColors.textSecondary,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            maxLines = if (isExpanded) Int.MAX_VALUE else 4,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (bioText!!.length > 180) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = if (isExpanded) "Mostrar menos" else "Leer más",
                                color = Color(0xFF1DB954),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clickable { isExpanded = !isExpanded }
                                    .padding(vertical = 4.dp)
                            )
                        }
                    } else if (isLoadingBio) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = Color(0xFF1DB954),
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp
                            )
                        }
                    }
                }
            }
        }
    }
}


