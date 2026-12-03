package com.frito.music.ui.screens.player

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.frito.music.data.models.AudioFile
import com.frito.music.data.models.Playlist
import com.frito.music.ui.theme.AppColors
import com.frito.music.ui.theme.HapticHelper
import com.frito.music.ui.theme.textColorForBackground
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerLocalPlaylistSheet(
    playlists: List<Playlist>,
    appColors: AppColors,
    onDismiss: () -> Unit,
    onCreateNewClick: () -> Unit,
    onSelectPlaylist: (String) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = appColors.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = "Añadir a la lista",
                color = appColors.textPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(16.dp)
            )

            LazyColumn(
                modifier = Modifier.heightIn(max = 350.dp)
            ) {
                item(key = "create_new_local_playlist") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onCreateNewClick)
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .background(appColors.background, RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Crear", tint = appColors.textPrimary)
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Text("Crear lista de reproducción", color = appColors.textPrimary, fontSize = 16.sp)
                    }
                }
                itemsIndexed(playlists, key = { index, playlist -> "${playlist.id}_$index" }) { _, playlist ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectPlaylist(playlist.id) }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .background(appColors.background, RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Lista", tint = appColors.textSecondary)
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Column {
                            Text(playlist.name, color = appColors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Text("${playlist.audioPaths.size} canciones", color = appColors.textSecondary, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlayerCreatePlaylistDialog(
    playlistName: String,
    onNameChange: (String) -> Unit,
    appColors: AppColors,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Nueva Lista de Reproducción", color = appColors.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = playlistName,
                onValueChange = onNameChange,
                label = { Text("Nombre", color = appColors.textSecondary) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = appColors.textPrimary,
                    unfocusedTextColor = appColors.textPrimary,
                    focusedBorderColor = appColors.accent,
                    unfocusedBorderColor = appColors.textSecondary
                )
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Guardar", color = appColors.accent, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = appColors.textSecondary)
            }
        },
        containerColor = appColors.surface,
        shape = RoundedCornerShape(20.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerNerdStatsSheet(
    audio: AudioFile,
    isOnline: Boolean,
    currentVideoId: String?,
    appColors: AppColors,
    onDismiss: () -> Unit,
    onSaveMetadata: (title: String, artist: String, album: String) -> Unit
) {
    val context = LocalContext.current
    val isDark = appColors.isDark

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = appColors.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        val scope = rememberCoroutineScope()
        var isEditMode by remember(audio.path) { mutableStateOf(false) }
        var showTechnicalDetails by remember(audio.path) { mutableStateOf(false) }
        var editTitle by remember(audio.path) { mutableStateOf(audio.title) }
        var editArtist by remember(audio.path) { mutableStateOf(audio.artist) }
        var editAlbum by remember(audio.path) { mutableStateOf(audio.album) }

        val fileFormat = remember(audio.path, isOnline) {
            if (isOnline) "Streaming (WebM / Opus / AAC)"
            else if (audio.path.contains(".")) audio.path.substringAfterLast(".").uppercase()
            else "Desconocido"
        }

        var fileSizeStr by remember(audio.path, isOnline) {
            mutableStateOf(if (isOnline) "En línea (YouTube Music)" else "Calculando...")
        }
        LaunchedEffect(audio.path, isOnline) {
            if (!isOnline) {
                fileSizeStr = withContext(Dispatchers.IO) {
                    val file = File(audio.path)
                    if (file.exists()) {
                        String.format(Locale.US, "%.2f MB", file.length() / (1024.0 * 1024.0))
                    } else "Desconocido"
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Información de la pista",
                    color = appColors.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                if (!isOnline) {
                    TextButton(onClick = { isEditMode = !isEditMode }) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = null,
                            tint = appColors.accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isEditMode) "Cancelar" else "Editar",
                            color = appColors.accent,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Text(
                text = "FICHA MUSICAL",
                color = appColors.accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp,
                modifier = Modifier.padding(bottom = 8.dp)
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (isDark) Color.White.copy(alpha = 0.05f) else Color.Black.copy(alpha = 0.03f))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                NerdStatRow("Título", audio.title, appColors)
                NerdStatRow("Artista", audio.artist, appColors)
                if (audio.album.isNotBlank() && !audio.album.equals("Álbum Desconocido", ignoreCase = true)) {
                    NerdStatRow("Álbum", audio.album, appColors)
                }
                NerdStatRow("Formato / Códec", fileFormat, appColors)
                NerdStatRow("Duración", formatDuration(audio.durationMs), appColors)
                NerdStatRow("Tamaño / Origen", fileSizeStr, appColors)
            }

            // Detalles técnicos (Ruta / ID) ocultos por defecto para mantener la UI limpia
            Spacer(modifier = Modifier.height(10.dp))
            TextButton(
                onClick = { showTechnicalDetails = !showTechnicalDetails },
                modifier = Modifier.align(Alignment.Start)
            ) {
                Text(
                    text = if (showTechnicalDetails) "Ocultar detalles técnicos" else "Mostrar detalles técnicos",
                    color = appColors.textSecondary,
                    fontSize = 12.sp
                )
            }
            if (showTechnicalDetails) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isDark) Color.White.copy(alpha = 0.04f) else Color.Black.copy(alpha = 0.02f))
                        .padding(12.dp)
                ) {
                    NerdStatRow(
                        if (isOnline) "ID de YouTube" else "Ruta local",
                        if (isOnline) (currentVideoId ?: "Stream") else audio.path,
                        appColors
                    )
                }
            }

            // Edición real de etiquetas ID3/FLAC únicamente para archivos offline si el usuario pulsa "Editar"
            if (!isOnline && isEditMode) {
                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "EDITAR ETIQUETAS LOCALES",
                    color = appColors.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                val fieldColors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = appColors.textPrimary,
                    unfocusedTextColor = appColors.textPrimary,
                    focusedBorderColor = appColors.accent,
                    unfocusedBorderColor = appColors.textSecondary.copy(alpha = 0.4f)
                )

                OutlinedTextField(
                    value = editTitle,
                    onValueChange = { editTitle = it },
                    label = { Text("Título", color = appColors.textSecondary) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors
                )

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = editArtist,
                    onValueChange = { editArtist = it },
                    label = { Text("Artista", color = appColors.textSecondary) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors
                )

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = editAlbum,
                    onValueChange = { editAlbum = it },
                    label = { Text("Álbum", color = appColors.textSecondary) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors
                )

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                val file = File(audio.path)
                                if (file.exists()) {
                                    com.frito.music.downloader.AudioTagWriter.writeTags(
                                        file = file,
                                        tags = com.frito.music.downloader.AudioTagWriter.AudioTags(
                                            title = editTitle,
                                            artist = editArtist,
                                            album = editAlbum
                                        )
                                    )
                                    com.frito.music.downloader.StorageUtils.scanAudioFile(
                                        context = context,
                                        file = file,
                                        title = editTitle,
                                        artist = editArtist,
                                        album = editAlbum
                                    )
                                }
                            }
                            onSaveMetadata(editTitle, editArtist, editAlbum)
                            Toast.makeText(context, "Etiquetas actualizadas", Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = appColors.accent)
                ) {
                    Text(
                        text = "Guardar Cambios",
                        color = textColorForBackground(appColors.accent),
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerSpeedPitchSheet(
    playbackSpeed: Float,
    playbackPitch: Float,
    appColors: AppColors,
    onDismiss: () -> Unit,
    onApplyPreset: (String) -> Unit,
    onParametersChange: (speed: Float, pitch: Float) -> Unit
) {
    val isDark = appColors.isDark

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = appColors.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Velocidad y Tono",
                    color = appColors.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                TextButton(onClick = { onApplyPreset("normal") }) {
                    Text("Restablecer", color = appColors.accent, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val isSlowed = (playbackSpeed == 0.97f && playbackPitch == 0.85f)
                val isNormal = (playbackSpeed == 1.00f && playbackPitch == 1.00f)
                val isNightcore = (playbackSpeed == 1.05f && playbackPitch == 1.30f)

                PresetChip(
                    title = "Slowed",
                    subtitle = "0.97x | 0.85",
                    selected = isSlowed,
                    onClick = { onApplyPreset("slowed") },
                    modifier = Modifier.weight(1f),
                    appColors = appColors
                )

                PresetChip(
                    title = "Normal",
                    subtitle = "1.00x | 1.00",
                    selected = isNormal,
                    onClick = { onApplyPreset("normal") },
                    modifier = Modifier.weight(1f),
                    appColors = appColors
                )

                PresetChip(
                    title = "Nightcore",
                    subtitle = "1.05x | 1.30",
                    selected = isNightcore,
                    onClick = { onApplyPreset("nightcore") },
                    modifier = Modifier.weight(1f),
                    appColors = appColors
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Velocidad de reproducción", color = appColors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(
                    String.format(Locale.US, "%.2fx", playbackSpeed),
                    color = appColors.accent,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }

            val sliderColors = SliderDefaults.colors(
                thumbColor = appColors.accent,
                activeTrackColor = appColors.accent,
                inactiveTrackColor = if (isDark) Color.White.copy(alpha = 0.15f) else Color.Black.copy(alpha = 0.10f)
            )

            Slider(
                value = playbackSpeed,
                onValueChange = { newSpeed ->
                    val rounded = (newSpeed * 100f).roundToInt() / 100f
                    onParametersChange(rounded, playbackPitch)
                },
                valueRange = 0.50f..2.00f,
                colors = sliderColors
            )

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Tono", color = appColors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(
                    String.format(Locale.US, "%.2f", playbackPitch),
                    color = appColors.accent,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }

            Slider(
                value = playbackPitch,
                onValueChange = { newPitch ->
                    val rounded = (newPitch * 100f).roundToInt() / 100f
                    onParametersChange(playbackSpeed, rounded)
                },
                valueRange = 0.50f..1.50f,
                colors = sliderColors
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerQueueSheet(
    currentQueue: List<AudioFile>,
    currentQueueIndex: Int,
    isPlaying: Boolean,
    appColors: AppColors,
    haptics: HapticHelper,
    onDismiss: () -> Unit,
    onPlayIndex: (Int) -> Unit,
    autoplayEnabled: Boolean = true,
    onToggleAutoplay: (() -> Unit)? = null,
    onMoveItem: ((Int, Int) -> Unit)? = null,
    onRemoveItem: ((Int) -> Unit)? = null
) {
    val context = LocalContext.current
    val isDark = appColors.isDark

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = appColors.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Cola de reproducción",
                        color = appColors.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${currentQueue.size} pista${if (currentQueue.size != 1) "s" else ""}",
                        color = appColors.textSecondary,
                        fontSize = 13.sp
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Cerrar",
                        tint = appColors.textSecondary
                    )
                }
            }

            if (onToggleAutoplay != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isDark) Color.White.copy(alpha = 0.05f) else Color.Black.copy(alpha = 0.04f))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Autoplay / Radio continua", color = appColors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("Agrega canciones similares automáticamente al finalizar", color = appColors.textSecondary, fontSize = 11.5.sp)
                    }
                    Switch(
                        checked = autoplayEnabled,
                        onCheckedChange = { onToggleAutoplay() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = appColors.accent
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (currentQueue.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No hay canciones en la cola",
                        color = appColors.textSecondary,
                        fontSize = 15.sp
                    )
                }
            } else {
                val listState = rememberLazyListState()
                LaunchedEffect(Unit) {
                    if (currentQueueIndex in currentQueue.indices) {
                        listState.animateScrollToItem(currentQueueIndex)
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(
                        currentQueue,
                        key = { index, item -> "${item.path}_$index" }
                    ) { index, item ->
                        val isCurrent = (index == currentQueueIndex)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (isCurrent) appColors.accent.copy(alpha = 0.15f)
                                    else Color.White.copy(alpha = if (isDark) 0.04f else 0.02f)
                                )
                                .border(
                                    width = if (isCurrent) 1.2.dp else 0.dp,
                                    color = if (isCurrent) appColors.accent.copy(alpha = 0.55f) else Color.Transparent,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    haptics.light()
                                    onPlayIndex(index)
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier.width(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isCurrent && isPlaying) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Sonando",
                                        tint = appColors.accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                } else {
                                    Text(
                                        text = "${index + 1}",
                                        color = if (isCurrent) appColors.accent else appColors.textSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(6.dp))

                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(appColors.surface),
                                contentAlignment = Alignment.Center
                            ) {
                                val artworkUri = item.albumUri
                                if (artworkUri != null) {
                                    val request = remember(artworkUri, context) {
                                        ImageRequest.Builder(context)
                                            .data(artworkUri)
                                            .crossfade(false)
                                            .build()
                                    }
                                    AsyncImage(
                                        model = request,
                                        contentDescription = null,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.MusicNote,
                                        contentDescription = null,
                                        tint = appColors.textSecondary.copy(alpha = 0.4f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(10.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    color = if (isCurrent) appColors.accent else appColors.textPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = item.artist,
                                    color = appColors.textSecondary,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (onMoveItem != null) {
                                if (index > 0) {
                                    IconButton(
                                        onClick = { onMoveItem(index, index - 1) },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Subir", tint = appColors.textSecondary, modifier = Modifier.size(16.dp))
                                    }
                                }
                                if (index < currentQueue.lastIndex) {
                                    IconButton(
                                        onClick = { onMoveItem(index, index + 1) },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Bajar", tint = appColors.textSecondary, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                            if (onRemoveItem != null && currentQueue.size > 1) {
                                IconButton(
                                    onClick = { onRemoveItem(index) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Quitar", tint = Color(0xFFE57373), modifier = Modifier.size(17.dp))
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
 * Hoja rápida del reproductor para Temporizador de Apagado (Sleep Timer)
 * y Sobrevolumen / Amplificador (100% -> 150% / 200%).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerSleepTimerAndBoostSheet(
    sleepRemainingMs: Long,
    stopAfterCurrent: Boolean,
    boostPercent: Int,
    extendedBoostUnlocked: Boolean,
    appColors: AppColors,
    onStartSleepMinutes: (Int) -> Unit,
    onSetStopAfterCurrent: () -> Unit,
    onCancelSleep: () -> Unit,
    onBoostChange: (Int) -> Unit,
    onToggleExtendedBoost: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = appColors.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ── Bloque 1: Sobrevolumen rápido ──
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = appColors.accent)
                    Text("Sobrevolumen", color = appColors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    text = "$boostPercent%",
                    color = if (boostPercent > 150) Color(0xFFFF7043) else appColors.accent,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            val maxRange = if (extendedBoostUnlocked) 200f else 150f
            Slider(
                value = boostPercent.toFloat().coerceIn(100f, maxRange),
                onValueChange = { onBoostChange(it.toInt()) },
                valueRange = 100f..maxRange,
                colors = SliderDefaults.colors(
                    thumbColor = if (boostPercent > 150) Color(0xFFFF7043) else appColors.accent,
                    activeTrackColor = if (boostPercent > 150) Color(0xFFFF7043) else appColors.accent
                )
            )

            // Botones rápidos 100% / 125% / 150% / 200%
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(100, 125, 150, 200).forEach { preset ->
                    val isSelected = boostPercent == preset
                    val isHigh = preset > 150
                    val chipAccent = if (isHigh) Color(0xFFFF7043) else appColors.accent
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isSelected) chipAccent.copy(alpha = 0.22f)
                                else appColors.background.copy(alpha = 0.65f)
                            )
                            .border(
                                width = 1.dp,
                                color = if (isSelected) chipAccent else appColors.textSecondary.copy(alpha = 0.18f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable {
                                if (preset > 150 && !extendedBoostUnlocked) {
                                    onToggleExtendedBoost(true)
                                }
                                onBoostChange(preset)
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "$preset%",
                            color = if (isSelected) chipAccent else appColors.textPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Desbloquear hasta 200%", color = appColors.textSecondary, fontSize = 13.sp)
                Switch(
                    checked = extendedBoostUnlocked,
                    onCheckedChange = onToggleExtendedBoost,
                    colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFFFF7043), checkedThumbColor = Color.White)
                )
            }

            HorizontalDivider(color = appColors.textSecondary.copy(alpha = 0.14f))

            // ── Bloque 2: Temporizador de Apagado (Sleep Timer) ──
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Bedtime, contentDescription = null, tint = appColors.accent)
                    Text("Temporizador de apagado", color = appColors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                if (sleepRemainingMs > 0L || stopAfterCurrent) {
                    TextButton(onClick = onCancelSleep) {
                        Text("Cancelar", color = Color(0xFFE57373), fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (sleepRemainingMs > 0L) {
                Text(
                    text = "Se pausará con fade-out en ${formatDuration(sleepRemainingMs)}",
                    color = appColors.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            } else if (stopAfterCurrent) {
                Text(
                    text = "Activo: se detendrá al terminar esta canción",
                    color = appColors.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(15, 30, 45, 60).forEach { mins ->
                    OutlinedButton(
                        onClick = {
                            onStartSleepMinutes(mins)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 10.dp)
                    ) {
                        Text("${mins}m", color = appColors.textPrimary, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Button(
                onClick = {
                    onSetStopAfterCurrent()
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = appColors.accent),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Al terminar esta canción",
                    color = textColorForBackground(appColors.accent),
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun NerdStatRow(
    label: String,
    value: String,
    appColors: AppColors
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = appColors.textSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = value,
            color = appColors.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}

@Composable
private fun PresetChip(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    appColors: AppColors
) {
    val isDark = appColors.isDark
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) appColors.accent.copy(alpha = 0.20f)
                else (if (isDark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.04f))
            )
            .border(
                width = 1.dp,
                color = if (selected) appColors.accent
                else (if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f)),
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title,
                color = if (selected) appColors.accent else appColors.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = if (selected) appColors.accent.copy(alpha = 0.85f) else appColors.textSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Normal
            )
        }
    }
}
