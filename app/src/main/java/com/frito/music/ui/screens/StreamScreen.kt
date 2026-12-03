package com.frito.music.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.frito.music.R
import com.frito.music.utils.resize
import com.frito.music.data.models.StreamableTrack
import com.frito.music.data.repository.YouTubeLoginManager
import com.frito.music.ui.components.YouTubeAccountSwitcherDialog
import com.frito.music.ui.theme.LocalAppColors
import com.frito.music.ui.viewmodels.PlayerViewModel
import com.frito.music.ui.viewmodels.StreamViewModel
import com.music.innertube.models.ArtistItem
import com.music.innertube.models.PlaylistItem
import com.music.innertube.models.SongItem

enum class StreamTab {
    CANCIONES, ARTISTAS, PLAYLISTS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StreamScreen(
    streamViewModel: StreamViewModel,
    playerViewModel: PlayerViewModel,
    onNavigateToArtist: (String) -> Unit = {},
    onNavigateToAlbum: (String) -> Unit = {},
    onNavigateToLogin: () -> Unit = {},
    onNavigateToPlaylists: () -> Unit = {},
    onNavigateToPlaylistDetail: (String) -> Unit = {},
    onNavigateToFavoriteArtists: () -> Unit = {},
    onNavigateToFollowedArtists: () -> Unit = {},
    onNavigateToAllArtists: () -> Unit = {},
    onNavigateToAllAlbums: () -> Unit = {},
    onNavigateToAllVideos: () -> Unit = {},
    onNavigateToExplore: () -> Unit = {},
    onAddAccount: () -> Unit = {},
    onAccountChanged: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenFritoAi: () -> Unit = {}
) {
    val appColors = LocalAppColors.current
    val screenContext = androidx.compose.ui.platform.LocalContext.current

    val searchResults by streamViewModel.searchResults.collectAsState()
    val artistResults by streamViewModel.artistResults.collectAsState()
    val playlistResults by streamViewModel.playlistResults.collectAsState()
    val isSearching by streamViewModel.isSearching.collectAsState()
    val errorMessage by streamViewModel.errorMessage.collectAsState()
    val playbackError by streamViewModel.playbackError.collectAsState()
    val homePage by streamViewModel.homePage.collectAsState()
    val explorePage by streamViewModel.explorePage.collectAsState()
    val isLoadingHome by streamViewModel.isLoadingHome.collectAsState()
    val recentlyPlayed by streamViewModel.recentlyPlayed.collectAsState()
    val homeShelves by streamViewModel.homeShelves.collectAsState()
    val paginatedArtists by streamViewModel.paginatedArtists.collectAsState()

    val accountAvatar by YouTubeLoginManager.accountAvatar.collectAsState()
    val accountName by YouTubeLoginManager.accountName.collectAsState()
    val accountEmail by YouTubeLoginManager.accountEmail.collectAsState()
    val accountHandle by YouTubeLoginManager.accountHandle.collectAsState()
    val savedAccounts by YouTubeLoginManager.savedAccounts.collectAsState()
    val activeAccountId by YouTubeLoginManager.activeAccountId.collectAsState()

    val aiConfig by com.frito.music.data.ai.FritoAiManager.config.collectAsState()
    val aiRecommendations by streamViewModel.aiRecommendations.collectAsState()
    val isLoadingAi by streamViewModel.isLoadingAiRecommendations.collectAsState()
    val aiError by streamViewModel.aiRecommendationsError.collectAsState()

    val searchQuery by streamViewModel.searchQuery.collectAsState()
    var selectedTab by remember { mutableStateOf(StreamTab.CANCIONES) }
    var showAccountSwitcher by remember { mutableStateOf(false) }

    val isLoggedIn by YouTubeLoginManager.isLoggedIn.collectAsState()

    LaunchedEffect(isLoggedIn, activeAccountId, aiConfig.isRecommendationsActive) {
        if (isLoggedIn) {
            if (aiConfig.isRecommendationsActive) {
                streamViewModel.loadAiRecommendationsIfEnabled(screenContext, forceRefresh = false)
            }
        }
    }

    LaunchedEffect(isLoggedIn, activeAccountId) {
        if (isLoggedIn) {
            if (accountAvatar.isEmpty() || accountName.isEmpty()) {
                YouTubeLoginManager.fetchAccountInfo()
            }
            // Al tener sesión activa, si aún no hay contenido, cargar el home bajo demanda
            if (streamViewModel.homeShelves.value.size < 2) {
                streamViewModel.loadHomeContent(forceRefresh = false)
            }
        }
    }
    
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appColors.background)
            .statusBarsPadding()
    ) {
        // Top Bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(
                text = "Stream",
                color = appColors.textPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )

            if (isLoggedIn) {
                // Botón de Artistas Favoritos
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { onNavigateToFavoriteArtists() }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = "Artistas favoritos",
                        tint = Color(0xFFFFD700),
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))

                // Botón Artistas que Sigues (YouTube Music Subscriptions)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { onNavigateToFollowedArtists() }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Subscriptions,
                        contentDescription = "Artistas que sigues",
                        tint = Color(0xFFFF4B4B),
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))

                // Playlists button
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { onNavigateToPlaylists() }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.List,
                        contentDescription = "Listas",
                        tint = appColors.textPrimary
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))

                // Refresh button
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { streamViewModel.loadHomeContent(forceRefresh = true) }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Actualizar Stream",
                        tint = appColors.textPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))

                // Profile button
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { showAccountSwitcher = true }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    if (accountAvatar.isNotEmpty()) {
                        AsyncImage(
                            model = accountAvatar,
                            contentDescription = "Foto de perfil",
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.AccountCircle,
                            contentDescription = "Cuenta",
                            tint = Color(0xFF1DB954),
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
            }
        }
        
        if (!isLoggedIn) {
            StreamLoginPrompt(
                onLoginClick = onNavigateToLogin
            )
        } else {
            // Search Bar + Sugerencias en vivo e historial reciente
            val context = androidx.compose.ui.platform.LocalContext.current
            val suggestions by streamViewModel.searchSuggestions.collectAsState()
            val searchHistory by streamViewModel.searchHistory.collectAsState()
            var contextMenuTrack by remember { mutableStateOf<StreamableTrack?>(null) }

            LaunchedEffect(activeAccountId) {
                streamViewModel.loadSearchHistory(context)
            }

            contextMenuTrack?.let { selected ->
                com.frito.music.ui.components.StreamSongContextSheet(
                    videoId = selected.videoId,
                    title = selected.title,
                    artist = selected.artist,
                    albumName = selected.album,
                    thumbnailUrl = selected.thumbnailUrl,
                    durationMs = selected.durationMs,
                    playerViewModel = playerViewModel,
                    streamViewModel = streamViewModel,
                    onNavigateToArtist = onNavigateToArtist,
                    onNavigateToAlbum = onNavigateToAlbum,
                    onDismiss = { contextMenuTrack = null }
                )
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = {
                    streamViewModel.search(it)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(56.dp),
                placeholder = {
                    Text(
                        text = "Buscar canciones, artistas...",
                        color = appColors.textSecondary,
                        fontSize = 14.sp
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search",
                        tint = appColors.textSecondary
                    )
                },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF333333))
                                .clickable {
                                    streamViewModel.clearSearch()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = "Clear",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                } else null,
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = appColors.textPrimary,
                    unfocusedTextColor = appColors.textPrimary,
                    focusedContainerColor = appColors.surface,
                    unfocusedContainerColor = appColors.surface,
                    unfocusedBorderColor = Color.Transparent,
                    focusedBorderColor = Color.Transparent
                ),
                shape = RoundedCornerShape(12.dp)
            )

            // Sugerencias de búsqueda en vivo o historial reciente de Stream
            val chipsToShow = if (searchQuery.length >= 2) suggestions else if (searchQuery.isEmpty()) searchHistory else emptyList()
            if (chipsToShow.isNotEmpty() && (searchQuery.length >= 2 || searchResults == null)) {
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(chipsToShow.size) { idx ->
                        val chipText = chipsToShow[idx]
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(appColors.surface)
                                .clickable {
                                    streamViewModel.recordSearchQuery(context, chipText)
                                    streamViewModel.search(chipText)
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (searchQuery.isEmpty()) Icons.Default.History else Icons.Default.Search,
                                contentDescription = null,
                                tint = appColors.textSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = chipText,
                                color = appColors.textPrimary,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(12.dp))
            }

            // Error de reproducción (resolución de URL): banner discreto, no bloquea la pantalla
            if (playbackError != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF3D1010))
                        .clickable { streamViewModel.clearPlaybackError() }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "No se pudo reproducir: ${playbackError}. Toca para cerrar.",
                        color = Color(0xFFEF9A9A),
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            // Content
            when {
                isSearching -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = Color(0xFF1DB954))
                    }
                }
                errorMessage != null -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = errorMessage ?: "",
                                color = Color.Red,
                                modifier = Modifier.padding(16.dp)
                            )
                            Button(
                                onClick = {
                                    if (searchQuery.length >= 2) {
                                        streamViewModel.search(searchQuery)
                                    } else {
                                        streamViewModel.loadHomeContent(forceRefresh = true)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = appColors.accent,
                                    contentColor = com.frito.music.ui.theme.textColorForBackground(appColors.accent)
                                )
                            ) {
                                Text("Reintentar")
                            }
                        }
                    }
                }
                searchResults == null && searchQuery.isEmpty() -> {
                    StreamHomeScreen(
                        homeShelves = homeShelves,
                        homePage = homePage,
                        explorePage = explorePage,
                        isLoading = isLoadingHome,
                        recentlyPlayed = recentlyPlayed,
                        onPlaySong = { song, sectionSongs ->
                            streamViewModel.playArtistSong(song, playerViewModel, queueSongs = sectionSongs)
                        },
                        onAlbumClick = { browseId ->
                            onNavigateToAlbum(browseId)
                        },
                        onArtistClick = { browseId ->
                            onNavigateToArtist(browseId)
                        },
                        onSeeAllArtists = onNavigateToAllArtists,
                        onSeeAllAlbums = onNavigateToAllAlbums,
                        onSeeAllVideos = onNavigateToAllVideos,
                        onRefresh = { streamViewModel.loadHomeContent(forceRefresh = true) },
                        onNavigateToExplore = onNavigateToExplore,
                        suggestedArtists = paginatedArtists,
                        showAiRecommendations = aiConfig.isRecommendationsActive,
                        aiBundle = aiRecommendations,
                        isLoadingAi = isLoadingAi,
                        aiError = aiError,
                        aiProviderLabel = "${aiConfig.provider.displayName} • ${aiConfig.model}",
                        onRefreshAiRecommendations = {
                            streamViewModel.loadAiRecommendationsIfEnabled(screenContext, forceRefresh = true)
                        },
                        onOpenAiSettings = onOpenFritoAi,
                        modifier = Modifier.weight(1f)
                    )
                }
                else -> {
                    // Tabs
                    TabRow(
                        selectedTabIndex = selectedTab.ordinal,
                        containerColor = Color.Transparent,
                        contentColor = appColors.textPrimary,
                        divider = { HorizontalDivider(color = Color(0xFF222222)) },
                        indicator = { tabPositions ->
                            TabRowDefaults.SecondaryIndicator(
                                Modifier.tabIndicatorOffset(tabPositions[selectedTab.ordinal]),
                                color = Color(0xFF1DB954),
                                height = 2.dp
                            )
                        }
                    ) {
                        Tab(
                            selected = selectedTab == StreamTab.CANCIONES,
                            onClick = { selectedTab = StreamTab.CANCIONES },
                            text = { 
                                Text(
                                    "Canciones", 
                                    fontWeight = if (selectedTab == StreamTab.CANCIONES) FontWeight.Bold else FontWeight.Normal
                                ) 
                            },
                            selectedContentColor = appColors.textPrimary,
                            unselectedContentColor = appColors.textSecondary
                        )
                        Tab(
                            selected = selectedTab == StreamTab.ARTISTAS,
                            onClick = { selectedTab = StreamTab.ARTISTAS },
                            text = { 
                                Text(
                                    "Artistas", 
                                    fontWeight = if (selectedTab == StreamTab.ARTISTAS) FontWeight.Bold else FontWeight.Normal
                                ) 
                            },
                            selectedContentColor = appColors.textPrimary,
                            unselectedContentColor = appColors.textSecondary
                        )
                        Tab(
                            selected = selectedTab == StreamTab.PLAYLISTS,
                            onClick = { selectedTab = StreamTab.PLAYLISTS },
                            text = { 
                                Text(
                                    "Playlists", 
                                    fontWeight = if (selectedTab == StreamTab.PLAYLISTS) FontWeight.Bold else FontWeight.Normal
                                ) 
                            },
                            selectedContentColor = appColors.textPrimary,
                            unselectedContentColor = appColors.textSecondary
                        )
                    }
                    
                    // Results
                    val results = searchResults
                    val artists = artistResults
                    if (results != null && selectedTab == StreamTab.CANCIONES) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 80.dp, top = 8.dp)
                        ) {
                            items(results, key = { it.videoId }) { track ->
                                StreamTrackItem(
                                    track = track,
                                    onClick = {
                                        if (searchQuery.length >= 2) streamViewModel.recordSearchQuery(context, searchQuery)
                                        streamViewModel.playTrack(track, playerViewModel, queue = results)
                                    },
                                    onMoreClick = { contextMenuTrack = track }
                                )
                            }
                        }
                    } else if (artists != null && selectedTab == StreamTab.ARTISTAS) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 80.dp, top = 8.dp)
                        ) {
                            items(artists, key = { it.id }) { artist ->
                                StreamArtistItem(
                                    artist = artist,
                                    onClick = { onNavigateToArtist(artist.id) }
                                )
                            }
                        }
                    } else if (selectedTab == StreamTab.PLAYLISTS) {
                        val playlists = playlistResults
                        if (playlists != null && playlists.isNotEmpty()) {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(bottom = 80.dp, top = 8.dp)
                            ) {
                                items(playlists, key = { it.id }) { playlist ->
                                    StreamPlaylistItem(
                                        playlist = playlist,
                                        onClick = { onNavigateToPlaylistDetail(playlist.id) }
                                    )
                                }
                            }
                        } else if (playlists != null && playlists.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "No se encontraron listas de reproducción",
                                    color = appColors.textSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Selector multi-cuenta "Cambiar cuenta"
    if (showAccountSwitcher) {
        YouTubeAccountSwitcherDialog(
            accounts = savedAccounts,
            activeAccountId = activeAccountId,
            fallbackName = accountName,
            fallbackEmail = accountEmail,
            fallbackHandle = accountHandle,
            fallbackAvatar = accountAvatar,
            onDismiss = { showAccountSwitcher = false },
            onSwitchAccount = { targetAccountId ->
                showAccountSwitcher = false
                if (YouTubeLoginManager.switchAccount(targetAccountId)) {
                    val switchedName = YouTubeLoginManager.accountName.value.ifBlank { "otra cuenta" }
                    onAccountChanged()
                    android.widget.Toast.makeText(
                        screenContext,
                        "Cambiado a $switchedName",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onAddAccount = {
                showAccountSwitcher = false
                YouTubeLoginManager.prepareWebViewForNewAccount()
                onAddAccount()
            },
            onRemoveAccount = { targetAccountId ->
                val wasActive = targetAccountId == activeAccountId
                YouTubeLoginManager.removeAccount(targetAccountId)
                if (wasActive || !YouTubeLoginManager.isLoggedIn.value) {
                    showAccountSwitcher = false
                    onAccountChanged()
                }
            },
            onOpenSettings = {
                showAccountSwitcher = false
                onOpenSettings()
            }
        )
    }
}

@Composable
fun StreamTrackItem(
    track: StreamableTrack,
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
        // Thumbnail
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF1A1A1A)),
            contentAlignment = Alignment.Center
        ) {
            if (track.thumbnailUrl.isNotEmpty()) {
                AsyncImage(
                    model = track.thumbnailUrl.resize(width = 112),
                    contentDescription = track.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    Icons.Default.MusicNote, 
                    contentDescription = null, 
                    tint = appColors.textSecondary
                )
            }
        }
        
        Spacer(modifier = Modifier.width(16.dp))
        
        // Track Info
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = appColors.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "${track.artist}${track.album?.let { " • $it" } ?: ""}",
                color = appColors.textSecondary,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        
        Spacer(modifier = Modifier.width(6.dp))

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

        // Play Button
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
fun StreamArtistItem(
    artist: ArtistItem,
    onClick: () -> Unit
) {
    val appColors = LocalAppColors.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Artist Image
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(Color(0xFF1A1A1A)),
            contentAlignment = Alignment.Center
        ) {
            if (!artist.thumbnail.isNullOrEmpty()) {
                AsyncImage(
                    model = artist.thumbnail.resize(width = 112),
                    contentDescription = artist.title,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = appColors.textSecondary
                )
            }
        }

        Spacer(modifier = Modifier.width(16.dp))

        // Artist Info
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = artist.title,
                color = appColors.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Artista",
                color = appColors.textSecondary,
                fontSize = 14.sp
            )
        }

        Spacer(modifier = Modifier.width(16.dp))

        // Arrow indicator
        Icon(
            imageVector = Icons.Default.PlayArrow,
            contentDescription = "View Artist",
            tint = appColors.textSecondary,
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
fun StreamPlaylistItem(
    playlist: PlaylistItem,
    onClick: () -> Unit
) {
    val appColors = LocalAppColors.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Thumbnail
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF1A1A1A)),
            contentAlignment = Alignment.Center
        ) {
            if (!playlist.thumbnail.isNullOrEmpty()) {
                AsyncImage(
                    model = playlist.thumbnail.resize(width = 112),
                    contentDescription = playlist.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.List,
                    contentDescription = null,
                    tint = appColors.textSecondary,
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(16.dp))

        // Playlist Details
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.title,
                color = appColors.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            val subtitle = listOfNotNull(playlist.author?.name, playlist.songCountText).filter { it.isNotBlank() }.joinToString(" • ").ifEmpty { "Playlist" }
            Text(
                text = subtitle,
                color = appColors.textSecondary,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun StreamLoginPrompt(
    onLoginClick: () -> Unit
) {
    val appColors = LocalAppColors.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(appColors.surface.copy(alpha = 0.85f))
                .padding(horizontal = 24.dp, vertical = 28.dp)
        ) {
            Text(
                text = "Iniciar sesión para escuchar música por streaming",
                color = appColors.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                lineHeight = 24.sp
            )

            Spacer(modifier = Modifier.height(18.dp))

            Button(
                onClick = onLoginClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF1DB954)
                ),
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .height(54.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AccountCircle,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Iniciar sesión",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = "No nos hacemos responsables por el uso que los usuarios le den a la app ni a las plataformas externas. Iniciar sesión es completamente opcional y no es obligatorio para usar la aplicación.",
                color = appColors.textSecondary,
                fontSize = 12.5.sp,
                textAlign = TextAlign.Center,
                lineHeight = 18.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}
