package com.frito.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.frito.music.data.network.yt.YouTubeRepository
import com.frito.music.data.preferences.AppBehaviorPreferences
import com.frito.music.data.preferences.VideoCanvasMode
import com.frito.music.data.preferences.VideoCanvasQuality
import com.frito.music.ui.theme.LocalAppColors

/**
 * Configuración de Calidad y Control de Datos para Video Canvas (480p / 720p / 1080p / Automático
 * + Siempre / Solo Wi-Fi / Solo manual) junto con opciones de reproducción inteligente.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoCanvasSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current

    var selectedQuality by remember { mutableStateOf(AppBehaviorPreferences.getVideoCanvasQuality(context)) }
    var selectedMode by remember { mutableStateOf(AppBehaviorPreferences.getVideoCanvasMode(context)) }
    var autoplayEnabled by remember { mutableStateOf(AppBehaviorPreferences.isAutoplayEnabled(context)) }
    var preloadFullWifi by remember { mutableStateOf(AppBehaviorPreferences.isPreloadFullTrackOnWifi(context)) }
    var autoResumeStream by remember { mutableStateOf(AppBehaviorPreferences.isAutoResumeStreamOnReconnect(context)) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Video y Reproducción", color = appColors.textPrimary, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver", tint = appColors.textPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = appColors.background)
            )
        },
        containerColor = appColors.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .padding(bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // ── Calidad de Video Canvas ──
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "CALIDAD DE VIDEO CANVAS",
                    color = appColors.accent,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                VideoCanvasQuality.entries.forEach { quality ->
                    val isSelected = quality == selectedQuality
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(appColors.surface)
                            .border(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) appColors.accent else Color.Transparent,
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable {
                                selectedQuality = quality
                                AppBehaviorPreferences.setVideoCanvasQuality(context, quality)
                            }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = quality.title,
                                color = appColors.textPrimary,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = quality.subtitle,
                                color = appColors.textSecondary,
                                fontSize = 12.5.sp
                            )
                        }
                        Icon(
                            imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                            contentDescription = null,
                            tint = if (isSelected) appColors.accent else appColors.textSecondary
                        )
                    }
                }
            }

            // ── Control de datos para Video Canvas ──
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "CONTROL DE DATOS DE VIDEO",
                    color = appColors.accent,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                VideoCanvasMode.entries.forEach { mode ->
                    val isSelected = mode == selectedMode
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(appColors.surface)
                            .border(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) appColors.accent else Color.Transparent,
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable {
                                selectedMode = mode
                                AppBehaviorPreferences.setVideoCanvasMode(context, mode)
                            }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = mode.title,
                                color = appColors.textPrimary,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = mode.subtitle,
                                color = appColors.textSecondary,
                                fontSize = 12.5.sp
                            )
                        }
                        Icon(
                            imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                            contentDescription = null,
                            tint = if (isSelected) appColors.accent else appColors.textSecondary
                        )
                    }
                }
            }

            // ── Comportamiento Inteligente de Reproducción ──
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(appColors.surface)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "REPRODUCCIÓN INTELIGENTE",
                    color = appColors.accent,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )

                BehaviorToggleRow(
                    title = "Autoplay / Radio continua",
                    subtitle = "Al terminar tu cola o una canción buscada, reproduce temas similares automáticamente",
                    checked = autoplayEnabled,
                    onCheckedChange = {
                        autoplayEnabled = it
                        AppBehaviorPreferences.setAutoplayEnabled(context, it)
                    }
                )

                HorizontalDivider(color = appColors.textSecondary.copy(alpha = 0.14f))

                BehaviorToggleRow(
                    title = "Precarga completa en Wi-Fi",
                    subtitle = "Descarga en caché la siguiente canción cuando falten ~25s para transiciones sin cortes",
                    checked = preloadFullWifi,
                    onCheckedChange = {
                        preloadFullWifi = it
                        AppBehaviorPreferences.setPreloadFullTrackOnWifi(context, it)
                    }
                )

                HorizontalDivider(color = appColors.textSecondary.copy(alpha = 0.14f))

                BehaviorToggleRow(
                    title = "Retomar Stream automáticamente al volver la red",
                    subtitle = "Si se cortó el internet y pasaste a offline, vuelve solo a tu cola de Stream (si está desactivado, muestra un aviso discreto)",
                    checked = autoResumeStream,
                    onCheckedChange = {
                        autoResumeStream = it
                        AppBehaviorPreferences.setAutoResumeStreamOnReconnect(context, it)
                    }
                )
            }
        }
    }
}

@Composable
private fun BehaviorToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val appColors = LocalAppColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                color = appColors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                color = appColors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = appColors.accent,
                uncheckedThumbColor = Color.Gray,
                uncheckedTrackColor = appColors.background
            )
        )
    }
}
