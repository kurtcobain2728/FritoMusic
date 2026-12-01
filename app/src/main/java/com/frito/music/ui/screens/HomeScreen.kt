package com.frito.music.ui.screens

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.frito.music.data.models.AudioFile
import com.frito.music.data.models.FolderNode
import com.frito.music.data.repository.HiddenItemsManager
import com.frito.music.ui.theme.AppColors
import com.frito.music.ui.theme.LocalAppColors
import com.frito.music.ui.theme.frutigerAeroSurface
import com.frito.music.ui.theme.liquidGlassSurface
import com.frito.music.ui.theme.vaporSynthSurface
import com.frito.music.ui.theme.win95Bevel
import com.frito.music.ui.viewmodels.HomeViewModel
import com.frito.music.ui.viewmodels.PlayerViewModel
import com.frito.music.ui.viewmodels.SelectedHomeTarget
import com.frito.music.utils.FileOperations
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class HomeSortOrder(val label: String) {
    NAME_ASC("Nombre (A-Z)"),
    NAME_DESC("Nombre (Z-A)"),
    DURATION_DESC("Duración"),
    RECENT("Más recientes")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    homeViewModel: HomeViewModel = viewModel(),
    playerViewModel: PlayerViewModel = viewModel()
) {
    val context = LocalContext.current
    val currentNode by homeViewModel.currentNode.collectAsState()
    val isLoading by homeViewModel.isLoading.collectAsState()
    val appColors = LocalAppColors.current
    val hiddenItems by HiddenItemsManager.hiddenItems.collectAsState()

    val isSelectionMode by homeViewModel.isSelectionMode.collectAsState()
    val selectedFolderPaths by homeViewModel.selectedFolderPaths.collectAsState()
    val selectedAudioPaths by homeViewModel.selectedAudioPaths.collectAsState()
    val requestDeleteMultiple by homeViewModel.requestDeleteMultipleEvent.collectAsState()
    val requestRename by homeViewModel.requestRenameEvent.collectAsState()
    val coroutineScope = rememberCoroutineScope()

    var itemToRename by remember { mutableStateOf<SelectedHomeTarget?>(null) }
    var renameText by remember { mutableStateOf("") }
    var showDeleteMultipleDialog by remember { mutableStateOf(false) }

    var showInlineSearch by remember(currentNode?.path) { mutableStateOf(false) }
    var inlineQuery by remember(currentNode?.path) { mutableStateOf("") }
    var sortOrder by remember { mutableStateOf(HomeSortOrder.NAME_ASC) }
    var showSortMenu by remember { mutableStateOf(false) }

    LaunchedEffect(requestDeleteMultiple) {
        if (requestDeleteMultiple) showDeleteMultipleDialog = true
    }

    LaunchedEffect(requestRename) {
        if (requestRename) {
            val target = homeViewModel.getSingleSelectedItem()
            if (target != null) {
                renameText = when (target) {
                    is SelectedHomeTarget.Folder -> target.folder.name
                    is SelectedHomeTarget.Audio -> target.audio.title
                }
                itemToRename = target
            }
            homeViewModel.resetRenameEvent()
        }
    }

    BackHandler(enabled = isSelectionMode || showInlineSearch) {
        when {
            showInlineSearch -> {
                showInlineSearch = false
                inlineQuery = ""
            }
            currentNode?.path != "/" && currentNode != null -> homeViewModel.navigateUp()
            else -> homeViewModel.exitSelectionMode()
        }
    }

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results[audioPermission] == true) {
            homeViewModel.rescan()
        } else {
            Toast.makeText(context, "Permiso denegado. No se puede cargar la música.", Toast.LENGTH_LONG).show()
        }
    }

    LaunchedEffect(Unit) {
        val needed = mutableListOf<String>()
        if (androidx.core.content.ContextCompat.checkSelfPermission(context, audioPermission) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            needed.add(audioPermission)
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            val writePermission = Manifest.permission.WRITE_EXTERNAL_STORAGE
            if (androidx.core.content.ContextCompat.checkSelfPermission(context, writePermission) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                needed.add(writePermission)
            }
        }
        if (needed.isEmpty()) {
            homeViewModel.scanMusic()
        } else {
            permissionsLauncher.launch(needed.toTypedArray())
        }
    }

    // Caché de LazyListState por carpeta: permite animar simultáneamente la carpeta saliente y entrante
    // sin saltos de scroll. Al entrar en una subcarpeta se limpia su estado para abrir siempre desde arriba (0).
    val folderListStates = remember { mutableMapOf<String, LazyListState>() }

    fun folderDepth(path: String?): Int {
        val clean = path?.trim('/').orEmpty()
        return if (clean.isEmpty()) 0 else clean.split('/').size
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = appColors.accent)
            }
        } else {
            AnimatedContent(
                targetState = currentNode,
                contentKey = { it?.path ?: "/" },
                transitionSpec = {
                    val targetDepth = folderDepth(targetState?.path)
                    val initialDepth = folderDepth(initialState?.path)
                    val openingSubfolder = targetDepth > initialDepth
                    val closingToParent = targetDepth < initialDepth
                    val inMs = 280
                    val outMs = 200
                    when {
                        openingSubfolder -> {
                            // Abrir carpeta estilo Poweramp: zoom inmersivo hacia adelante + subida suave
                            (scaleIn(
                                initialScale = 0.90f,
                                animationSpec = tween(inMs, easing = FastOutSlowInEasing)
                            ) + slideInVertically(
                                initialOffsetY = { (it * 0.045f).toInt() },
                                animationSpec = tween(inMs, easing = FastOutSlowInEasing)
                            ) + fadeIn(
                                animationSpec = tween(inMs, easing = FastOutSlowInEasing)
                            )).togetherWith(
                                scaleOut(
                                    targetScale = 1.08f,
                                    animationSpec = tween(outMs, easing = FastOutSlowInEasing)
                                ) + fadeOut(
                                    animationSpec = tween(outMs, easing = FastOutSlowInEasing)
                                )
                            ).using(SizeTransform(clip = false))
                        }
                        closingToParent -> {
                            // Cerrar carpeta / regresar estilo Poweramp: se retrae y revela la carpeta padre en su posición exacta
                            (scaleIn(
                                initialScale = 1.08f,
                                animationSpec = tween(inMs, easing = FastOutSlowInEasing)
                            ) + fadeIn(
                                animationSpec = tween(inMs, easing = FastOutSlowInEasing)
                            )).togetherWith(
                                scaleOut(
                                    targetScale = 0.90f,
                                    animationSpec = tween(outMs, easing = FastOutSlowInEasing)
                                ) + slideOutVertically(
                                    targetOffsetY = { (it * 0.045f).toInt() },
                                    animationSpec = tween(outMs, easing = FastOutSlowInEasing)
                                ) + fadeOut(
                                    animationSpec = tween(outMs, easing = FastOutSlowInEasing)
                                )
                            ).using(SizeTransform(clip = false))
                        }
                        else -> {
                            fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                        }
                    }
                },
                label = "PowerampFolderTransition",
                modifier = Modifier.fillMaxSize()
            ) { node ->
                val isAtRoot = node == null || node.path == "/"
                val nodePath = node?.path ?: "/"
                val listState = remember(nodePath) {
                    folderListStates.getOrPut(nodePath) { LazyListState() }
                }

                val subfolders = remember(node, hiddenItems, inlineQuery, sortOrder) {
                    val raw = node?.subfolders?.values?.filterNot { folder ->
                        HiddenItemsManager.isFolderHidden(folder.path, folder.realPath)
                    }.orEmpty()
                    val filtered = if (inlineQuery.isBlank()) raw else raw.filter {
                        it.name.contains(inlineQuery, ignoreCase = true)
                    }
                    when (sortOrder) {
                        HomeSortOrder.NAME_DESC -> filtered.sortedByDescending { it.name.lowercase(Locale.ROOT) }
                        else -> filtered.sortedBy { it.name.lowercase(Locale.ROOT) }
                    }
                }

                val audios = remember(node, hiddenItems, inlineQuery, sortOrder) {
                    val raw = node?.audios?.filterNot { audio ->
                        HiddenItemsManager.isAudioHidden(audio.path)
                    }.orEmpty()
                    val filtered = if (inlineQuery.isBlank()) raw else raw.filter {
                        it.title.contains(inlineQuery, ignoreCase = true) ||
                            it.artist.contains(inlineQuery, ignoreCase = true) ||
                            it.album.contains(inlineQuery, ignoreCase = true)
                    }
                    when (sortOrder) {
                        HomeSortOrder.NAME_ASC -> filtered.sortedBy { it.title.lowercase(Locale.ROOT) }
                        HomeSortOrder.NAME_DESC -> filtered.sortedByDescending { it.title.lowercase(Locale.ROOT) }
                        HomeSortOrder.DURATION_DESC -> filtered.sortedByDescending { it.durationMs }
                        HomeSortOrder.RECENT -> filtered.sortedByDescending { it.dateAdded }
                    }
                }

                // Metadatos precalculados para el nodo actual y cada subcarpeta (scroll ultra fluido)
                val folderStats = remember(subfolders) {
                    subfolders.associate { f ->
                        f.path to Triple(
                            f.getTotalAudioCount(),
                            f.getTotalDurationMs(),
                            f.getRepresentativeArtworkCandidates()
                        )
                    }
                }
                val currentTotalCount = remember(node) { node?.getTotalAudioCount() ?: 0 }
                val currentTotalDuration = remember(node) { node?.getTotalDurationMs() ?: 0L }
                val currentHeroCandidates = remember(node) {
                    if (node != null && node.path != "/") node.getRepresentativeArtworkCandidates() else emptyList()
                }
                var heroCandidateIdx by remember(nodePath, currentHeroCandidates) { mutableIntStateOf(0) }
                val currentHeroArt = currentHeroCandidates.getOrNull(heroCandidateIdx)
                val hasAlbumHero = !isAtRoot && !currentHeroArt.isNullOrBlank()

                fun collectPlayableInCurrentFolder(): List<AudioFile> {
                    val direct = audios
                    if (direct.isNotEmpty() && subfolders.isEmpty()) return direct
                    return node?.collectAllAudios()?.filterNot { HiddenItemsManager.isAudioHidden(it.path) }.orEmpty()
                }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Transparent),
                contentPadding = PaddingValues(bottom = 128.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // ── 1. CABECERA PRINCIPAL (Hero estilo Poweramp para carpetas con canciones, o Estructura de carpetas) ──
                item(key = "home_header") {
                    if (isSelectionMode) {
                        val totalSelected = selectedFolderPaths.size + selectedAudioPaths.size
                        val hasItems = subfolders.isNotEmpty() || audios.isNotEmpty()
                        val isAllSelected = hasItems &&
                            subfolders.all { selectedFolderPaths.contains(it.path) } &&
                            audios.all { selectedAudioPaths.contains(it.path) }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!isAtRoot) {
                                IconButton(onClick = { homeViewModel.navigateUp() }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Subir", tint = appColors.textPrimary)
                                }
                            }
                            IconButton(onClick = { homeViewModel.exitSelectionMode() }) {
                                Icon(Icons.Default.Close, contentDescription = "Cancelar", tint = appColors.textPrimary)
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "$totalSelected seleccionado${if (totalSelected != 1) "s" else ""}",
                                color = appColors.textPrimary,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    if (isAllSelected) homeViewModel.deselectAll()
                                    else homeViewModel.selectAll(subfolders.map { it.path }, audios.map { it.path })
                                }
                            ) {
                                Icon(
                                    imageVector = if (isAllSelected) Icons.Default.Deselect else Icons.Default.SelectAll,
                                    contentDescription = "Seleccionar todo",
                                    tint = appColors.accent
                                )
                            }
                        }
                    } else if (hasAlbumHero && node != null) {
                        // Hero inmersivo full-bleed estilo Poweramp (Captura 3)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(310.dp)
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(currentHeroArt)
                                    .size(720)
                                    .crossfade(250)
                                    .build(),
                                contentDescription = node.name,
                                contentScale = ContentScale.Crop,
                                onError = { heroCandidateIdx++ },
                                modifier = Modifier.fillMaxSize()
                            )
                            // Degradado elegante hacia el fondo de la app
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            0f to Color.Black.copy(alpha = 0.35f),
                                            0.55f to Color.Black.copy(alpha = 0.25f),
                                            0.82f to Color.Black.copy(alpha = 0.72f),
                                            1f to if (appColors.background == Color.Transparent) Color.Black.copy(alpha = 0.88f) else appColors.background
                                        )
                                    )
                            )

                            // Píldora superior izquierda para subir a la carpeta padre (↑ Ado)
                            GlassPillButton(
                                onClick = { homeViewModel.navigateUp() },
                                modifier = Modifier
                                    .statusBarsPadding()
                                    .padding(start = 16.dp, top = 10.dp)
                                    .align(Alignment.TopStart)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ArrowUpward,
                                    contentDescription = "Subir",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = node.getParentDisplayName(),
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            // Bloque inferior del Hero: Título en píldora, Padre, Conteo + Duración y Barra de Acciones
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    color = Color.Black.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text(
                                        text = node.name,
                                        color = Color.White,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        color = Color.Black.copy(alpha = 0.58f),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text(
                                            text = node.getParentDisplayName(),
                                            color = Color.White.copy(alpha = 0.92f),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                    Surface(
                                        color = Color.Black.copy(alpha = 0.58f),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.MusicNote,
                                                contentDescription = null,
                                                tint = Color.White.copy(alpha = 0.88f),
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Text(
                                                text = "$currentTotalCount | ${FolderNode.formatTotalDuration(currentTotalDuration)}",
                                                color = Color.White.copy(alpha = 0.92f),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                }

                                PowerampActionPillRow(
                                    appColors = appColors,
                                    onHeroOverlay = true,
                                    onShuffle = {
                                        val list = collectPlayableInCurrentFolder()
                                        if (list.isNotEmpty()) {
                                            if (!playerViewModel.shuffleModeEnabled.value) playerViewModel.toggleShuffle()
                                            playerViewModel.playAudios(list.shuffled(), 0)
                                        }
                                    },
                                    onPlayAll = {
                                        val list = collectPlayableInCurrentFolder()
                                        if (list.isNotEmpty()) playerViewModel.playAudios(list, 0)
                                    },
                                    onToggleSearch = { showInlineSearch = !showInlineSearch },
                                    onEnterSelection = { homeViewModel.enterSelectionMode() },
                                    showSortMenu = showSortMenu,
                                    onToggleSortMenu = { showSortMenu = it },
                                    currentSort = sortOrder,
                                    onSelectSort = { sortOrder = it }
                                )
                            }
                        }
                    } else {
                        // Cabecera estilo Poweramp para Raíz ("Estructura de carpetas") o Subcarpetas (Capturas 1 y 2)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (!isAtRoot && node != null) {
                                GlassPillButton(onClick = { homeViewModel.navigateUp() }) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowUpward,
                                        contentDescription = "Subir",
                                        tint = appColors.textPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = node.getParentDisplayName(),
                                        color = appColors.textPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            val homeCustomSpec = com.frito.music.ui.theme.LocalCustomThemeSpec.current
                            val homeSecondaryAccent = remember(homeCustomSpec.accentSecondaryHex) {
                                com.frito.music.ui.theme.FritoThemeEngine.parseHexColor(homeCustomSpec.accentSecondaryHex, Color(0xFF00F0FF))
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        when {
                                            homeCustomSpec.isFrutigerAero -> Modifier
                                                .frutigerAeroSurface(
                                                    shape = RoundedCornerShape(22.dp),
                                                    accentBlue = appColors.accent,
                                                    accentGreen = homeSecondaryAccent,
                                                    isHighlighted = false
                                                )
                                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                            else -> Modifier
                                        }
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .then(
                                            when {
                                                homeCustomSpec.isFrutigerAero -> Modifier.frutigerAeroSurface(
                                                    shape = CircleShape,
                                                    accentBlue = appColors.accent,
                                                    accentGreen = homeSecondaryAccent,
                                                    glossyTint = true
                                                )
                                                homeCustomSpec.isVaporSunset -> Modifier
                                                    .clip(CircleShape)
                                                    .background(appColors.accent.copy(alpha = 0.24f))
                                                    .border(1.3.dp, homeSecondaryAccent.copy(alpha = 0.8f), CircleShape)
                                                else -> Modifier
                                                    .clip(CircleShape)
                                                    .background(appColors.accent.copy(alpha = 0.22f))
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FolderCopy,
                                        contentDescription = null,
                                        tint = if (homeCustomSpec.isFrutigerAero) Color.White else appColors.accent,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = if (isAtRoot) "Estructura de carpetas" else (node?.name ?: ""),
                                            color = appColors.textPrimary,
                                            fontSize = if (homeCustomSpec.isFrutigerAero) 22.sp else 26.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (homeCustomSpec.isVaporSunset) {
                                            Text(
                                                text = "音楽",
                                                color = homeSecondaryAccent,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.MusicNote,
                                            contentDescription = null,
                                            tint = appColors.textSecondary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "$currentTotalCount | ${FolderNode.formatTotalDuration(currentTotalDuration)}",
                                            color = appColors.textSecondary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }

                            PowerampActionPillRow(
                                appColors = appColors,
                                onHeroOverlay = false,
                                onShuffle = {
                                    val list = collectPlayableInCurrentFolder()
                                    if (list.isNotEmpty()) {
                                        if (!playerViewModel.shuffleModeEnabled.value) playerViewModel.toggleShuffle()
                                        playerViewModel.playAudios(list.shuffled(), 0)
                                    }
                                },
                                onPlayAll = {
                                    val list = collectPlayableInCurrentFolder()
                                    if (list.isNotEmpty()) playerViewModel.playAudios(list, 0)
                                },
                                onToggleSearch = { showInlineSearch = !showInlineSearch },
                                onEnterSelection = { homeViewModel.enterSelectionMode() },
                                showSortMenu = showSortMenu,
                                onToggleSortMenu = { showSortMenu = it },
                                currentSort = sortOrder,
                                onSelectSort = { sortOrder = it }
                            )
                        }
                    }

                    // Buscador rápido dentro de la carpeta actual
                    AnimatedVisibility(visible = showInlineSearch) {
                        OutlinedTextField(
                            value = inlineQuery,
                            onValueChange = { inlineQuery = it },
                            placeholder = { Text("Filtrar en esta carpeta...", color = appColors.textSecondary, fontSize = 14.sp) },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = appColors.textSecondary) },
                            trailingIcon = if (inlineQuery.isNotEmpty()) {
                                {
                                    IconButton(onClick = { inlineQuery = "" }) {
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
                                unfocusedBorderColor = appColors.textSecondary.copy(alpha = 0.28f),
                                focusedContainerColor = appColors.surface.copy(alpha = 0.7f),
                                unfocusedContainerColor = appColors.surface.copy(alpha = 0.55f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    }
                }

                // ── 2. SUBCARPETAS GRANDES CON CARÁTULA AUTOMÁTICA (Capturas 1 y 2) ──
                items(subfolders, key = { it.path }) { folder ->
                    val isSelected = selectedFolderPaths.contains(folder.path)
                    val (count, totalMs, coverCandidates) = folderStats[folder.path] ?: Triple(0, 0L, emptyList())
                    PowerampFolderRow(
                        folderName = folder.name,
                        parentName = if (isAtRoot) "Almacenamiento" else (node?.name ?: folder.getParentDisplayName()),
                        songCount = count,
                        totalDurationMs = totalMs,
                        coverUri = coverCandidates.firstOrNull(),
                        coverCandidates = coverCandidates,
                        appColors = appColors,
                        isSelectionMode = isSelectionMode,
                        isSelected = isSelected,
                        onClick = {
                            if (isSelectionMode) {
                                homeViewModel.toggleFolder(folder.path)
                            } else {
                                // Garantizar que la subcarpeta abra siempre desde el inicio (scroll 0)
                                folderListStates.remove(folder.path)
                                homeViewModel.navigateToFolder(folder)
                            }
                        },
                        onLongClick = {
                            if (isSelectionMode) homeViewModel.toggleFolder(folder.path)
                            else homeViewModel.enterSelectionMode(folderPath = folder.path)
                        },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }

                // ── 3. CANCIONES CON MINIATURA GRANDE Y METADATOS CLAROS (Captura 3) ──
                itemsIndexed(audios, key = { _, audio -> audio.path }) { index, audio ->
                    val isSelected = selectedAudioPaths.contains(audio.path)
                    PowerampAudioRow(
                        audio = audio,
                        appColors = appColors,
                        isSelectionMode = isSelectionMode,
                        isSelected = isSelected,
                        onClick = {
                            if (isSelectionMode) homeViewModel.toggleAudio(audio.path)
                            else playerViewModel.playAudios(audios, index)
                        },
                        onLongClick = {
                            if (isSelectionMode) homeViewModel.toggleAudio(audio.path)
                            else homeViewModel.enterSelectionMode(audioPath = audio.path)
                        },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }

                if (subfolders.isEmpty() && audios.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 64.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (inlineQuery.isNotBlank()) "Sin resultados para \"$inlineQuery\"" else "No se encontraron archivos de audio aquí",
                                color = appColors.textSecondary,
                                fontSize = 15.sp
                            )
                        }
                    }
                }
            }
            } // AnimatedContent
        }
    }

    // ── Diálogo para Renombrar ──
    val renameTarget = itemToRename
    if (renameTarget != null) {
        AlertDialog(
            onDismissRequest = { itemToRename = null },
            title = {
                Text(
                    text = when (renameTarget) {
                        is SelectedHomeTarget.Folder -> "Renombrar carpeta"
                        is SelectedHomeTarget.Audio -> "Renombrar canción"
                    },
                    color = appColors.textPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column {
                    Text("Ingresa el nuevo nombre:", color = appColors.textSecondary, fontSize = 14.sp)
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = renameText,
                        onValueChange = { renameText = it },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = appColors.accent,
                            unfocusedBorderColor = appColors.textSecondary.copy(alpha = 0.4f),
                            focusedTextColor = appColors.textPrimary,
                            unfocusedTextColor = appColors.textPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val clean = renameText.trim()
                        val targetSnapshot = renameTarget
                        itemToRename = null
                        if (clean.isNotBlank()) {
                            coroutineScope.launch {
                                val success = withContext(Dispatchers.IO) {
                                    when (targetSnapshot) {
                                        is SelectedHomeTarget.Folder -> FileOperations.renameFolder(context, targetSnapshot.folder, clean)
                                        is SelectedHomeTarget.Audio -> FileOperations.renameAudio(context, targetSnapshot.audio, clean)
                                    }
                                }
                                if (success) {
                                    homeViewModel.exitSelectionMode()
                                    homeViewModel.rescan()
                                    Toast.makeText(context, "Renombrado con éxito", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "No se pudo renombrar el archivo", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                ) {
                    Text("Guardar", color = appColors.accent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { itemToRename = null }) {
                    Text("Cancelar", color = appColors.textSecondary)
                }
            },
            containerColor = appColors.surface,
            shape = RoundedCornerShape(20.dp)
        )
    }

    // ── Diálogo de Confirmación para Eliminar Varios ──
    if (showDeleteMultipleDialog) {
        val (foldersToDelete, audiosToDelete) = homeViewModel.getSelectedFoldersAndAudios()
        val totalSelected = foldersToDelete.size + audiosToDelete.size
        AlertDialog(
            onDismissRequest = {
                showDeleteMultipleDialog = false
                homeViewModel.resetDeleteMultipleEvent()
            },
            title = {
                Text(
                    text = "¿Eliminar $totalSelected elementos permanentemente?",
                    color = Color(0xFFE53935),
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Se eliminarán definitivamente los archivos físicos y carpetas seleccionadas de tu dispositivo. Esta acción no se puede deshacer.",
                    color = appColors.textSecondary,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteMultipleDialog = false
                        coroutineScope.launch {
                            val deletedCount = withContext(Dispatchers.IO) {
                                var count = 0
                                foldersToDelete.forEach { folder ->
                                    if (FileOperations.deleteFolder(context, folder)) count++
                                }
                                audiosToDelete.forEach { audio ->
                                    if (FileOperations.deleteAudio(context, audio)) count++
                                }
                                count
                            }
                            homeViewModel.exitSelectionMode()
                            homeViewModel.rescan()
                            val msg = if (deletedCount > 0) {
                                "$deletedCount de $totalSelected elementos eliminados"
                            } else {
                                "No se pudieron eliminar los elementos seleccionados"
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Eliminar todos", color = Color(0xFFE53935), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDeleteMultipleDialog = false
                        homeViewModel.resetDeleteMultipleEvent()
                    }
                ) {
                    Text("Cancelar", color = appColors.textSecondary)
                }
            },
            containerColor = appColors.surface,
            shape = RoundedCornerShape(20.dp)
        )
    }
}

@Composable
private fun GlassPillButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    Surface(
        onClick = onClick,
        color = Color.Black.copy(alpha = 0.56f),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

@Composable
private fun PowerampActionPillRow(
    appColors: AppColors,
    onHeroOverlay: Boolean,
    onShuffle: () -> Unit,
    onPlayAll: () -> Unit,
    onToggleSearch: () -> Unit,
    onEnterSelection: () -> Unit,
    showSortMenu: Boolean,
    onToggleSortMenu: (Boolean) -> Unit,
    currentSort: HomeSortOrder,
    onSelectSort: (HomeSortOrder) -> Unit
) {
    val pillCustomSpec = com.frito.music.ui.theme.LocalCustomThemeSpec.current
    val pillBg = when {
        onHeroOverlay -> Color.Black.copy(alpha = 0.62f)
        pillCustomSpec.isFrutigerAero -> Color.White.copy(alpha = 0.78f)
        pillCustomSpec.isVaporSunset -> Color(0xCC240F42)
        else -> appColors.surface.copy(alpha = 0.82f)
    }
    val pillBorder = when {
        onHeroOverlay -> Color.White.copy(alpha = 0.22f)
        pillCustomSpec.isFrutigerAero -> Color.White.copy(alpha = 0.96f)
        pillCustomSpec.isVaporSunset -> appColors.accent.copy(alpha = 0.62f)
        else -> appColors.textSecondary.copy(alpha = 0.22f)
    }
    val contentTint = if (onHeroOverlay) Color.White else appColors.textPrimary

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        @Composable
        fun IconPill(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
            Surface(
                onClick = onClick,
                color = pillBg,
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, pillBorder),
                modifier = Modifier.height(40.dp)
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = desc, tint = contentTint, modifier = Modifier.size(20.dp))
                }
            }
        }

        IconPill(Icons.Rounded.Shuffle, "Aleatorio", onShuffle)
        IconPill(Icons.Rounded.PlayArrow, "Reproducir todo", onPlayAll)
        IconPill(Icons.Rounded.Search, "Filtrar", onToggleSearch)

        Surface(
            onClick = onEnterSelection,
            color = pillBg,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, pillBorder),
            modifier = Modifier
                .weight(1f)
                .height(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                Text(
                    text = "Seleccionar",
                    color = contentTint,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }

        Box {
            Surface(
                onClick = { onToggleSortMenu(true) },
                color = pillBg,
                shape = CircleShape,
                border = BorderStroke(1.dp, pillBorder),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Ordenar", tint = contentTint, modifier = Modifier.size(20.dp))
                }
            }
            DropdownMenu(
                expanded = showSortMenu,
                onDismissRequest = { onToggleSortMenu(false) },
                modifier = Modifier.background(appColors.surface)
            ) {
                HomeSortOrder.entries.forEach { order ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = order.label,
                                color = if (order == currentSort) appColors.accent else appColors.textPrimary,
                                fontWeight = if (order == currentSort) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        onClick = {
                            onSelectSort(order)
                            onToggleSortMenu(false)
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PowerampFolderRow(
    folderName: String,
    parentName: String,
    songCount: Int,
    totalDurationMs: Long,
    coverUri: String?,
    appColors: AppColors,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    coverCandidates: List<String> = listOfNotNull(coverUri),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val customSpec = com.frito.music.ui.theme.LocalCustomThemeSpec.current
    val isPixel = customSpec.isPixelArt
    val isCyber = customSpec.isCyberpunk
    val isWalkman = customSpec.isWalkman
    val isVaporwave = customSpec.isVaporwave
    val isLiquidGlass = customSpec.isLiquidGlass
    val isVaporSunset = customSpec.isVaporSunset
    val isFrutigerAero = customSpec.isFrutigerAero
    val secondaryAccent = remember(customSpec.accentSecondaryHex) {
        com.frito.music.ui.theme.FritoThemeEngine.parseHexColor(customSpec.accentSecondaryHex, Color(0xFFFFD166))
    }
    val rowShape: androidx.compose.ui.graphics.Shape = remember(isPixel, isCyber, isWalkman, isVaporwave, isLiquidGlass, isVaporSunset, isFrutigerAero, customSpec.enabled, customSpec.cardCornerRadiusDp) {
        when {
            isPixel -> com.frito.music.ui.theme.PixelSteppedShape(stepPx = 6f)
            isCyber -> com.frito.music.ui.theme.ChamferCutShape(cutPx = 22f, asymmetric = true)
            isVaporwave -> RoundedCornerShape(0.dp)
            isWalkman -> RoundedCornerShape(12.dp)
            isLiquidGlass -> RoundedCornerShape(24.dp)
            isVaporSunset -> RoundedCornerShape(18.dp)
            isFrutigerAero -> RoundedCornerShape(22.dp)
            else -> RoundedCornerShape(16.dp)
        }
    }
    val coverShape: androidx.compose.ui.graphics.Shape = remember(isPixel, isCyber, isVaporwave, isLiquidGlass, isVaporSunset, isFrutigerAero) {
        when {
            isPixel -> com.frito.music.ui.theme.PixelSteppedShape(stepPx = 4f)
            isCyber -> com.frito.music.ui.theme.ChamferCutShape(cutPx = 14f, asymmetric = false)
            isVaporwave -> RoundedCornerShape(0.dp)
            isLiquidGlass -> RoundedCornerShape(18.dp)
            isVaporSunset -> RoundedCornerShape(14.dp)
            isFrutigerAero -> RoundedCornerShape(16.dp)
            else -> RoundedCornerShape(14.dp)
        }
    }
    val hasCardChrome = isPixel || isCyber || isWalkman || isVaporwave || isLiquidGlass || isVaporSunset || isFrutigerAero
    val bgColor = when {
        isSelected -> appColors.accent.copy(alpha = 0.22f)
        isPixel || isCyber || isWalkman -> appColors.surface.copy(alpha = 0.92f)
        else -> Color.Transparent
    }
    val borderColor = when {
        isSelected -> appColors.accent.copy(alpha = 0.85f)
        isPixel -> appColors.accent.copy(alpha = 0.55f)
        isCyber -> appColors.accent.copy(alpha = 0.45f)
        isWalkman -> appColors.accent.copy(alpha = 0.40f)
        else -> Color.Transparent
    }
    val cardTitleColor = if (isVaporwave) Color(0xFF0A0A0A) else appColors.textPrimary
    val cardSubColor = if (isVaporwave) Color(0xFF333333) else appColors.textSecondary
    var candidateIdx by remember(coverCandidates) { mutableIntStateOf(0) }
    val activeCoverUri = coverCandidates.getOrNull(candidateIdx)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                when {
                    isLiquidGlass -> Modifier.liquidGlassSurface(shape = rowShape, tintColor = appColors.accent, isHighlighted = isSelected)
                    isVaporSunset -> Modifier.vaporSynthSurface(shape = rowShape, pinkAccent = appColors.accent, cyanAccent = secondaryAccent, isHighlighted = isSelected)
                    isFrutigerAero -> Modifier.frutigerAeroSurface(shape = rowShape, accentBlue = appColors.accent, accentGreen = secondaryAccent, isHighlighted = isSelected)
                    isVaporwave -> Modifier.win95Bevel(pressed = isSelected, fillColor = Color(0xFFC0C0C0))
                    else -> Modifier
                        .clip(rowShape)
                        .background(bgColor)
                        .then(
                            if (borderColor != Color.Transparent) Modifier.border(
                                width = if (isPixel) 2.dp else 1.2.dp,
                                color = borderColor,
                                shape = rowShape
                            ) else Modifier
                        )
                }
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = if (hasCardChrome) 10.dp else 6.dp, horizontal = if (hasCardChrome) 10.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isSelectionMode) {
            Icon(
                imageVector = if (isSelected) Icons.Rounded.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                contentDescription = null,
                tint = if (isSelected) appColors.accent else appColors.textSecondary,
                modifier = Modifier
                    .padding(end = 10.dp)
                    .size(24.dp)
            )
        }

        // Carátula cuadrada redondeada grande (84dp, estilo Poweramp / Pixel / Cyberpunk)
        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(coverShape)
                .background(appColors.surface)
                .then(
                    when {
                        isPixel -> Modifier.border(2.dp, secondaryAccent.copy(alpha = 0.8f), coverShape)
                        isCyber -> Modifier.border(1.3.dp, appColors.accent.copy(alpha = 0.7f), coverShape)
                        isVaporSunset -> Modifier.border(1.4.dp, secondaryAccent.copy(alpha = 0.78f), coverShape)
                        isFrutigerAero -> Modifier.border(1.6.dp, Color.White.copy(alpha = 0.95f), coverShape)
                        else -> Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Folder,
                contentDescription = null,
                tint = appColors.accent.copy(alpha = 0.72f),
                modifier = Modifier.size(38.dp)
            )
            if (!activeCoverUri.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(activeCoverUri)
                        .size(220)
                        .crossfade(160)
                        .build(),
                    contentDescription = folderName,
                    contentScale = ContentScale.Crop,
                    onError = { candidateIdx++ },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Spacer(modifier = Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = folderName,
                color = cardTitleColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = parentName,
                color = cardTitleColor.copy(alpha = 0.72f),
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = cardSubColor,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = "$songCount | ${FolderNode.formatTotalDuration(totalDurationMs)}",
                    color = cardSubColor,
                    fontSize = 12.5.sp
                )
            }
        }

        Icon(
            imageVector = Icons.Rounded.Folder,
            contentDescription = null,
            tint = cardSubColor.copy(alpha = 0.65f),
            modifier = Modifier
                .padding(start = 8.dp, end = 4.dp)
                .size(20.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PowerampAudioRow(
    audio: AudioFile,
    appColors: AppColors,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val customSpec = com.frito.music.ui.theme.LocalCustomThemeSpec.current
    val isPixel = customSpec.isPixelArt
    val isCyber = customSpec.isCyberpunk
    val isWalkman = customSpec.isWalkman
    val isVaporwave = customSpec.isVaporwave
    val isLiquidGlass = customSpec.isLiquidGlass
    val isVaporSunset = customSpec.isVaporSunset
    val isFrutigerAero = customSpec.isFrutigerAero
    val secondaryAccent = remember(customSpec.accentSecondaryHex) {
        com.frito.music.ui.theme.FritoThemeEngine.parseHexColor(customSpec.accentSecondaryHex, Color(0xFF00F0FF))
    }
    val hasCardChrome = isPixel || isCyber || isWalkman || isVaporwave || isLiquidGlass || isVaporSunset || isFrutigerAero
    val rowShape: androidx.compose.ui.graphics.Shape = remember(isPixel, isCyber, isWalkman, isVaporwave, isLiquidGlass, isVaporSunset, isFrutigerAero) {
        when {
            isPixel -> com.frito.music.ui.theme.PixelSteppedShape(stepPx = 5f)
            isCyber -> com.frito.music.ui.theme.ChamferCutShape(cutPx = 18f, asymmetric = true)
            isVaporwave -> RoundedCornerShape(0.dp)
            isWalkman -> RoundedCornerShape(10.dp)
            isLiquidGlass -> RoundedCornerShape(22.dp)
            isVaporSunset -> RoundedCornerShape(16.dp)
            isFrutigerAero -> RoundedCornerShape(20.dp)
            else -> RoundedCornerShape(14.dp)
        }
    }
    val coverShape: androidx.compose.ui.graphics.Shape = remember(isPixel, isCyber, isVaporwave, isLiquidGlass, isVaporSunset, isFrutigerAero) {
        when {
            isPixel -> com.frito.music.ui.theme.PixelSteppedShape(stepPx = 4f)
            isCyber -> com.frito.music.ui.theme.ChamferCutShape(cutPx = 12f, asymmetric = false)
            isVaporwave -> RoundedCornerShape(0.dp)
            isLiquidGlass -> RoundedCornerShape(16.dp)
            isVaporSunset -> RoundedCornerShape(12.dp)
            isFrutigerAero -> RoundedCornerShape(14.dp)
            else -> RoundedCornerShape(12.dp)
        }
    }
    val trackTitleColor = if (isVaporwave) Color(0xFF0A0A0A) else appColors.textPrimary
    val trackSubColor = if (isVaporwave) Color(0xFF333333) else appColors.textSecondary
    val ext = remember(audio.path) {
        audio.path.substringAfterLast('.', "mp3").lowercase(Locale.ROOT)
    }
    val durationStr = remember(audio.durationMs) { FolderNode.formatTotalDuration(audio.durationMs) }
    val subtitle = remember(audio.artist, audio.album) {
        if (audio.album.isNotBlank() && !audio.album.equals("Álbum Desconocido", ignoreCase = true)) {
            "${audio.artist} - ${audio.album}"
        } else {
            audio.artist
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                when {
                    isLiquidGlass -> Modifier.liquidGlassSurface(shape = rowShape, tintColor = appColors.accent, isHighlighted = isSelected)
                    isVaporSunset -> Modifier.vaporSynthSurface(shape = rowShape, pinkAccent = appColors.accent, cyanAccent = secondaryAccent, isHighlighted = isSelected)
                    isFrutigerAero -> Modifier.frutigerAeroSurface(shape = rowShape, accentBlue = appColors.accent, accentGreen = secondaryAccent, isHighlighted = isSelected)
                    isVaporwave -> Modifier.win95Bevel(pressed = isSelected, fillColor = Color(0xFFC0C0C0))
                    else -> Modifier
                        .clip(rowShape)
                        .background(
                            when {
                                isSelected -> appColors.accent.copy(alpha = 0.20f)
                                isPixel || isCyber || isWalkman -> appColors.surface.copy(alpha = 0.84f)
                                else -> Color.Transparent
                            }
                        )
                        .then(
                            when {
                                isSelected -> Modifier.border(1.4.dp, appColors.accent.copy(alpha = 0.8f), rowShape)
                                isPixel -> Modifier.border(1.6.dp, appColors.accent.copy(alpha = 0.40f), rowShape)
                                isCyber || isWalkman -> Modifier.border(1.dp, appColors.accent.copy(alpha = 0.35f), rowShape)
                                else -> Modifier
                            }
                        )
                }
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = if (hasCardChrome) 8.dp else 6.dp, horizontal = if (hasCardChrome) 8.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isSelectionMode) {
            Icon(
                imageVector = if (isSelected) Icons.Rounded.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                contentDescription = null,
                tint = if (isSelected) appColors.accent else appColors.textSecondary,
                modifier = Modifier
                    .padding(end = 10.dp)
                    .size(24.dp)
            )
        }

        // Carátula grande (66dp, estilo Poweramp / Pixel / Cyberpunk)
        Box(
            modifier = Modifier
                .size(66.dp)
                .clip(coverShape)
                .background(appColors.surface),
            contentAlignment = Alignment.Center
        ) {
            if (!audio.albumUri.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(audio.albumUri)
                        .size(180)
                        .crossfade(200)
                        .build(),
                    contentDescription = audio.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = appColors.textSecondary,
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = audio.title,
                color = trackTitleColor,
                fontSize = 16.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = trackTitleColor.copy(alpha = 0.78f),
                fontSize = 13.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "$durationStr | $ext",
                color = trackSubColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
