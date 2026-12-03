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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import kotlinx.coroutines.launch

data class StreamNavEntry(
    val screen: String,
    val artistId: String? = null,
    val albumId: String? = null,
    val playlistId: String? = null,
    val artistName: String? = null
)

class MainActivity : ComponentActivity() {

    private var pendingShortcut: ((String) -> Unit)? = null
    private var pendingThemeFileCallback: ((Uri) -> Unit)? = null

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val sc = intent.getStringExtra("shortcut")
        if (!sc.isNullOrBlank()) {
            pendingShortcut?.invoke(sc)
            intent.removeExtra("shortcut")
        }
        if (intent.action == android.content.Intent.ACTION_VIEW) {
            intent.data?.let { uri ->
                pendingThemeFileCallback?.invoke(uri)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Edge-to-edge: dibuja bajo status/navigation bar. Los insets se manejan
        // con WindowInsets en Compose (ver padding de headers en pantallas).
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("FritoMusicPrefs", android.content.Context.MODE_PRIVATE)
        val hasCompletedOnboardingInitial = prefs.getBoolean("has_completed_onboarding", false)
        com.frito.music.data.ai.FritoAiManager.init(this)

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
                var showYouTubeLogin by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                var isAddingAnotherYouTubeAccount by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                var onboardingJumpToFinalTrigger by remember { mutableIntStateOf(0) }

                if (showOnboarding) {
                    // Mantener OnboardingScreen montado en un Box para NO perder la página del pager
                    // al abrir YouTubeLoginScreen; al iniciar sesión salta directo a "¡Todo listo!".
                    Box(modifier = Modifier.fillMaxSize()) {
                        com.frito.music.ui.screens.OnboardingScreen(
                            onFinish = {
                                prefs.edit()
                                    .putBoolean("has_completed_onboarding", true)
                                    .putBoolean("battery_startup_prompt_shown", true)
                                    .putBoolean("yt_startup_prompt_shown", true)
                                    .apply()
                                showOnboarding = false
                                homeViewModel.rescan()
                            },
                            onRequestYouTubeLogin = {
                                showYouTubeLogin = true
                            },
                            jumpToFinalTrigger = onboardingJumpToFinalTrigger
                        )
                        if (showYouTubeLogin) {
                            androidx.activity.compose.BackHandler(enabled = true) {
                                showYouTubeLogin = false
                            }
                            YouTubeLoginScreen(
                                onBack = { showYouTubeLogin = false },
                                onLoginSuccess = {
                                    showYouTubeLogin = false
                                    onboardingJumpToFinalTrigger++
                                    streamViewModel.loadHomeContent(forceRefresh = true)
                                    onlineLibraryViewModel.loadOnlinePlaylists()
                                    onlineLibraryViewModel.loadLikedSongs()
                                }
                            )
                        }
                    }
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
                    var pendingShuffle by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                    var pendingAutoUpdate by remember { mutableStateOf<com.frito.music.data.updater.UpdateInfo?>(null) }
                    var showAutoUpdateDialog by remember { mutableStateOf(false) }
                    var isAutoUpdateDownloading by remember { mutableStateOf(false) }
                    var autoUpdateProgress by remember { mutableFloatStateOf(0f) }
                    var showBatteryStartupDialog by remember { mutableStateOf(false) }
                    var showYtLoginStartupDialog by remember { mutableStateOf(false) }
                    val activityScope = rememberCoroutineScope()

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
                    val reconnectBanner by playerViewModel.reconnectStreamBanner.collectAsState()
                    val isHomeSelectionMode by homeViewModel.isSelectionMode.collectAsState()
                    val selectedFolders by homeViewModel.selectedFolderPaths.collectAsState()
                    val selectedAudios by homeViewModel.selectedAudioPaths.collectAsState()

                    val context = androidx.compose.ui.platform.LocalContext.current
                    var backPressedTime by remember { mutableStateOf(0L) }

                    // Modales iniciales para usuarios que ya pasaron onboarding:
                    // 1º Batería sin restricciones -> 2º Recomendación de inicio de sesión con YouTube
                    LaunchedEffect(Unit) {
                        val pm = context.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
                        val ignoringBattery = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
                        val batteryShown = prefs.getBoolean("battery_startup_prompt_shown", false)
                        val ytShown = prefs.getBoolean("yt_startup_prompt_shown", false)
                        val isYtLoggedIn = com.frito.music.data.repository.YouTubeLoginManager.isLoggedIn.value
                        if (!ignoringBattery && !batteryShown) {
                            showBatteryStartupDialog = true
                        } else if (!isYtLoggedIn && !ytShown) {
                            showYtLoginStartupDialog = true
                        }
                    }

                    // Verificación automática silenciosa de actualizaciones en GitHub Releases (1 vez cada 12h)
                    LaunchedEffect(Unit) {
                        if (com.frito.music.data.preferences.AppBehaviorPreferences.shouldRunAutoUpdateCheck(context)) {
                            com.frito.music.data.updater.AppUpdateManager.checkUpdate(context)
                                .onSuccess { info ->
                                    com.frito.music.data.preferences.AppBehaviorPreferences.markAutoUpdateCheckRun(context)
                                    if (info.isUpdateAvailable) {
                                        pendingAutoUpdate = info
                                        val dismissed = com.frito.music.data.preferences.AppBehaviorPreferences.getDismissedUpdateVersion(context)
                                        if (dismissed != info.latestVersion) {
                                            showAutoUpdateDialog = true
                                        }
                                    }
                                }
                        }
                    }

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
                        isAddingAnotherYouTubeAccount = false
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
                    } else if (currentTab != "inicio") {
                        // Regla estándar: desde cualquier otra pestaña principal, Atrás regresa a Inicio
                        currentTab = "inicio"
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
                val customThemeSpec = com.frito.music.ui.theme.LocalCustomThemeSpec.current
                val effectiveBgImage = appColors.backgroundImageUri
                var incomingThemePreview by remember { mutableStateOf<com.frito.music.ui.theme.FritoThemeSpec?>(null) }

                // Detectar apertura de archivos .fritotheme desde WhatsApp / Telegram / Archivos
                LaunchedEffect(Unit) {
                    val handleUri: (Uri) -> Unit = { uri ->
                        activityScope.launch {
                            com.frito.music.ui.theme.FritoThemePackManager.importFromUri(context, uri)
                                .onSuccess { spec -> incomingThemePreview = spec }
                                .onFailure { err ->
                                    android.widget.Toast.makeText(
                                        context,
                                        "No se pudo abrir el tema: ${err.localizedMessage ?: "archivo inválido"}",
                                        android.widget.Toast.LENGTH_LONG
                                    ).show()
                                }
                        }
                    }
                    pendingThemeFileCallback = handleUri
                    if (intent?.action == android.content.Intent.ACTION_VIEW) {
                        intent.data?.let { uri ->
                            handleUri(uri)
                            intent.data = null
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(if (effectiveBgImage == null) appColors.background else Color.Black)
                ) {
                    // Pintar fondo global (usuario o empaquetado en .fritotheme) con soporte de blur en API 26+
                    if (effectiveBgImage != null) {
                        val currentContext = androidx.compose.ui.platform.LocalContext.current
                        val imageRequest = remember(effectiveBgImage, backgroundBlur) {
                            coil.request.ImageRequest.Builder(currentContext)
                                .data(effectiveBgImage)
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

                        // Capa tintada (Color predominante) u oscura sutil (Scrim) para máxima legibilidad
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    if (themeMode == "Color predominante" && !customThemeSpec.enabled) {
                                        Color(accentColor).copy(alpha = 0.48f)
                                    } else {
                                        Color.Black.copy(alpha = 0.35f)
                                    }
                                )
                        )
                        if (themeMode == "Color predominante" && !customThemeSpec.enabled) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.22f))
                            )
                        }
                    }

                    // Overlay temático GPU (CRT Scanlines en Pixel Art 16-Bit / Rejilla Diagonal HUD en Cyberpunk)
                    com.frito.music.ui.theme.FritoBackgroundOverlay(spec = customThemeSpec)

                    // YouTube Login Screen
                    if (showYouTubeLogin) {
                        YouTubeLoginScreen(
                            isAddingAnotherAccount = isAddingAnotherYouTubeAccount,
                            onBack = {
                                showYouTubeLogin = false
                                isAddingAnotherYouTubeAccount = false
                            },
                            onLoginSuccess = {
                                showYouTubeLogin = false
                                isAddingAnotherYouTubeAccount = false
                                streamViewModel.resetAndReloadForAccountSwitch(context)
                                onlineLibraryViewModel.resetAndReloadForAccountSwitch()
                            }
                        )
                    } else {
                    val useLeftRail = customThemeSpec.enabled && customThemeSpec.navBarPosition == "LEFT_RAIL"
                    val useTopTabs = customThemeSpec.enabled && customThemeSpec.navBarPosition == "TOP_TABS"

                    androidx.compose.foundation.layout.Row(modifier = Modifier.fillMaxSize()) {
                    if (useLeftRail && currentSubScreen == null && !isHomeSelectionMode) {
                        com.frito.music.ui.components.SideNavRail(
                            currentTab = currentTab,
                            hasUpdateBadge = pendingAutoUpdate != null,
                            onTabSelected = {
                                homeViewModel.exitSelectionMode()
                                currentTab = it
                            }
                        )
                    }
                    Scaffold(
                        // Con edge-to-edge activo, el fondo (color o imagen) se dibuja
                        // bajo las barras del sistema. Las pantallas ya traen su propio
                        // margen superior (48dp >= altura de la status bar), así que
                        // desactivamos el inset por defecto del Scaffold para no duplicar.
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                        topBar = {
                            if (useTopTabs && currentSubScreen == null && !isHomeSelectionMode) {
                                Box(modifier = Modifier.statusBarsPadding()) {
                                    BottomNavBar(
                                        currentTab = currentTab,
                                        hasUpdateBadge = pendingAutoUpdate != null,
                                        onTabSelected = {
                                            homeViewModel.exitSelectionMode()
                                            currentTab = it
                                        }
                                    )
                                }
                            }
                        },
                        bottomBar = {
                            Column(modifier = Modifier.navigationBarsPadding()) {
                                // Banner flotante no intrusivo cuando vuelve el internet tras un corte de Stream
                                AnimatedVisibility(
                                    visible = reconnectBanner != null,
                                    enter = fadeIn(tween(220)) + expandVertically(tween(240)),
                                    exit = fadeOut(tween(180)) + shrinkVertically(tween(200))
                                ) {
                                    reconnectBanner?.let { session ->
                                        androidx.compose.foundation.layout.Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 4.dp)
                                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                                                .background(appColors.surface.copy(alpha = 0.96f))
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            androidx.compose.material3.Icon(
                                                imageVector = androidx.compose.material.icons.Icons.Rounded.Wifi,
                                                contentDescription = null,
                                                tint = appColors.accent,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            androidx.compose.foundation.layout.Spacer(modifier = Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Volvió el internet",
                                                    color = appColors.textPrimary,
                                                    fontSize = 13.sp,
                                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                                    maxLines = 1
                                                )
                                                Text(
                                                    text = "¿Retomar ${session.title}?",
                                                    color = appColors.textSecondary,
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                                )
                                            }
                                            androidx.compose.material3.TextButton(
                                                onClick = { playerViewModel.resumeInterruptedStreamSession() }
                                            ) {
                                                Text(
                                                    text = "Retomar",
                                                    color = appColors.accent,
                                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                                    fontSize = 13.sp
                                                )
                                            }
                                            androidx.compose.material3.IconButton(
                                                onClick = { playerViewModel.dismissReconnectStreamBanner() },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                androidx.compose.material3.Icon(
                                                    imageVector = androidx.compose.material.icons.Icons.Rounded.Close,
                                                    contentDescription = "Cerrar",
                                                    tint = appColors.textSecondary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }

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
                                // real según haya subpantalla abierta, estemos en modo selección múltiple o usando Riel/TopTabs
                                AnimatedVisibility(
                                    visible = currentSubScreen == null && !isHomeSelectionMode && !useLeftRail && !useTopTabs,
                                    enter = fadeIn(tween(AppAnimations.DURATION_FAST)) +
                                            expandVertically(tween(AppAnimations.DURATION_MEDIUM, easing = FastOutSlowInEasing)),
                                    exit = fadeOut(tween(150)) +
                                            shrinkVertically(tween(AppAnimations.DURATION_FAST, easing = FastOutSlowInEasing))
                                ) {
                                    BottomNavBar(
                                        currentTab = currentTab,
                                        hasUpdateBadge = pendingAutoUpdate != null,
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
                        modifier = Modifier.weight(1f).fillMaxSize(),
                        containerColor = Color.Transparent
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
                                        "apariencia" -> AppearanceScreen(
                                            themeViewModel = themeViewModel,
                                            onOpenThemeStudio = { isNavigatingBack = false; currentSubScreen = "theme_studio" },
                                            onBack = { isNavigatingBack = true; currentSubScreen = null }
                                        )
                                        "theme_studio" -> ThemeStudioScreen(onBack = { isNavigatingBack = true; currentSubScreen = null })
                                        "video_settings" -> VideoCanvasSettingsScreen(onBack = { isNavigatingBack = true; currentSubScreen = null })
                                        "donaciones" -> DonationsScreen(onBack = { isNavigatingBack = true; currentSubScreen = null })
                                        "gestor_descargas" -> DownloadsManagerScreen(onBack = { isNavigatingBack = true; currentSubScreen = null })
                                        "ocultos" -> HiddenItemsScreen(homeViewModel = homeViewModel, onBack = { isNavigatingBack = true; currentSubScreen = null })
                                        "recap" -> RecapScreen(onBack = { isNavigatingBack = true; currentSubScreen = null })
                                        "calidades" -> StreamQualityScreen(playerViewModel = playerViewModel, onBack = { isNavigatingBack = true; currentSubScreen = null })
                                        "crossfade" -> CrossfadeSettingsScreen(onBack = { isNavigatingBack = true; currentSubScreen = null })
                                        "almacenamiento" -> StorageCacheScreen(onBack = { isNavigatingBack = true; currentSubScreen = null })
                                        "frito_ia" -> FritoAiScreen(onBack = { isNavigatingBack = true; currentSubScreen = null })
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
                                        "stream_explore" -> {
                                            StreamExploreScreen(
                                                streamViewModel = streamViewModel,
                                                onCategoryClick = { category ->
                                                    streamViewModel.openExploreCategory(category)
                                                    pushStreamScreen(StreamNavEntry(screen = "stream_explore_category"))
                                                },
                                                onBack = { popStreamScreen() }
                                            )
                                        }
                                        "stream_explore_category" -> {
                                            StreamExploreCategoryScreen(
                                                streamViewModel = streamViewModel,
                                                playerViewModel = playerViewModel,
                                                onPlaylistClick = { playlistId ->
                                                    pushStreamScreen(StreamNavEntry(screen = "stream_playlist_detail", playlistId = playlistId))
                                                },
                                                onAlbumClick = { albumId ->
                                                    pushStreamScreen(StreamNavEntry(screen = "stream_album_detail", albumId = albumId))
                                                },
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
                                                    isAddingAnotherYouTubeAccount = false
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
                                                },
                                                onNavigateToExplore = {
                                                    pushStreamScreen(StreamNavEntry(screen = "stream_explore"))
                                                },
                                                onAddAccount = {
                                                    isAddingAnotherYouTubeAccount = true
                                                    showYouTubeLogin = true
                                                },
                                                onAccountChanged = {
                                                    streamNavStack.clear()
                                                    currentSubScreen = null
                                                    streamViewModel.resetAndReloadForAccountSwitch(context)
                                                    onlineLibraryViewModel.resetAndReloadForAccountSwitch()
                                                },
                                                onOpenSettings = {
                                                    isNavigatingBack = false
                                                    currentSubScreen = null
                                                    currentTab = "mas"
                                                },
                                                onOpenFritoAi = {
                                                    isNavigatingBack = false
                                                    currentSubScreen = "frito_ia"
                                                }
                                            )
                                            "mas" -> {
                                                val favorites by playerViewModel.favorites.collectAsState(initial = emptySet())
                                                val playlists by playerViewModel.playlists.collectAsState(initial = emptyList())
                                                MoreScreen(
                                                    favoritesCount = favorites.size,
                                                    playlistsCount = playlists.size,
                                                    hasAvailableUpdate = pendingAutoUpdate != null,
                                                    onNavigateToFavorites = { isNavigatingBack = false; currentSubScreen = "favoritos" },
                                                    onNavigateToPlaylists = { isNavigatingBack = false; currentSubScreen = "listas" },
                                                    onNavigateToMigrate = { isNavigatingBack = false; currentSubScreen = "playlist_migrate" },
                                                    onNavigateToEqualizer = { isNavigatingBack = false; currentSubScreen = "ecualizador" },
                                                    onNavigateToAppearance = { isNavigatingBack = false; currentSubScreen = "apariencia" },
                                                    onNavigateToThemeStudio = { isNavigatingBack = false; currentSubScreen = "theme_studio" },
                                                    onNavigateToVideoSettings = { isNavigatingBack = false; currentSubScreen = "video_settings" },
                                                    onNavigateToDonations = { isNavigatingBack = false; currentSubScreen = "donaciones" },
                                                    onNavigateToDownloadsManager = { isNavigatingBack = false; currentSubScreen = "gestor_descargas" },
                                                    onNavigateToHidden = { isNavigatingBack = false; currentSubScreen = "ocultos" },
                                                    onNavigateToRecap = { isNavigatingBack = false; currentSubScreen = "recap" },
                                                    onNavigateToStreamQuality = { isNavigatingBack = false; currentSubScreen = "calidades" },
                                                    onNavigateToCrossfade = { isNavigatingBack = false; currentSubScreen = "crossfade" },
                                                    onNavigateToStorageCache = { isNavigatingBack = false; currentSubScreen = "almacenamiento" },
                                                    onNavigateToFritoAi = { isNavigatingBack = false; currentSubScreen = "frito_ia" }
                                                )
                                            }
                                            else -> HomeScreen(homeViewModel = homeViewModel, playerViewModel = playerViewModel)
                                        }
                                    }
                                }
                            }
                        }
                    } // End Scaffold
                    } // End Row (SideNavRail + Scaffold)

                    // Diálogo rápido al abrir un archivo .fritotheme desde WhatsApp/Telegram/Archivos
                    val themeToInstall = incomingThemePreview
                    if (themeToInstall != null) {
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { incomingThemePreview = null },
                            title = {
                                Text(
                                    text = "Instalar tema .fritotheme",
                                    color = appColors.textPrimary,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                )
                            },
                            text = {
                                Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = themeToInstall.name,
                                        color = appColors.accent,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                        fontSize = 16.sp
                                    )
                                    Text(
                                        text = "Autor: ${themeToInstall.author}",
                                        color = appColors.textSecondary,
                                        fontSize = 12.5.sp
                                    )
                                    if (themeToInstall.description.isNotBlank()) {
                                        Text(
                                            text = themeToInstall.description,
                                            color = appColors.textSecondary,
                                            fontSize = 13.sp
                                        )
                                    }
                                }
                            },
                            confirmButton = {
                                androidx.compose.material3.Button(
                                    onClick = {
                                        com.frito.music.ui.theme.FritoThemeEngine.applySpec(context, themeToInstall.copy(enabled = true))
                                        incomingThemePreview = null
                                        android.widget.Toast.makeText(
                                            context,
                                            "Tema \"${themeToInstall.name}\" aplicado",
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = appColors.accent)
                                ) {
                                    Text(
                                        "Aplicar ahora",
                                        color = com.frito.music.ui.theme.textColorForBackground(appColors.accent),
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                    )
                                }
                            },
                            dismissButton = {
                                androidx.compose.material3.TextButton(onClick = { incomingThemePreview = null }) {
                                    Text("Cancelar", color = appColors.textSecondary)
                                }
                            },
                            containerColor = appColors.surface,
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
                        )
                    }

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
                    // Modal inicial 1: Evitar cortes con pantalla bloqueada (antes del inicio de sesión con YouTube)
                    if (showBatteryStartupDialog) {
                        fun proceedAfterBatteryDialog() {
                            prefs.edit().putBoolean("battery_startup_prompt_shown", true).apply()
                            showBatteryStartupDialog = false
                            if (!com.frito.music.data.repository.YouTubeLoginManager.isLoggedIn.value &&
                                !prefs.getBoolean("yt_startup_prompt_shown", false)
                            ) {
                                showYtLoginStartupDialog = true
                            }
                        }
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { proceedAfterBatteryDialog() },
                            title = {
                                Text(
                                    text = "Evitar cortes con pantalla bloqueada",
                                    color = appColors.textPrimary,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                    fontSize = 18.sp
                                )
                            },
                            text = {
                                Text(
                                    text = "Permite que Frito Music funcione sin restricciones de batería para que tus canciones sigan cambiando automáticamente incluso cuando apagues la pantalla.",
                                    color = appColors.textSecondary,
                                    fontSize = 13.5.sp,
                                    lineHeight = 19.sp
                                )
                            },
                            confirmButton = {
                                androidx.compose.material3.Button(
                                    onClick = {
                                        val intents = listOf(
                                            android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                                data = Uri.parse("package:${context.packageName}")
                                            },
                                            android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                        )
                                        for (intent in intents) {
                                            try {
                                                context.startActivity(intent)
                                                break
                                            } catch (_: Exception) {}
                                        }
                                        proceedAfterBatteryDialog()
                                    },
                                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                        containerColor = appColors.accent
                                    )
                                ) {
                                    Text(
                                        text = "Permitir sin restricciones",
                                        color = com.frito.music.ui.theme.textColorForBackground(appColors.accent),
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                    )
                                }
                            },
                            dismissButton = {
                                androidx.compose.material3.TextButton(onClick = { proceedAfterBatteryDialog() }) {
                                    Text("Ahora no", color = appColors.textSecondary)
                                }
                            },
                            containerColor = appColors.surface,
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp)
                        )
                    }

                    // Modal inicial 2: Recomendación de inicio de sesión con YouTube Music
                    if (showYtLoginStartupDialog && !showBatteryStartupDialog) {
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = {
                                prefs.edit().putBoolean("yt_startup_prompt_shown", true).apply()
                                showYtLoginStartupDialog = false
                            },
                            title = {
                                Text(
                                    text = "Iniciar sesión para escuchar música por streaming",
                                    color = appColors.textPrimary,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                    fontSize = 18.sp
                                )
                            },
                            text = {
                                Text(
                                    text = "Inicia sesión si deseas escuchar música en streaming y sincronizar tus playlists y favoritos.\n\nNo nos hacemos responsables por el uso que los usuarios le den a la app ni a las plataformas externas. Iniciar sesión es completamente opcional y no es obligatorio para usar la app.",
                                    color = appColors.textSecondary,
                                    fontSize = 13.5.sp,
                                    lineHeight = 19.sp
                                )
                            },
                            confirmButton = {
                                androidx.compose.material3.Button(
                                    onClick = {
                                        prefs.edit().putBoolean("yt_startup_prompt_shown", true).apply()
                                        showYtLoginStartupDialog = false
                                        showYouTubeLogin = true
                                    },
                                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                        containerColor = appColors.accent
                                    )
                                ) {
                                    Text(
                                        text = "Iniciar sesión",
                                        color = com.frito.music.ui.theme.textColorForBackground(appColors.accent),
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                    )
                                }
                            },
                            dismissButton = {
                                androidx.compose.material3.TextButton(
                                    onClick = {
                                        prefs.edit().putBoolean("yt_startup_prompt_shown", true).apply()
                                        showYtLoginStartupDialog = false
                                    }
                                ) {
                                    Text("Ahora no", color = appColors.textSecondary)
                                }
                            },
                            containerColor = appColors.surface,
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp)
                        )
                    }

                    // Aviso automático dentro de la app cuando hay una nueva versión en GitHub Releases
                    val autoUpdateInfo = pendingAutoUpdate
                    if (showAutoUpdateDialog && autoUpdateInfo != null) {
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = {
                                if (!isAutoUpdateDownloading) showAutoUpdateDialog = false
                            },
                            title = {
                                Text(
                                    text = "¡Nueva actualización disponible!",
                                    color = appColors.textPrimary,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                    fontSize = 18.sp
                                )
                            },
                            text = {
                                Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "Frito Music v${autoUpdateInfo.latestVersion} ya está disponible en GitHub Releases.",
                                        color = Color(0xFF00E5FF),
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                        fontSize = 14.sp
                                    )
                                    if (autoUpdateInfo.releaseNotes.isNotBlank()) {
                                        Text(
                                            text = autoUpdateInfo.releaseNotes.take(360),
                                            color = appColors.textSecondary,
                                            fontSize = 12.5.sp,
                                            lineHeight = 17.sp
                                        )
                                    }
                                    if (isAutoUpdateDownloading) {
                                        androidx.compose.material3.LinearProgressIndicator(
                                            progress = { autoUpdateProgress },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(6.dp)
                                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(3.dp)),
                                            color = Color(0xFF00E5FF),
                                            trackColor = appColors.background
                                        )
                                        Text(
                                            text = "Descargando ${(autoUpdateProgress * 100).toInt()}%...",
                                            color = appColors.textSecondary,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            },
                            confirmButton = {
                                androidx.compose.material3.Button(
                                    enabled = !isAutoUpdateDownloading && !autoUpdateInfo.apkUrl.isNullOrBlank(),
                                    onClick = {
                                        val apkUrl = autoUpdateInfo.apkUrl ?: return@Button
                                        val fileName = autoUpdateInfo.apkName ?: "FritoMusic-v${autoUpdateInfo.latestVersion}.apk"
                                        isAutoUpdateDownloading = true
                                        autoUpdateProgress = 0f
                                        activityScope.launch {
                                            com.frito.music.data.updater.AppUpdateManager.downloadApk(context, apkUrl, fileName) { prog, _, _ ->
                                                autoUpdateProgress = prog
                                            }.onSuccess { file ->
                                                isAutoUpdateDownloading = false
                                                showAutoUpdateDialog = false
                                                com.frito.music.data.updater.AppUpdateManager.installApk(context, file)
                                            }.onFailure { err ->
                                                isAutoUpdateDownloading = false
                                                android.widget.Toast.makeText(
                                                    context,
                                                    "Error al descargar: ${err.localizedMessage ?: "revisa tu conexión"}",
                                                    android.widget.Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        }
                                    },
                                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF00E5FF)
                                    )
                                ) {
                                    Text(
                                        text = if (isAutoUpdateDownloading) "Descargando..." else "Actualizar ahora",
                                        color = Color.Black,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                    )
                                }
                            },
                            dismissButton = {
                                androidx.compose.foundation.layout.Row {
                                    androidx.compose.material3.TextButton(
                                        enabled = !isAutoUpdateDownloading,
                                        onClick = {
                                            com.frito.music.data.preferences.AppBehaviorPreferences.setDismissedUpdateVersion(
                                                context,
                                                autoUpdateInfo.latestVersion
                                            )
                                            showAutoUpdateDialog = false
                                        }
                                    ) {
                                        Text("Omitir", color = appColors.textSecondary, fontSize = 12.sp)
                                    }
                                    androidx.compose.material3.TextButton(
                                        enabled = !isAutoUpdateDownloading,
                                        onClick = { showAutoUpdateDialog = false }
                                    ) {
                                        Text("Más tarde", color = appColors.textPrimary, fontSize = 12.sp)
                                    }
                                }
                            },
                            containerColor = appColors.surface,
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp)
                        )
                    }
                    } // else (not showing YouTube Login)
                }
            }
        }
    }
}
}
