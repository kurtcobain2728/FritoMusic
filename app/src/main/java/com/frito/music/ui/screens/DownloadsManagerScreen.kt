package com.frito.music.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Observer
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.frito.music.downloader.DownloadRetryHelper
import com.frito.music.downloader.OnlineMusicDownloadWorker
import com.frito.music.ui.theme.LocalAppColors
import com.frito.music.ui.theme.textColorForBackground
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsManagerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    val scope = rememberCoroutineScope()

    var workInfos by remember { mutableStateOf<List<WorkInfo>>(emptyList()) }

    DisposableEffect(context) {
        val liveData = WorkManager.getInstance(context).getWorkInfosByTagLiveData("download")
        val observer = Observer<List<WorkInfo>> { infos -> workInfos = infos }
        liveData.observeForever(observer)
        onDispose { liveData.removeObserver(observer) }
    }

    val sortedWorkInfos = remember(workInfos) {
        workInfos.sortedWith(
            compareBy<WorkInfo>(
                { info ->
                    val failed = info.state == WorkInfo.State.FAILED || info.outputData.getBoolean("failed", false)
                    when {
                        info.state == WorkInfo.State.RUNNING -> 0
                        info.state == WorkInfo.State.ENQUEUED -> 1
                        info.state == WorkInfo.State.BLOCKED -> 2
                        failed -> 3
                        else -> 4
                    }
                },
                { info ->
                    info.tags.firstOrNull { it.startsWith("track_order:") }
                        ?.removePrefix("track_order:")
                        ?.toIntOrNull() ?: Int.MAX_VALUE
                }
            )
        )
    }

    val stats = remember(workInfos) {
        var running = 0
        var queued = 0
        var succeeded = 0
        var failed = 0
        var skipped = 0
        for (info in workInfos) {
            val isFail = info.state == WorkInfo.State.FAILED || info.outputData.getBoolean("failed", false)
            val isSkip = info.outputData.getBoolean("skipped_duplicate", false)
            when {
                info.state == WorkInfo.State.RUNNING -> running++
                info.state == WorkInfo.State.ENQUEUED || info.state == WorkInfo.State.BLOCKED -> queued++
                isFail -> failed++
                info.state == WorkInfo.State.SUCCEEDED && isSkip -> skipped++
                info.state == WorkInfo.State.SUCCEEDED -> succeeded++
            }
        }
        val activeTotal = running + queued + succeeded + failed + skipped
        val doneCount = succeeded + failed + skipped
        DownloadBatchStats(running, queued, succeeded, failed, skipped, doneCount, activeTotal)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Gestor de Descargas", color = appColors.textPrimary, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver", tint = appColors.textPrimary)
                    }
                },
                actions = {
                    IconButton(onClick = {
                        WorkManager.getInstance(context).pruneWork()
                        Toast.makeText(context, "Historial limpiado", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(Icons.Default.ClearAll, contentDescription = "Limpiar Historial", tint = appColors.textPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = appColors.background)
            )
        },
        containerColor = appColors.background
    ) { padding ->
        if (sortedWorkInfos.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(
                    text = "No hay descargas recientes",
                    color = appColors.textSecondary,
                    fontSize = 16.sp
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 110.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // ── Tarjeta resumen global + acciones en lote (Reintentar fallidas / Cancelar cola) ──
                item(key = "batch_summary") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(appColors.surface)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val headline = when {
                            stats.running > 0 || stats.queued > 0 ->
                                "Descargando ${(stats.doneCount + 1).coerceAtMost(stats.total)} de ${stats.total}"
                            stats.failed > 0 ->
                                "Completado con ${stats.failed} error(es)"
                            else ->
                                "${stats.succeeded} descarga(s) completadas"
                        }
                        Text(
                            text = headline,
                            color = appColors.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )

                        if (stats.total > 0) {
                            val globalProgress = (stats.doneCount.toFloat() / stats.total.toFloat()).coerceIn(0f, 1f)
                            LinearProgressIndicator(
                                progress = { globalProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = if (stats.failed > 0 && stats.running == 0) Color(0xFFFFA726) else appColors.accent,
                                trackColor = appColors.background
                            )
                            Text(
                                text = buildString {
                                    append("Listas: ${stats.succeeded}")
                                    if (stats.queued > 0) append(" • En cola: ${stats.queued}")
                                    if (stats.skipped > 0) append(" • Ya existían: ${stats.skipped}")
                                    if (stats.failed > 0) append(" • Fallidas: ${stats.failed}")
                                },
                                color = appColors.textSecondary,
                                fontSize = 12.5.sp
                            )
                        }

                        if (stats.failed > 0 || stats.running > 0 || stats.queued > 0) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (stats.failed > 0) {
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                val retried = withContext(Dispatchers.IO) {
                                                    DownloadRetryHelper.retryAllFailedSync(context)
                                                }
                                                Toast.makeText(
                                                    context,
                                                    if (retried > 0) "Reintentando $retried pista(s) fallida(s)" else "Sin pistas reintentables",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = appColors.accent),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            Icons.Default.Refresh,
                                            contentDescription = null,
                                            tint = textColorForBackground(appColors.accent),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            "Reintentar fallidas (${stats.failed})",
                                            color = textColorForBackground(appColors.accent),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1
                                        )
                                    }
                                }

                                if (stats.running > 0 || stats.queued > 0) {
                                    OutlinedButton(
                                        onClick = {
                                            WorkManager.getInstance(context).cancelAllWorkByTag("download")
                                            Toast.makeText(context, "Cola de descargas cancelada", Toast.LENGTH_SHORT).show()
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Cancel,
                                            contentDescription = null,
                                            tint = Color(0xFFE57373),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            "Cancelar cola",
                                            color = Color(0xFFE57373),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                items(sortedWorkInfos, key = { it.id }) { workInfo ->
                    DownloadItem(workInfo)
                }
            }
        }
    }
}

private data class DownloadBatchStats(
    val running: Int,
    val queued: Int,
    val succeeded: Int,
    val failed: Int,
    val skipped: Int,
    val doneCount: Int,
    val total: Int
)

@Composable
fun DownloadItem(workInfo: WorkInfo) {
    val appColors = LocalAppColors.current
    val context = LocalContext.current

    val errorDetail = workInfo.outputData.getString("error")
    val errorLog = workInfo.outputData.getString("errorLog")
    val isFailed = workInfo.state == WorkInfo.State.FAILED || workInfo.outputData.getBoolean("failed", false)
    val isSkippedDuplicate = workInfo.state == WorkInfo.State.SUCCEEDED && workInfo.outputData.getBoolean("skipped_duplicate", false)

    var showLogDialog by remember { mutableStateOf(false) }

    val progressData = workInfo.progress
    val progress = progressData.getInt(OnlineMusicDownloadWorker.PROGRESS, 0)
    val speed = progressData.getString(OnlineMusicDownloadWorker.SPEED) ?: ""
    val downloadedMb = progressData.getFloat(OnlineMusicDownloadWorker.DOWNLOADED_MB, 0f)
    val totalMb = progressData.getFloat(OnlineMusicDownloadWorker.TOTAL_MB, 0f)
    val isRunning = workInfo.state == WorkInfo.State.RUNNING ||
        workInfo.state == WorkInfo.State.ENQUEUED ||
        workInfo.state == WorkInfo.State.BLOCKED

    val progressFloat = when {
        isFailed -> 0f
        workInfo.state == WorkInfo.State.SUCCEEDED -> 1f
        workInfo.state == WorkInfo.State.RUNNING -> (progress / 100f).coerceIn(0f, 1f)
        else -> 0f
    }
    val animatedProgress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = progressFloat,
        animationSpec = androidx.compose.animation.core.tween(300),
        label = "downloadProgress"
    )

    val statusText = when {
        isFailed -> "Error"
        isSkippedDuplicate -> "Ya descargada"
        workInfo.state == WorkInfo.State.ENQUEUED || workInfo.state == WorkInfo.State.BLOCKED -> "En cola"
        workInfo.state == WorkInfo.State.RUNNING -> "Descargando..."
        workInfo.state == WorkInfo.State.SUCCEEDED -> "Completado"
        workInfo.state == WorkInfo.State.CANCELLED -> "Cancelado"
        else -> "Desconocido"
    }

    val statusColor = when {
        isFailed -> Color(0xFFF44336)
        isSkippedDuplicate -> Color(0xFF42A5F5)
        workInfo.state == WorkInfo.State.SUCCEEDED -> Color(0xFF4CAF50)
        workInfo.state == WorkInfo.State.RUNNING -> appColors.accent
        else -> appColors.textSecondary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(appColors.surface)
            .clickable(enabled = isFailed && (!errorDetail.isNullOrEmpty() || !errorLog.isNullOrEmpty())) {
                showLogDialog = true
            }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(appColors.background),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = when {
                    isFailed -> Icons.Default.Error
                    workInfo.state == WorkInfo.State.SUCCEEDED -> Icons.Default.CheckCircle
                    else -> Icons.Default.Download
                },
                contentDescription = null,
                tint = statusColor
            )
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val trackName = workInfo.progress.getString("trackName")
                    ?: workInfo.outputData.getString("trackName")
                    ?: workInfo.tags.firstOrNull { it.startsWith("track_label:") }?.removePrefix("track_label:")
                    ?: "Descarga ${workInfo.id.toString().take(6)}"
                Text(
                    text = trackName,
                    color = appColors.textPrimary,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                Text(
                    text = statusText,
                    color = statusColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (isRunning) {
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = appColors.accent,
                    trackColor = Color(0xFF444444)
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "$progress%  ·  " + if (totalMb > 0) String.format(Locale.US, "%.1f / %.1f MB", downloadedMb, totalMb) else String.format(Locale.US, "%.1f MB", downloadedMb),
                        color = appColors.textSecondary,
                        fontSize = 12.sp
                    )
                    if (speed.isNotBlank()) {
                        Text(text = speed, color = appColors.textSecondary, fontSize = 12.sp)
                    }
                }
            }

            if (isFailed && !errorDetail.isNullOrEmpty()) {
                Text(
                    text = errorDetail,
                    color = Color(0xFFE57373),
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (isRunning) {
            IconButton(
                onClick = { WorkManager.getInstance(context).cancelWorkById(workInfo.id) },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(Icons.Default.Close, contentDescription = "Cancelar", tint = appColors.textSecondary, modifier = Modifier.size(20.dp))
            }
        } else if (isFailed) {
            IconButton(
                onClick = {
                    val ok = DownloadRetryHelper.retrySingleWorkInfo(context, workInfo)
                    Toast.makeText(
                        context,
                        if (ok) "Reintentando descarga..." else "No se encontraron datos para reintentar",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Reintentar", tint = appColors.accent, modifier = Modifier.size(20.dp))
            }
        }
    }

    if (showLogDialog) {
        AlertDialog(
            onDismissRequest = { showLogDialog = false },
            title = { Text("Detalle del error", color = appColors.textPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (!errorDetail.isNullOrEmpty()) {
                        Text(errorDetail, color = Color(0xFFE57373), fontSize = 14.sp)
                    }
                    if (!errorLog.isNullOrEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(errorLog, color = appColors.textSecondary, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLogDialog = false }) {
                    Text("Cerrar", color = appColors.accent)
                }
            },
            containerColor = appColors.surface,
            shape = RoundedCornerShape(18.dp)
        )
    }
}
