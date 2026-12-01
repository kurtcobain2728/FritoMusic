package com.frito.music.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.frito.music.data.models.AudioFile
import com.frito.music.data.models.FolderNode
import com.frito.music.data.repository.ArtistArtworkRepository
import com.frito.music.data.repository.HiddenItemsManager
import com.frito.music.ui.theme.AppColors
import com.frito.music.ui.theme.LocalAppColors
import com.frito.music.ui.theme.textColorForBackground
import com.frito.music.ui.viewmodels.HomeViewModel
import com.frito.music.ui.viewmodels.PlayerViewModel
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class SortOption(val label: String) {
    TITLE("Título (A-Z)"),
    ARTIST("Artista"),
    ALBUM("Álbum"),
    RECENT("Reciente"),
    DURATION("Duración")
}

private enum class LibraryTab(val label: String) {
    SONGS("Canciones"),
    ARTISTS("Artistas"),
    ALBUMS("Álbumes"),
    FOLDERS("Carpetas")
}

private data class OfflineArtistGroup(
    val displayName: String,
    val normalizedKey: String,
    val tracks: List<AudioFile>,
    val fallbackCovers: List<String>
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(homeViewModel: HomeViewModel, playerViewModel: PlayerViewModel) {
    val context = LocalContext.current
    val allSongs by homeViewModel.allAudios.collectAsState()
    val rootNode by homeViewModel.rootNode.collectAsState()
    val favorites by playerViewModel.favorites.collectAsState()
    val hiddenItems by HiddenItemsManager.hiddenItems.collectAsState()
    val appColors = LocalAppColors.current

    var selectedTab by remember { mutableStateOf(LibraryTab.SONGS) }
    var selectedSort by remember { mutableStateOf(SortOption.TITLE) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    // Sub-navegación interna dentro de Biblioteca Offline
    var openedArtist by remember { mutableStateOf<OfflineArtistGroup?>(null) }
    var openedAlbum by remember { mutableStateOf<OfflineAlbumGroup?>(null) }
    var openedFolder by remember { mutableStateOf<FolderNode?>(null) }

    // Mapa reactivo de fotos de artistas cacheadas en Room
    val artistArtworkMap by remember(context) {
        ArtistArtworkRepository.observeArtworkMap(context)
    }.collectAsState(initial = emptyMap())

    BackHandler(enabled = openedAlbum != null || openedArtist != null || openedFolder != null || showSearch) {
        when {
            openedAlbum != null -> openedAlbum = null
            openedArtist != null -> openedArtist = null
            openedFolder != null -> openedFolder = null
            showSearch -> {
                showSearch = false
                searchQuery = ""
            }
        }
    }

    val filteredSongs = remember(allSongs, searchQuery) {
        if (searchQuery.isBlank()) allSongs
        else allSongs.filter {
            it.title.contains(searchQuery, ignoreCase = true) ||
                it.artist.contains(searchQuery, ignoreCase = true) ||
                it.album.contains(searchQuery, ignoreCase = true)
        }
    }

    val sortedSongs = remember(selectedSort, filteredSongs) {
        when (selectedSort) {
            SortOption.TITLE -> filteredSongs.sortedBy { it.title.lowercase(Locale.ROOT) }
            SortOption.ARTIST -> filteredSongs.sortedBy { it.artist.lowercase(Locale.ROOT) }
            SortOption.ALBUM -> filteredSongs.sortedBy { it.album.lowercase(Locale.ROOT) }
            SortOption.RECENT -> filteredSongs.sortedByDescending { it.dateAdded }
            SortOption.DURATION -> filteredSongs.sortedByDescending { it.durationMs }
        }
    }

    val artistGroups = remember(filteredSongs) {
        filteredSongs
            .groupBy { ArtistArtworkRepository.normalizeArtistKey(ArtistArtworkRepository.extractPrimaryArtistName(it.artist)) }
            .map { (normKey, tracks) ->
                val display = ArtistArtworkRepository.extractPrimaryArtistName(tracks.first().artist)
                val covers = tracks
                    .mapNotNull { it.albumUri?.takeIf { u -> u.isNotBlank() } }
                    .distinct()
                    .sortedByDescending { it.startsWith("file://") }
                    .take(3)
                OfflineArtistGroup(
                    displayName = display,
                    normalizedKey = normKey,
                    tracks = tracks,
                    fallbackCovers = covers
                )
            }
            .sortedBy { it.displayName.lowercase(Locale.ROOT) }
    }

    // Buscar fotos reales de artistas en segundo plano (suave, cacheado en Room para modo offline)
    LaunchedEffect(selectedTab, artistGroups.size) {
        if (selectedTab == LibraryTab.ARTISTS && artistGroups.isNotEmpty()) {
            ArtistArtworkRepository.prefetchMissingArtworks(
                context = context,
                artistNames = artistGroups.map { it.displayName }
            )
        }
    }

    val albumGroups = remember(filteredSongs) {
        filteredSongs
            .groupBy { it.album.ifBlank { "Álbum Desconocido" }.lowercase(Locale.ROOT) }
            .map { (_, tracks) ->
                val first = tracks.first()
                OfflineAlbumGroup(
                    albumName = first.album.ifBlank { "Álbum Desconocido" },
                    artistName = ArtistArtworkRepository.extractPrimaryArtistName(first.artist),
                    coverUri = tracks.firstOrNull { !it.albumUri.isNullOrBlank() }?.albumUri,
                    tracks = tracks.sortedBy { it.title.lowercase(Locale.ROOT) }
                )
            }
            .sortedBy { it.albumName.lowercase(Locale.ROOT) }
    }

    // Todas las carpetas que contienen música directamente (aplanadas con carátula + conteo)
    val leafFolders = remember(rootNode, hiddenItems, searchQuery) {
        val result = mutableListOf<FolderNode>()
        fun collect(node: FolderNode) {
            if (node.path != "/" && HiddenItemsManager.isFolderHidden(node.path, node.realPath)) return
            if (node.path != "/" && node.audios.isNotEmpty()) {
                if (searchQuery.isBlank() || node.name.contains(searchQuery, ignoreCase = true)) {
                    result.add(node)
                }
            }
            node.subfolders.values.forEach { collect(it) }
        }
        rootNode?.let { collect(it) }
        result.sortedBy { it.name.lowercase(Locale.ROOT) }
    }

    // ── Sub-pantallas de detalle Offline ──
    val activeAlbum = openedAlbum
    if (activeAlbum != null) {
        OfflineAlbumDetailScreen(
            albumGroup = activeAlbum,
            playerViewModel = playerViewModel,
            onBack = { openedAlbum = null }
        )
        return
    }

    val activeArtist = openedArtist
    if (activeArtist != null) {
        OfflineArtistDetailScreen(
            artistName = activeArtist.displayName,
            artistPhotoUrl = artistArtworkMap[activeArtist.normalizedKey],
            songs = activeArtist.tracks,
            playerViewModel = playerViewModel,
            onAlbumClick = { openedAlbum = it },
            onBack = { openedArtist = null }
        )
        return
    }

    val activeFolder = openedFolder
    if (activeFolder != null) {
        val folderGroup = remember(activeFolder) {
            OfflineAlbumGroup(
                albumName = activeFolder.name,
                artistName = activeFolder.getParentDisplayName(),
                coverUri = activeFolder.getRepresentativeArtworkUri(),
                tracks = activeFolder.audios
                    .filterNot { HiddenItemsManager.isAudioHidden(it.path) }
                    .sortedBy { it.title.lowercase(Locale.ROOT) }
            )
        }
        OfflineAlbumDetailScreen(
            albumGroup = folderGroup,
            playerViewModel = playerViewModel,
            onBack = { openedFolder = null }
        )
        return
    }

    val totalDurationMs = remember(allSongs) { allSongs.sumOf { it.durationMs.coerceAtLeast(0L) } }
    val hours = TimeUnit.MILLISECONDS.toHours(totalDurationMs)
    val minutes = TimeUnit.MILLISECONDS.toMinutes(totalDurationMs) % 60

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .statusBarsPadding()
    ) {
        // ── Encabezado + Botones rápidos (Buscar / Ordenar) ──
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tu Biblioteca",
                        color = appColors.textPrimary,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "${allSongs.size} canciones • ${hours}h ${minutes}m",
                        color = appColors.textSecondary,
                        fontSize = 13.5.sp
                    )
                }

                IconButton(onClick = { showSearch = !showSearch }) {
                    Icon(Icons.Rounded.Search, contentDescription = "Buscar", tint = appColors.textPrimary)
                }

                if (selectedTab == LibraryTab.SONGS) {
                    Box {
                        IconButton(onClick = { showSortMenu = true }) {
                            Icon(Icons.Rounded.Sort, contentDescription = "Ordenar", tint = appColors.textPrimary)
                        }
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false },
                            modifier = Modifier.background(appColors.surface)
                        ) {
                            SortOption.entries.forEach { opt ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = opt.label,
                                            color = if (opt == selectedSort) appColors.accent else appColors.textPrimary,
                                            fontWeight = if (opt == selectedSort) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        selectedSort = opt
                                        showSortMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = showSearch) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Buscar en tu biblioteca offline...", color = appColors.textSecondary, fontSize = 14.sp) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = appColors.textSecondary) },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "Limpiar", tint = appColors.textSecondary)
                            }
                        }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = appColors.textPrimary,
                        unfocusedTextColor = appColors.textPrimary,
                        focusedBorderColor = appColors.accent,
                        unfocusedBorderColor = appColors.textSecondary.copy(alpha = 0.25f),
                        focusedContainerColor = appColors.surface.copy(alpha = 0.72f),
                        unfocusedContainerColor = appColors.surface.copy(alpha = 0.55f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // ── Pestañas Reales: Canciones | Artistas | Álbumes | Carpetas ──
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(LibraryTab.entries) { tab ->
                    FilterChipUI(
                        text = tab.label,
                        isSelected = selectedTab == tab,
                        appColors = appColors,
                        onClick = { selectedTab = tab }
                    )
                }
            }
        }

        // ── Contenido según pestaña activa ──
        when (selectedTab) {
            LibraryTab.SONGS -> {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 124.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(key = "songs_actions") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(appColors.surface)
                                    .clickable {
                                        if (sortedSongs.isNotEmpty()) {
                                            if (!playerViewModel.shuffleModeEnabled.value) playerViewModel.toggleShuffle()
                                            playerViewModel.playAudios(sortedSongs.shuffled(), 0)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Shuffle, contentDescription = "Aleatorio", tint = appColors.textPrimary, modifier = Modifier.size(22.dp))
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(appColors.accent)
                                    .clickable {
                                        if (sortedSongs.isNotEmpty()) {
                                            playerViewModel.playAudios(sortedSongs, 0)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.PlayArrow,
                                    contentDescription = "Reproducir",
                                    tint = textColorForBackground(appColors.accent),
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Orden: ${selectedSort.label}",
                                color = appColors.textSecondary,
                                fontSize = 12.5.sp
                            )
                        }
                    }

                    itemsIndexed(sortedSongs, key = { _, song -> song.path }) { index, song ->
                        val isFavorite = favorites.contains(song.path)
                        AudioFileRowUI(
                            song = song,
                            isFavorite = isFavorite,
                            appColors = appColors,
                            onToggleFavorite = { playerViewModel.toggleFavorite(song.path) },
                            onClick = { playerViewModel.playAudios(sortedSongs, index) }
                        )
                    }
                }
            }

            // ── Vista Artistas Offline: Cuadrícula circular de 4 columnas (exacta a Captura 2) ──
            LibraryTab.ARTISTS -> {
                if (artistGroups.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No hay artistas en tu biblioteca offline", color = appColors.textSecondary)
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 128.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(artistGroups, key = { it.normalizedKey }) { artist ->
                            val cachedPhoto = artistArtworkMap[artist.normalizedKey]
                            OfflineArtistGridCircle(
                                artistName = artist.displayName,
                                photoUrl = cachedPhoto,
                                fallbackCovers = artist.fallbackCovers,
                                appColors = appColors,
                                onClick = { openedArtist = artist }
                            )
                        }
                    }
                }
            }

            // ── Vista Álbumes Offline: Cuadrícula 2 columnas con carátulas grandes + botón Play ──
            LibraryTab.ALBUMS -> {
                if (albumGroups.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No hay álbumes en tu biblioteca offline", color = appColors.textSecondary)
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 128.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(albumGroups, key = { "${it.albumName}_${it.artistName}" }) { group ->
                            OfflineAlbumGridCard(
                                group = group,
                                appColors = appColors,
                                onClick = { openedAlbum = group },
                                onPlayClick = { playerViewModel.playAudios(group.tracks, 0) }
                            )
                        }
                    }
                }
            }

            // ── Vista Carpetas en Biblioteca ──
            LibraryTab.FOLDERS -> {
                if (leafFolders.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No se encontraron carpetas con música", color = appColors.textSecondary)
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 128.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(leafFolders, key = { it.path }) { folder ->
                            val coverCandidates = remember(folder.path) { folder.getRepresentativeArtworkCandidates() }
                            val durationMs = remember(folder.path) { folder.audios.sumOf { it.durationMs.coerceAtLeast(0L) } }
                            PowerampFolderRow(
                                folderName = folder.name,
                                parentName = folder.getParentDisplayName(),
                                songCount = folder.audios.size,
                                totalDurationMs = durationMs,
                                coverUri = coverCandidates.firstOrNull(),
                                coverCandidates = coverCandidates,
                                appColors = appColors,
                                onClick = { openedFolder = folder }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflineArtistGridCircle(
    artistName: String,
    photoUrl: String?,
    fallbackCovers: List<String>,
    appColors: AppColors,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val candidates = remember(photoUrl, fallbackCovers) {
        buildList {
            if (!photoUrl.isNullOrBlank()) add(photoUrl)
            fallbackCovers.forEach { if (!contains(it)) add(it) }
        }
    }
    var candidateIdx by remember(candidates) { mutableIntStateOf(0) }
    val activeUri = candidates.getOrNull(candidateIdx)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .aspectRatio(1f)
                .fillMaxWidth()
                .clip(CircleShape)
                .background(
                    if (appColors.isDark) Color(0xFF1F1D21) else appColors.surface
                ),
            contentAlignment = Alignment.Center
        ) {
            // Placeholder limpio detrás (visible al instante mientras decodifica o si no hay imagen)
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = null,
                    tint = appColors.textSecondary.copy(alpha = 0.55f),
                    modifier = Modifier
                        .size(34.dp)
                        .offset(x = (-4).dp)
                )
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = appColors.textSecondary.copy(alpha = 0.65f),
                    modifier = Modifier
                        .size(18.dp)
                        .offset(x = 13.dp, y = 4.dp)
                )
            }

            if (!activeUri.isNullOrBlank()) {
                val request = remember(activeUri, context) {
                    ImageRequest.Builder(context)
                        .data(activeUri)
                        .size(200)
                        .allowRgb565(true)
                        .crossfade(120)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = artistName,
                    contentScale = ContentScale.Crop,
                    onError = { candidateIdx++ },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = artistName,
            color = appColors.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun OfflineAlbumGridCard(
    group: OfflineAlbumGroup,
    appColors: AppColors,
    onClick: () -> Unit,
    onPlayClick: () -> Unit
) {
    val context = LocalContext.current
    val coverCandidates = remember(group.albumName, group.coverUri, group.tracks) {
        buildList {
            if (!group.coverUri.isNullOrBlank()) add(group.coverUri)
            group.tracks.forEach { t ->
                val u = t.albumUri
                if (!u.isNullOrBlank() && !contains(u) && size < 4) add(u)
            }
        }
    }
    var candidateIdx by remember(coverCandidates) { mutableIntStateOf(0) }
    val activeCover = coverCandidates.getOrNull(candidateIdx)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(appColors.surface),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Album,
                contentDescription = null,
                tint = appColors.textSecondary.copy(alpha = 0.55f),
                modifier = Modifier.size(54.dp)
            )
            if (!activeCover.isNullOrBlank()) {
                val request = remember(activeCover, context) {
                    ImageRequest.Builder(context)
                        .data(activeCover)
                        .size(260)
                        .allowRgb565(true)
                        .crossfade(120)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = group.albumName,
                    contentScale = ContentScale.Crop,
                    onError = { candidateIdx++ },
                    modifier = Modifier.fillMaxSize()
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .clickable(onClick = onPlayClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Reproducir álbum",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = group.albumName,
            color = appColors.textPrimary,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "${group.artistName} • ${group.tracks.size}",
            color = appColors.textSecondary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun FilterChipUI(text: String, isSelected: Boolean, appColors: AppColors, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (isSelected) appColors.accent else appColors.surface)
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = text,
            color = if (isSelected) textColorForBackground(appColors.accent) else appColors.textPrimary,
            fontSize = 14.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
fun AudioFileRowUI(
    song: AudioFile,
    isFavorite: Boolean,
    appColors: AppColors,
    onToggleFavorite: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val durationText = String.format(
        Locale.US,
        "%02d:%02d",
        TimeUnit.MILLISECONDS.toMinutes(song.durationMs),
        TimeUnit.MILLISECONDS.toSeconds(song.durationMs) -
            TimeUnit.MINUTES.toSeconds(TimeUnit.MILLISECONDS.toMinutes(song.durationMs))
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (song.albumUri != null) {
            val context = LocalContext.current
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(song.albumUri)
                    .crossfade(300)
                    .build(),
                contentDescription = "Album Art",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(appColors.surface),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = appColors.textSecondary)
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                color = appColors.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = song.artist,
                color = appColors.textSecondary,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(appColors.surface)
                .padding(horizontal = 5.dp, vertical = 2.dp)
        ) {
            val extension = song.path.substringAfterLast('.', "N/A").uppercase(Locale.ROOT)
            Text(
                text = extension,
                color = appColors.textSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        Icon(
            imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
            contentDescription = "Like",
            tint = if (isFavorite) Color(0xFFFF6B6B) else appColors.textSecondary,
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .then(if (onToggleFavorite != null) Modifier.clickable { onToggleFavorite() } else Modifier)
                .padding(4.dp)
        )

        Spacer(modifier = Modifier.width(10.dp))

        Text(
            text = durationText,
            color = appColors.textSecondary,
            fontSize = 13.5.sp
        )
    }
}
