package com.frito.music

import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.frito.music.ui.components.BottomNavBar
import com.frito.music.ui.components.HomeSelectionBottomBar
import com.frito.music.ui.components.MiniPlayer
import com.frito.music.ui.screens.*
import com.frito.music.ui.theme.AppAnimations
import com.frito.music.ui.theme.FritoMusicTheme
import com.frito.music.ui.theme.LocalAppColors
import com.frito.music.ui.theme.ThemeViewModel
import com.frito.music.ui.viewmodels.HomeViewModel
import com.frito.music.ui.viewmodels.OnlineLibraryViewModel
import com.frito.music.ui.viewmodels.PlayerViewModel
import com.frito.music.ui.viewmodels.StreamViewModel
import com.frito.music.utils.FastBlurTransformation
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first

data class StreamNavEntry(
    val screen: String,
    val artistId: String? = null,
    val albumId: String? = null,
    val playlistId: String? = null,
    val artistName: String? = null
)

class MainActivity : ComponentActivity() {

    private var pendingShortcut: ((String) -> Unit)? = null

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val sc = intent.getStringExtra("shortcut")
        if (!sc.isNullOrBlank()) {
            pendingShortcut?.invoke(sc)
            intent.removeExtra("shortcut")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Edge-to-edge: dibuja bajo status/navigation bar. Los insets se manejan
        // con WindowInsets en Compose (ver padding de headers en pantallas).
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("FritoMusicPrefs", android.content.Context.MODE_PRIVATE)
        val hasCompletedOnboardingInitial = prefs.getBoolean("has_completed_onboarding", false)

        setContent {
            var showOnboarding by remember { mutableStateOf(!hasCompletedOnboardingInitial) }
            val themeViewModel: ThemeViewModel = viewModel()
            val homeViewModel: HomeViewModel = viewModel()
            val playerViewModel: PlayerViewModel = viewModel()
            val streamViewModel: StreamViewModel = viewModel()
            val onlineLibraryViewModel: OnlineLibraryViewModel = viewModel()

            val themeMode by themeViewModel.themeMode.collectAsState()
            val accentColor by themeViewModel.accentColor.collectAsState()
            val backgroundImageUri by themeViewModel.backgroundImageUri.collectAsState()
            val backgroundBlur by themeViewModel.backgroundBlur.collectAsState()
            val isDark = themeViewModel.isDarkThemeActive()

            FritoMusicTheme(
                themeMode = themeMode,
                accentColorValue = accentColor,
                backgroundImageUri = backgroundImageUri,
                isDark = isDark
            ) {
                if (showOnboarding) {
                    com.frito.music.ui.screens.OnboardingScreen(
                        onFinish = {
                            prefs.edit().putBoolean("has_completed_onboarding", true).apply()
                            showOnboarding = false
                            homeViewModel.rescan()
                        }
                    )
                } else {
                    // rememberSaveable: el estado de navegación sobrevive rotaciones
                    var currentTab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("inicio") }
                    var currentSubScreen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
                    var showPlayerScreen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                    var selectedPlaylistId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
                    var selectedStreamArtistId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
                    var selectedStreamArtistName by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
                    var selectedStreamAlbumId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
                    var selectedStreamPlaylistId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
                    var playlistsInitialTab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
                    var isNavigatingBack by remember { mutableStateOf(false) }
                    var showYouTubeLogin by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                    var pendingShuffle by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

                    // Gestión de accesos rápidos desde el launcher (App Shortcuts)
                    LaunchedEffect(Unit) {
                        pendingShortcut = { sc ->
                            showYouTubeLogin = false
                            showPlayerScreen = false
                            when (sc) {
                                "search" -> {
                                    currentTab = "stream"
                                    currentSubScreen = null
                                }
                                "favorites" -> {
                                    currentTab = "mas"
                                    currentSubScreen = "favoritos"
                                }
                                "library" -> {
                                    currentTab = "inicio"
                                    currentSubScreen = null
                                }
                                "shuffle" -> {
                                    currentTab = "inicio"
                                    currentSubScreen = null
                                    val audios = homeViewModel.allAudios.value
                                    if (audios.isNotEmpty()) {
                                        playerViewModel.playAudios(audios.shuffled(), 0)
                                    } else {
                                        pendingShuffle = true
                                    }
                                }
                            }
                        }
                        val initialSc = intent?.getStringExtra("shortcut")
                        if (!initialSc.isNullOrBlank()) {
                            pendingShortcut?.invoke(initialSc)
                            intent?.removeExtra("shortcut")
                        }
                    }

                    // Completar reproducción aleatoria en arranque frío una vez MediaScanner termina
                    LaunchedEffect(pendingShuffle) {
                        if (pendingShuffle) {
                            val audios = homeViewModel.allAudios.filter { it.isNotEmpty() }.first()
                            playerViewModel.playAudios(audios.shuffled(), 0)
                            pendingShuffle = false
                        }
                    }

                    val streamNavStack = androidx.compose.runtime.saveable.rememberSaveable(
                        saver = androidx.compose.runtime.saveable.listSaver(
                            save = { list ->
                                list.map {
                                    "${Uri.encode(it.screen)}|" +
                                        "${Uri.encode(it.artistId.orEmpty())}|" +
                                        "${Uri.encode(it.albumId.orEmpty())}|" +
                                        "${Uri.encode(it.playlistId.orEmpty())}|" +
                                        Uri.encode(it.artistName.orEmpty())
                                }
                            },
                            restore = { savedList ->
                                val list = mutableStateListOf<StreamNavEntry>()
                                savedList.forEach { str ->
                                    val parts = str.split("|")
                                    list.add(
                                        StreamNavEntry(
                                            screen = Uri.decode(parts.getOrElse(0) { "" }),
                                            artistId = Uri.decode(parts.getOrNull(1).orEmpty()).ifEmpty { null },
                                            albumId = Uri.decode(parts.getOrNull(2).orEmpty()).ifEmpty { null },
                                            playlistId = Uri.decode(parts.getOrNull(3).orEmpty()).ifEmpty { null },
                                            artistName = Uri.decode(parts.getOrNull(4).orEmpty()).ifEmpty { null }
                                        )
                                    )
                                }
                                list
                            }
                        )
                    ) {
                        mutableStateListOf<StreamNavEntry>()
                    }

                    val pushStreamScreen: (StreamNavEntry) -> Unit = { entry ->
                        isNavigatingBack = false
                        streamNavStack.add(entry)
                        currentSubScreen = entry.screen
                        if (entry.artistId != null) selectedStreamArtistId = entry.artistId
                        if (entry.albumId != null) selectedStreamAlbumId = entry.albumId
                        if (entry.playlistId != null) selectedStreamPlaylistId = entry.playlistId
                        if (entry.artistName != null) selectedStreamArtistName = entry.artistName
                    }

                    val popStreamScreen: () -> Boolean = {
                        isNavigatingBack = true
                        if (streamNavStack.isNotEmpty()) {
                            streamNavStack.removeAt(streamNavStack.lastIndex)
                        }
                        if (streamNavStack.isNotEmpty()) {
                            val prev = streamNavStack.last()
                            currentSubScreen = prev.screen
                            selectedStreamArtistId = prev.artistId
                            selectedStreamAlbumId = prev.albumId
                            selectedStreamPlaylistId = prev.playlistId
                            selectedStreamArtistName = prev.artistName
                            true
                        } else {
                            currentSubScreen = null
                            selectedStreamArtistId = null
                            selectedStreamAlbumId = null
                            selectedStreamPlaylistId = null
                            selectedStreamArtistName = null
                            false
                        }
                    }

                    LaunchedEffect(currentSubScreen) {
                        if (currentSubScreen == null) {
                            streamNavStack.clear()
                            selectedStreamArtistId = null
                            selectedStreamAlbumId = null
                            selectedStreamPlaylistId = null
                            selectedStreamArtistName = null
                        }
                    }

                    val currentAudio by playerViewModel.currentAudio.collectAsState()
                    val isHomeSelectionMode by homeViewModel.isSelectionMode.collectAsState()
                    val selectedFolders by homeViewModel.selectedFolderPaths.collectAsState()
                    val selectedAudios by homeViewModel.selectedAudioPaths.collectAsState()

                    val context = androidx.compose.ui.platform.LocalContext.current
                    var backPressedTime by remember { mutableStateOf(0L) }

                    // Re-escanear la biblioteca cuando una descarga NUEVA termina con éxito,
                    // evitando rescaneos masivos en el arranque inicial.
                    androidx.compose.runtime.DisposableEffect(homeViewModel, context) {
                        val seenSucceeded = HashSet<String>()
                        var isInitialLoad = true
                        val observer = androidx.lifecycle.Observer<MutableList<androidx.work.WorkInfo>> { infos ->
                            val succeeded = infos.filter { it.state == androidx.work.WorkInfo.State.SUCCEEDED }
                            if (isInitialLoad) {
                                succeeded.forEach { seenSucceeded.add(it.id.toString()) }
                                isInitialLoad = false
                                return@Observer
                            }
                            var hasNew = false
                            succeeded.forEach { info ->
                                if (seenSucceeded.add(info.id.toString())) {
                                    hasNew = true
                                }
                            }
                            if (hasNew) {
                                homeViewModel.rescan()
                            }
                        }
                        val liveData = androidx.work.WorkManager.getInstance(context)
                            .getWorkInfosByTagLiveData("download")
                        liveData.observeForever(observer)
                        onDispose { liveData.removeObserver(observer) }
                    }

                androidx.activity.compose.BackHandler(enabled = true) {
                    if (showPlayerScreen) {
                        showPlayerScreen = false
                    } else if (showYouTubeLogin) {
                        showYouTubeLogin = false
                    } else if (currentSubScreen == null && currentTab == "inicio" && isHomeSelectionMode) {
                        homeViewModel.exitSelectionMode()
                    } else if (currentSubScreen == "playlist_detail") {
                        isNavigatingBack = true
                        currentSubScreen = "listas"
                        selectedPlaylistId = null
                    } else if (currentSubScreen?.startsWith("stream_") == true) {
                        if (!popStreamScreen()) {
                            currentSubScreen = null
                        }
                    } else if (currentSubScreen == "online_playlist_detail") {
                        isNavigatingBack = true
                        currentSubScreen = "listas"
                        selectedStreamPlaylistId = null
                    } else if (currentSubScreen != null) {
                        isNavigatingBack = true
                        currentSubScreen = null
                    } else if (currentTab == "stream" && (streamViewModel.searchResults.value != null || streamViewModel.isSearching.value)) {
                        streamViewModel.clearSearch()
                    } else if (currentTab == "inicio" &&
                        homeViewModel.currentNode.value != null &&
                        homeViewModel.currentNode.value?.path != "/") {
                        // Estamos en Home dentro de una carpeta: atrás sube de carpeta.
                        // (Un único BackHandler central evita la competencia entre
                        //  el de MainActivity y el de HomeScreen.)
                        homeViewModel.navigateUp()
                    } else {
                        val currentTime = System.currentTimeMillis()
                        if (currentTime - backPressedTime < 2000) {
                            (context as? android.app.Activity)?.finish()
                        } else {
                            backPressedTime = currentTime
                            android.widget.Toast.makeText(context, "Presiona atrás de nuevo para salir", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                }

                val appColors = LocalAppColors.current

                Box(modifier = Modifier.fillMaxSize()) {
                    // Pintar fondo global si existe con soporte de blur en todos los Android (API 26+)
                    if (backgroundImageUri != null) {
                        val currentContext = androidx.compose.ui.platform.LocalContext.current
                        val imageRequest = remember(backgroundImageUri, backgroundBlur) {
                            coil.request.ImageRequest.Builder(currentContext)
                                .data(backgroundImageUri)
                                .crossfade(true)
                                .apply {
                                    if (backgroundBlur > 0f && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                                        transformations(FastBlurTransformation(radius = backgroundBlur.toInt()))
                                    }
                                }
                                .build()
                        }

                        AsyncImage(
                            model = imageRequest,
                            contentDescription = "Background",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (backgroundBlur > 0f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                                        Modifier.blur(radius = backgroundBlur.dp)
                                    else Modifier
                                )
                        )

                        // Capa oscura sutil (Scrim) para máxima legibilidad de textos y controles sobre cualquier wallpaper
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.35f))
                        )
                    }

                    // YouTube Login Screen
                    if (showYouTubeLogin) {
                        YouTubeLoginScreen(
                            onBack = { showYouTubeLogin = false },
                            onLoginSuccess = { showYouTubeLogin = false }
                        )
                    } else {
                    Scaffold(
                        // Con edge-to-edge activo, el fondo (color o imagen) se dibuja
                        // bajo las barras del sistema. Las pantallas ya traen su propio
                        // margen superior (48dp >= altura de la status bar), así que
                        // desactivamos el inset por defecto del Scaffold para no duplicar.
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                        bottomBar = {
                            Column(modifier = Modifier.navigationBarsPadding()) {
                                // MiniPlayer con animación suave de aparición/desaparición
                                AnimatedVisibility(
                                    visible = currentAudio != null,
                                    enter = fadeIn(tween(250, easing = FastOutSlowInEasing)) +
                                            expandVertically(tween(300, easing = FastOutSlowInEasing)),
                                    exit = fadeOut(tween(200, easing = FastOutSlowInEasing)) +
                                            shrinkVertically(tween(250, easing = FastOutSlowInEasing))
                                ) {
                                    MiniPlayer(
                                        viewModel = playerViewModel,
                                        onClick = { showPlayerScreen = true },
                                        onSwipeUp = { showPlayerScreen = true }
                                    )
                                }
                                // La barra inferior se oculta/muestra con animación
                                // real según haya subpantalla abierta o estemos en modo selección múltiple
                                AnimatedVisibility(
                                    visible = currentSubScreen == null && !isHomeSelectionMode,
                                    enter = fadeIn(tween(AppAnimations.DURATION_FAST)) +
                                            expandVertically(tween(AppAnimations.DURATION_MEDIUM, easing = FastOutSlowInEasing)),
                                    exit = fadeOut(tween(150)) +
                                            shrinkVertically(tween(AppAnimations.DURATION_FAST, easing = FastOutSlowInEasing))
                                ) {
                                    BottomNavBar(
                                        currentTab = currentTab,
                                        onTabSelected = {
                                            homeViewModel.exitSelectionMode()
                                            currentTab = it
                                        }
                                    )
                                }

                                // En modo selección múltiple, esta barra toma el lugar exacto de la barra de navegación
                                AnimatedVisibility(
                                    visible = currentSubScreen == null && isHomeSelectionMode,
                                    enter = fadeIn(tween(AppAnimations.DURATION_FAST)) +
                                            expandVertically(tween(AppAnimations.DURATION_MEDIUM, easing = FastOutSlowInEasing)),
                                    exit = fadeOut(tween(150)) +
                                            shrinkVertically(tween(AppAnimations.DURATION_FAST, easing = FastOutSlowInEasing))
                                 ) {
                                    val count = selectedFolders.size + selectedAudios.size
                                    HomeSelectionBottomBar(
                                        selectedCount = count,
                                        onCancel = {
                                            homeViewModel.exitSelectionMode()
                                        },
                                        onPlaySelected = {
                                            val audios = homeViewModel.getSelectedAudioFiles()
                                            if (audios.isNotEmpty()) {
                                                playerViewModel.playAudios(audios, 0)
                                                homeViewModel.exitSelectionMode()
                                            }
                                        },
                                        onHideSelected = {
                                            homeViewModel.hideSelected()
                                        },
                                        onDeleteSelected = {
                                            homeViewModel.requestDeleteMultiple()
                                        },
                                        onRenameSelected = {
                                            homeViewModel.requestRenameSelected()
                                        }
                                    )
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                        containerColor = appColors.background
                    ) { innerPadding ->
                        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                        val layoutDir = LocalLayoutDirection.current
                        Surface(
                            modifier = Modifier
                                .padding(
                                    start = innerPadding.calculateStartPadding(layoutDir),
                                    top = innerPadding.calculateTopPadding(),
                                    end = innerPadding.calculateEndPadding(layoutDir),
                                    bottom = if (innerPadding.calculateBottomPadding() > 0.dp) {
                                        innerPadding.calculateBottomPadding()
                                    } else {
                                        navBarBottom
                                    }
                                )
                                .fillMaxSize(),
                            color = Color.Transparent
                        ) {
                            // ── Animación de subpantallas (Más → Favoritos, Ecualizador…) ──
                            // Slide lateral + escala de profundidad: la pantalla entra
                            // "creciendo" desde 0.97 y al volver se aleja suavemente.
                            AnimatedContent(
                                targetState = currentSubScreen,
                                transitionSpec = {
                                    val slideSpec = AppAnimations.screenSlideOffsetTween()
                                    val scaleSpec = tween<Float>(
                                        AppAnimations.DURATION_MEDIUM,
                                        easing = FastOutSlowInEasing
                                    )
                                    if (!isNavigatingBack && targetState != null) {
                                        // Entrando a una subpantalla: crece desde la derecha
                                        (slideInHorizontally(
                                            initialOffsetX = { fullWidth -> (fullWidth * 0.45f).toInt() },
                                            animationSpec = slideSpec
                                        ) +
                                            scaleIn(initialScale = 0.97f, animationSpec = scaleSpec) +
                                            fadeIn(AppAnimations.quickFadeTween()))
                                            .togetherWith(
                                                slideOutHorizontally(
                                                    targetOffsetX = { fullWidth -> -(fullWidth * 0.18f).toInt() },
                                                    animationSpec = slideSpec
                                                ) +
                                                    scaleOut(targetScale = 0.96f, animationSpec = scaleSpec) +
                                                    fadeOut(tween(200, easing = FastOutSlowInEasing))
                                            )
                                    } else {
                                        // Volviendo hacia atrás: entra desde la izquierda y sale hacia la derecha
                                        (slideInHorizontally(
                                            initialOffsetX = { fullWidth -> -(fullWidth * 0.45f).toInt() },
                                            animationSpec = slideSpec
                                        ) +
                                            scaleIn(initialScale = 0.97f, animationSpec = scaleSpec) +
                                            fadeIn(AppAnimations.quickFadeTween()))
                                            .togetherWith(
                                                slideOutHorizontally(
                                                    targetOffsetX = { fullWidth -> (fullWidth * 0.18f).toInt() },
                                                    animationSpec = slideSpec
                                                ) +
                                                    scaleOut(targetScale = 0.95f, animationSpec = scaleSpec) +
                                                    fadeOut(tween(200, easing = FastOutSlowInEasing))
                                            )
                                    }
                                },
                                label = "SubScreenAnimation"
                            ) { subScreen ->
                                if (subScreen != null) {
                                    when (subScreen) {
                                        "favoritos" -> FavoritesScreen(
                                            homeViewModel = homeViewModel,
                                            playerViewModel = playerViewModel,
                                            onlineLibraryViewModel = onlineLibraryViewModel,
                                            streamViewModel = streamViewModel,
                                            onBack = {
                                                isNavigatingBack = true
                                                currentSubScreen = null
                                            }
                                        )
                                        "listas" -> PlaylistsScreen(
                                            playerViewModel = playerViewModel,
                                            onlineLibraryViewModel = onlineLibraryViewModel,
                                            initialTab = playlistsInitialTab,
                                            onNavigateToOnlinePlaylist = { playlistId ->
                                                selectedStreamPlaylistId = playlistId
                                                currentSubScreen = "online_playlist_detail"
                                            },
                                            onBack = {
                                                isNavigatingBack = true
                                                playlistsInitialTab = 0
                                                currentSubScreen = null
                                            },
                                            onPlaylistClick = { playlist ->
                                                selectedPlaylistId = playlist.id
                                                currentSubScreen = "playlist_detail"
                                            },
                                            onNavigateToLogin = {
                                                showYouTubeLogin = true
                                            }
                                        )
                                        "playlist_detail" -> {
                                            val playlists by playerViewModel.playlists.collectAsState(initial = emptyList())
                                            val playlist = playlists.find { it.id == selectedPlaylistId }
                                            if (playlist != null) {
                                                PlaylistDetailScreen(
                                                    playlist = playlist,
                                                    homeViewModel = homeViewModel,
                                                    playerViewModel = playerViewModel,
                                                    onBack = {
                                                        isNavigatingBack = true
                                                        currentSubScreen = "listas"
                                                        selectedPlaylistId = null
                                                    }
                                                )
                                            } else {
                                                LaunchedEffect(selectedPlaylistId, playlists) {
                                                    if (selectedPlaylistId == null || playlists.isNotEmpty()) {
                                                        isNavigatingBack = true
                                                        currentSubScreen = "listas"
                                                        selectedPlaylistId = null
                                                    }
                                                }
                                            }
                                        }
                                        "ecualizador" -> EqualizerScreen(playerViewModel = playerViewModel, onBack = { isNavigatingBack = true; currentSubScreen = null })
                                        "apariencia" -> AppearanceScreen(themeViewModel = themeViewModel, onBack = { isNavigatingBack = true; currentSubScreen = null })
                                        "donaciones" -> DonationsScreen(onBack = { isNavigatingBack = true; currentSubScreen = null })
                                        "gestor_descargas" -> DownloadsManagerScreen(onBack = { isNavigatingBack = true; currentSubScreen = null })
                                        "ocultos" -> HiddenItemsScreen(homeViewModel = homeViewModel, onBack = { isNavigatingBack = true; currentSubScreen = null })
                                        "recap" -> RecapScreen(onBack = { isNavigatingBack = true; currentSubScreen = null })
                                        "calidades" -> StreamQualityScreen(playerViewModel = playerViewModel, onBack = { isNavigatingBack = true; currentSubScreen = null })
                                        "crossfade" -> CrossfadeSettingsScreen(onBack = { isNavigatingBack = true; currentSubScreen = null })
                                        "almacenamiento" -> StorageCacheScreen(onBack = { isNavigatingBack = true; currentSubScreen = null })
                                        "playlist_migrate" -> PlaylistMigrateScreen(
                                            onlineLibraryViewModel = onlineLibraryViewModel,
                                            streamViewModel = streamViewModel,
                                            onNavigateToLogin = { showYouTubeLogin = true },
                                            onNavigateToPlaylists = {
                                                isNavigatingBack = true
                                                playlistsInitialTab = 1
                                                currentSubScreen = "listas"
                                            },
                                            onBack = {
                                                isNavigatingBack = true
                                                currentSubScreen = null
                                            }
                                        )
                                        "stream_artist_detail" -> {
                                            selectedStreamArtistId?.let { id ->
                                                StreamArtistDetailScreen(
                                                    artistId = id,
                                                    streamViewModel = streamViewModel,
                                                    playerViewModel = playerViewModel,
                                                    onNavigateToAlbum = { albumId ->
                                                        pushStreamScreen(StreamNavEntry(screen = "stream_album_detail", albumId = albumId))
                                                    },
                                                    onNavigateToArtist = { relatedArtistId ->
                                                        pushStreamScreen(StreamNavEntry(screen = "stream_artist_detail", artistId = relatedArtistId))
                                                    },
                                                    onNavigateToArtistVideos = { artistId, artistName ->
                                                        pushStreamScreen(StreamNavEntry(screen = "stream_artist_videos", artistId = artistId, artistName = artistName))
                                                    },
                                                    onBack = {
                                                        popStreamScreen()
                                                    }
                                                )
                                            }
                                        }
                                        "stream_album_detail" -> {
                                            selectedStreamAlbumId?.let { albumId ->
                                                StreamAlbumDetailScreen(
                                                    albumId = albumId,
                                                    streamViewModel = streamViewModel,
                                                    playerViewModel = playerViewModel,
                                                    onBack = {
                                                        popStreamScreen()
                                                    }
                                                )
                                            }
                                        }
                                        "stream_playlists" -> {
                                            StreamPlaylistsScreen(
                                                streamViewModel = streamViewModel,
                                                onPlaylistClick = { playlistId ->
                                                    pushStreamScreen(StreamNavEntry(screen = "stream_playlist_detail", playlistId = playlistId))
                                                },
                                                onLoginClick = {
                                                    showYouTubeLogin = true
                                                },
                                                onBack = {
                                                    popStreamScreen()
                                                }
                                            )
                                        }
                                        "stream_playlist_detail" -> {
                                            selectedStreamPlaylistId?.let { playlistId ->
                                                YouTubePlaylistDetailScreen(
                                                    playlistId = playlistId,
                                                    streamViewModel = streamViewModel,
                                                    playerViewModel = playerViewModel,
                                                    onBack = {
                                                        popStreamScreen()
                                                    }
                                                )
                                            }
                                        }
                                        "online_playlist_detail" -> {
                                            selectedStreamPlaylistId?.let { pid ->
                                                OnlinePlaylistDetailScreen(
                                                    playlistId = pid,
                                                    onlineLibraryViewModel = onlineLibraryViewModel,
                                                    streamViewModel = streamViewModel,
                                                    playerViewModel = playerViewModel,
                                                    onBack = {
                                                        isNavigatingBack = true
                                                        currentSubScreen = "listas"
                                                        selectedStreamPlaylistId = null
                                                    }
                                                )
                                            }
                                        }
                                        "stream_favorite_artists" -> {
                                            StreamFavoriteArtistsScreen(
                                                onArtistClick = { id ->
                                                    pushStreamScreen(StreamNavEntry(screen = "stream_artist_detail", artistId = id))
                                                },
                                                onBack = { popStreamScreen() }
                                            )
                                        }
                                        "stream_all_artists" -> {
                                            StreamAllArtistsScreen(
                                                streamViewModel = streamViewModel,
                                                onArtistClick = { id ->
                                                    pushStreamScreen(StreamNavEntry(screen = "stream_artist_detail", artistId = id))
                                                },
                                                onBack = { popStreamScreen() }
                                            )
                                        }
                                        "stream_followed_artists" -> {
                                            StreamFollowedArtistsScreen(
                                                streamViewModel = streamViewModel,
                                                onArtistClick = { id ->
                                                    pushStreamScreen(StreamNavEntry(screen = "stream_artist_detail", artistId = id))
                                                },
                                                onBack = { popStreamScreen() }
                                            )
                                        }
                                        "stream_all_albums" -> {
                                            StreamAllAlbumsScreen(
                                                streamViewModel = streamViewModel,
                                                onAlbumClick = { albumId ->
                                                    pushStreamScreen(StreamNavEntry(screen = "stream_album_detail", albumId = albumId))
                                                },
                                                onBack = { popStreamScreen() }
                                            )
                                        }
                                        "stream_all_videos" -> {
                                            StreamAllVideosScreen(
                                                streamViewModel = streamViewModel,
                                                playerViewModel = playerViewModel,
                                                onBack = { popStreamScreen() }
                                            )
                                        }
                                        "stream_artist_videos" -> {
                                            StreamArtistVideosScreen(
                                                artistId = selectedStreamArtistId.orEmpty(),
                                                artistName = selectedStreamArtistName.orEmpty(),
                                                streamViewModel = streamViewModel,
                                                playerViewModel = playerViewModel,
                                                onBack = { popStreamScreen() }
                                            )
                                        }
                                        else -> {
                                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                Text("Pantalla en construcción", color = appColors.textPrimary)
                                            }
                                        }
                                    }
                                } else {
                                    // ── Transición entre tabs principal ──
                                    // Desliza según la dirección real del cambio
                                    // (inicio→mas desliza a la izquierda, y viceversa)
                                    // + escala sutil de profundidad.
                                    val tabOrder = remember {
                                        listOf("inicio", "biblioteca", "stream", "buscar", "mas")
                                    }
                                    AnimatedContent(
                                        targetState = currentTab,
                                        transitionSpec = {
                                            val from = tabOrder.indexOf(initialState).let { if (it < 0) 0 else it }
                                            val to = tabOrder.indexOf(targetState).let { if (it < 0) 0 else it }
                                            val forward = to >= from
                                            val slideSpec = AppAnimations.screenSlideOffsetTween()
                                            val scaleSpec = tween<Float>(
                                                AppAnimations.DURATION_MEDIUM,
                                                easing = FastOutSlowInEasing
                                            )
                                            (
                                                slideInHorizontally(
                                                    initialOffsetX = { w -> (if (forward) w else -w) / 5 },
                                                    animationSpec = slideSpec
                                                ) +
                                                    scaleIn(initialScale = 0.94f, animationSpec = scaleSpec) +
                                                    fadeIn(AppAnimations.quickFadeTween())
                                                ).togetherWith(
                                                slideOutHorizontally(
                                                    targetOffsetX = { w -> (if (forward) -w else w) / 7 },
                                                    animationSpec = slideSpec
                                                ) +
                                                    scaleOut(targetScale = 0.96f, animationSpec = scaleSpec) +
                                                    fadeOut(tween(150, easing = FastOutSlowInEasing))
                                            )
                                        },
                                        label = "TabAnimation"
                                    ) { tab ->
                                        when (tab) {
                                            "inicio" -> HomeScreen(homeViewModel = homeViewModel, playerViewModel = playerViewModel)
                                            "biblioteca" -> LibraryScreen(
                                                homeViewModel = homeViewModel,
                                                playerViewModel = playerViewModel
                                            )
                                            "buscar" -> SearchScreen(homeViewModel = homeViewModel, playerViewModel = playerViewModel)
                                            "stream" -> StreamScreen(
                                                streamViewModel = streamViewModel,
                                                playerViewModel = playerViewModel,
                                                onNavigateToArtist = { id ->
                                                    pushStreamScreen(StreamNavEntry(screen = "stream_artist_detail", artistId = id))
                                                },
                                                onNavigateToAlbum = { albumId ->
                                                    pushStreamScreen(StreamNavEntry(screen = "stream_album_detail", albumId = albumId))
                                                },
                                                onNavigateToLogin = {
                                                    showYouTubeLogin = true
                                                },
                                                onNavigateToPlaylists = {
                                                    pushStreamScreen(StreamNavEntry(screen = "stream_playlists"))
                                                },
                                                onNavigateToPlaylistDetail = { playlistId ->
                                                    pushStreamScreen(StreamNavEntry(screen = "stream_playlist_detail", playlistId = playlistId))
                                                },
                                                onNavigateToFavoriteArtists = {
                                                    pushStreamScreen(StreamNavEntry(screen = "stream_favorite_artists"))
                                                },
                                                onNavigateToFollowedArtists = {
                                                    pushStreamScreen(StreamNavEntry(screen = "stream_followed_artists"))
                                                },
                                                onNavigateToAllArtists = {
                                                    pushStreamScreen(StreamNavEntry(screen = "stream_all_artists"))
                                                },
                                                onNavigateToAllAlbums = {
                                                    pushStreamScreen(StreamNavEntry(screen = "stream_all_albums"))
                                                },
                                                onNavigateToAllVideos = {
                                                    pushStreamScreen(StreamNavEntry(screen = "stream_all_videos"))
                                                }
                                            )
                                            "mas" -> {
                                                val favorites by playerViewModel.favorites.collectAsState(initial = emptySet())
                                                val playlists by playerViewModel.playlists.collectAsState(initial = emptyList())
                                                MoreScreen(
                                                    favoritesCount = favorites.size,
                                                    playlistsCount = playlists.size,
                                                    onNavigateToFavorites = { isNavigatingBack = false; currentSubScreen = "favoritos" },
                                                    onNavigateToPlaylists = { isNavigatingBack = false; currentSubScreen = "listas" },
                                                    onNavigateToMigrate = { isNavigatingBack = false; currentSubScreen = "playlist_migrate" },
                                                    onNavigateToEqualizer = { isNavigatingBack = false; currentSubScreen = "ecualizador" },
                                                    onNavigateToAppearance = { isNavigatingBack = false; currentSubScreen = "apariencia" },
                                                    onNavigateToDonations = { isNavigatingBack = false; currentSubScreen = "donaciones" },
                                                    onNavigateToDownloadsManager = { isNavigatingBack = false; currentSubScreen = "gestor_descargas" },
                                                    onNavigateToHidden = { isNavigatingBack = false; currentSubScreen = "ocultos" },
                                                    onNavigateToRecap = { isNavigatingBack = false; currentSubScreen = "recap" },
                                                    onNavigateToStreamQuality = { isNavigatingBack = false; currentSubScreen = "calidades" },
                                                    onNavigateToCrossfade = { isNavigatingBack = false; currentSubScreen = "crossfade" },
                                                    onNavigateToStorageCache = { isNavigatingBack = false; currentSubScreen = "almacenamiento" }
                                                )
                                            }
                                            else -> HomeScreen(homeViewModel = homeViewModel, playerViewModel = playerViewModel)
                                        }
                                    }
                                }
                            }
                        }
                    } // End Scaffold

                    // Player Overlay — sube con animación fluida estilo Flutter y se oculta suavemente
                    AnimatedVisibility(
                        visible = showPlayerScreen,
                        enter = slideInVertically(
                            initialOffsetY = { fullHeight -> fullHeight },
                            animationSpec = AppAnimations.playerSlideTween()
                        ) + fadeIn(AppAnimations.fadeTween()),
                        exit = slideOutVertically(
                            targetOffsetY = { fullHeight -> fullHeight },
                            animationSpec = AppAnimations.playerSlideTween()
                        ) + fadeOut(tween(250, easing = AppAnimations.fluidCubicEasing))
                    ) {
                        PlayerScreen(
                            viewModel = playerViewModel,
                            streamViewModel = streamViewModel,
                            onlineLibraryViewModel = onlineLibraryViewModel,
                            onNavigateToArtist = { artistId ->
                                showPlayerScreen = false
                                pushStreamScreen(StreamNavEntry(screen = "stream_artist_detail", artistId = artistId))
                            },
                            onClose = { showPlayerScreen = false }
                        )
                    }
                    } // else (not showing YouTube Login)
                }
            }
        }
    }
}
}
