package com.frito.music.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.frito.music.data.ai.AiConnectionTestResult
import com.frito.music.data.ai.AiProvider
import com.frito.music.data.ai.FritoAiManager
import com.frito.music.ui.theme.LocalAppColors
import com.frito.music.ui.theme.rememberAppHaptics
import com.frito.music.ui.theme.textColorForBackground
import kotlinx.coroutines.launch

/**
 * Pantalla "FritoMusic IA" (BYOK — Bring Your Own Key):
 * Permite al usuario conectar su propia clave API (Gemini, OpenCode, OpenRouter,
 * OpenAI, Claude, DeepSeek, Groq o endpoint compatible), probar la conexión y
 * activar las recomendaciones musicales con IA dentro de Stream.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FritoAiScreen(
    onBack: () -> Unit
) {
    val appColors = LocalAppColors.current
    val context = LocalContext.current
    val haptics = rememberAppHaptics()
    val clipboard = LocalClipboardManager.current
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        FritoAiManager.init(context)
    }

    val config by FritoAiManager.config.collectAsState()

    var showProviderDialog by remember { mutableStateOf(false) }
    var showApiKeyDialog by remember { mutableStateOf(false) }
    var showModelDialog by remember { mutableStateOf(false) }
    var showEndpointDialog by remember { mutableStateOf(false) }
    var showApiKeyRequiredDialog by remember { mutableStateOf(false) }

    var isTestingConnection by remember { mutableStateOf(false) }
    var lastTestResult by remember { mutableStateOf<AiConnectionTestResult?>(null) }

    val cardBg = if (appColors.isDark) Color(0xFF1A1B20) else appColors.surface
    val dividerColor = if (appColors.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
    val aiAccent = Color(0xFF8B5CF6)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "FritoMusic IA",
                            color = appColors.textPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Volver",
                            tint = appColors.textPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent
                )
            )
        },
        containerColor = appColors.background
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 110.dp)
        ) {
            // Cabecera informativa BYOK
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    aiAccent.copy(alpha = 0.24f),
                                    Color(0xFF06B6D4).copy(alpha = 0.14f),
                                    cardBg
                                )
                            )
                        )
                        .border(
                            width = 1.dp,
                            color = aiAccent.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(20.dp)
                        )
                        .padding(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(aiAccent.copy(alpha = 0.24f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = aiAccent,
                                modifier = Modifier.size(25.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Conecta tu propia IA",
                                color = appColors.textPrimary,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = "Usa tu clave API de Gemini, OpenCode, OpenRouter, OpenAI, Claude y más para consumir tus propios tokens y recibir recomendaciones musicales hechas a tu medida.",
                                color = appColors.textSecondary,
                                fontSize = 12.5.sp,
                                lineHeight = 17.5.sp
                            )
                        }
                    }
                }
            }

            // Sección 1: Proveedor, Clave API, Modelo y Test Connection
            item {
                Text(
                    text = "PROVEEDOR Y CLAVE API",
                    color = appColors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.9.sp,
                    modifier = Modifier.padding(start = 6.dp, bottom = 8.dp)
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(cardBg)
                        .border(1.dp, dividerColor, RoundedCornerShape(20.dp))
                ) {
                    AiSettingRow(
                        icon = Icons.Rounded.Psychology,
                        title = "Proveedor de IA",
                        subtitle = config.provider.displayName,
                        onClick = {
                            haptics.light()
                            showProviderDialog = true
                        }
                    )

                    HorizontalDivider(color = dividerColor, thickness = 1.dp)

                    AiSettingRow(
                        icon = Icons.Rounded.Key,
                        title = "Clave API",
                        subtitle = if (config.hasApiKey) config.maskedApiKey() else "Sin configurar — toca para ingresar",
                        subtitleColor = if (config.hasApiKey) Color(0xFF10B981) else appColors.textSecondary,
                        trailingContent = {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(if (config.hasApiKey) Color(0xFF10B981) else Color(0xFFF59E0B))
                            )
                        },
                        onClick = {
                            haptics.light()
                            showApiKeyDialog = true
                        }
                    )

                    HorizontalDivider(color = dividerColor, thickness = 1.dp)

                    AiSettingRow(
                        icon = Icons.Rounded.Tune,
                        title = "Modelo",
                        subtitle = config.model,
                        onClick = {
                            haptics.light()
                            showModelDialog = true
                        }
                    )

                    if (config.provider.supportsCustomEndpoint) {
                        HorizontalDivider(color = dividerColor, thickness = 1.dp)
                        AiSettingRow(
                            icon = Icons.Rounded.Link,
                            title = "URL del Endpoint",
                            subtitle = config.effectiveEndpoint(),
                            onClick = {
                                haptics.light()
                                showEndpointDialog = true
                            }
                        )
                    }

                    HorizontalDivider(color = dividerColor, thickness = 1.dp)

                    AiSettingRow(
                        icon = Icons.Rounded.Hub,
                        title = "Probar conexión",
                        subtitle = when {
                            isTestingConnection -> "Verificando proveedor, modelo y clave API..."
                            lastTestResult != null -> lastTestResult!!.message
                            else -> "Verifica tu proveedor, modelo y clave API"
                        },
                        subtitleColor = when {
                            isTestingConnection -> aiAccent
                            lastTestResult?.success == true -> Color(0xFF10B981)
                            lastTestResult?.success == false -> Color(0xFFEF4444)
                            else -> appColors.textSecondary
                        },
                        trailingContent = {
                            when {
                                isTestingConnection -> CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.2.dp,
                                    color = aiAccent
                                )
                                lastTestResult?.success == true -> Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = Color(0xFF10B981),
                                    modifier = Modifier.size(22.dp)
                                )
                                lastTestResult?.success == false -> Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = Color(0xFFEF4444),
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        },
                        onClick = {
                            if (isTestingConnection) return@AiSettingRow
                            haptics.light()
                            if (!config.hasApiKey) {
                                showApiKeyRequiredDialog = true
                                return@AiSettingRow
                            }
                            isTestingConnection = true
                            lastTestResult = null
                            coroutineScope.launch {
                                val res = FritoAiManager.testConnection(context)
                                lastTestResult = res
                                isTestingConnection = false
                            }
                        }
                    )
                }
            }

            // Sección 2: RECOMENDACIONES CON IA (inspirado en el diseño de referencia)
            item {
                Text(
                    text = "RECOMENDACIONES CON IA",
                    color = appColors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.9.sp,
                    modifier = Modifier.padding(start = 6.dp, bottom = 8.dp)
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(cardBg)
                        .border(1.dp, dividerColor, RoundedCornerShape(20.dp))
                ) {
                    // Check principal: Usar IA para recomendaciones en Stream
                    AiToggleRow(
                        badgeColor = aiAccent,
                        icon = Icons.Rounded.AutoAwesome,
                        title = "Recomendaciones con IA",
                        subtitle = if (config.isRecommendationsActive) {
                            "Activo: aparece tu apartado personalizado con IA en Stream"
                        } else {
                            "Activa un apartado en Stream con canciones personalizadas según tus gustos"
                        },
                        checked = config.isRecommendationsActive,
                        onCheckedChange = { wantEnable ->
                            haptics.light()
                            if (wantEnable && !config.hasApiKey) {
                                showApiKeyRequiredDialog = true
                            } else {
                                val ok = FritoAiManager.setRecommendationsEnabled(context, wantEnable)
                                if (!ok) {
                                    showApiKeyRequiredDialog = true
                                } else if (wantEnable) {
                                    Toast.makeText(
                                        context,
                                        "¡Listo! Ya verás FritoMusic IA en Stream",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                    )

                    HorizontalDivider(color = dividerColor, thickness = 1.dp)

                    // Check complementario: Crear mezcla basada en tu gusto e historial
                    AiToggleRow(
                        badgeColor = Color(0xFF06B6D4),
                        icon = Icons.Rounded.Psychology,
                        title = "Crear desde tu gusto",
                        subtitle = "Usa tu historial reciente y artistas favoritos para actualizar la lista diaria",
                        checked = config.hasApiKey && config.tasteMixEnabled,
                        onCheckedChange = { wantEnable ->
                            haptics.light()
                            if (wantEnable && !config.hasApiKey) {
                                showApiKeyRequiredDialog = true
                            } else {
                                FritoAiManager.setTasteMixEnabled(context, wantEnable)
                            }
                        }
                    )
                }
            }

            // Sección 3: Consumo de tokens y privacidad
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(cardBg)
                        .border(1.dp, dividerColor, RoundedCornerShape(18.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "Tokens consumidos",
                                color = appColors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${config.totalTokensUsed} tokens registrados con tu clave",
                                color = appColors.textSecondary,
                                fontSize = 12.5.sp
                            )
                        }
                        if (config.totalTokensUsed > 0L) {
                            TextButton(onClick = {
                                FritoAiManager.resetTokenCounter(context)
                                Toast.makeText(context, "Contador reiniciado", Toast.LENGTH_SHORT).show()
                            }) {
                                Text("Reiniciar", color = aiAccent, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Text(
                        text = "Tu clave API se guarda cifrada únicamente en tu dispositivo (Android Keystore) y se comunica directo con el proveedor que elijas. Las recomendaciones se cachean 24 horas por cuenta para cuidar tus tokens.",
                        color = appColors.textSecondary.copy(alpha = 0.85f),
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                }
            }
        }
    }

    // Diálogo: Primero debes ingresar una clave API
    if (showApiKeyRequiredDialog) {
        AlertDialog(
            onDismissRequest = { showApiKeyRequiredDialog = false },
            containerColor = appColors.surface,
            shape = RoundedCornerShape(22.dp),
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = null,
                    tint = aiAccent,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text(
                    text = "Clave API requerida",
                    color = appColors.textPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Primero debes ingresar una clave API válida de tu proveedor (Gemini, OpenCode, OpenRouter, OpenAI, etc.) antes de activar las recomendaciones con IA en Stream.",
                    color = appColors.textSecondary,
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showApiKeyRequiredDialog = false
                        showApiKeyDialog = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = aiAccent)
                ) {
                    Text("Ingresar clave API", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showApiKeyRequiredDialog = false }) {
                    Text("Cancelar", color = appColors.textSecondary)
                }
            }
        )
    }

    // Diálogo selector de proveedor
    if (showProviderDialog) {
        AlertDialog(
            onDismissRequest = { showProviderDialog = false },
            containerColor = appColors.surface,
            shape = RoundedCornerShape(22.dp),
            title = {
                Text(
                    text = "Elige tu proveedor de IA",
                    color = appColors.textPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(AiProvider.entries.size) { index ->
                        val p = AiProvider.entries[index]
                        val selected = p == config.provider
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (selected) aiAccent.copy(alpha = 0.16f)
                                    else appColors.background.copy(alpha = 0.5f)
                                )
                                .clickable {
                                    FritoAiManager.setProvider(context, p)
                                    lastTestResult = null
                                    showProviderDialog = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = p.displayName,
                                    color = appColors.textPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = p.description,
                                    color = appColors.textSecondary,
                                    fontSize = 11.5.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = aiAccent,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showProviderDialog = false }) {
                    Text("Cerrar", color = appColors.textSecondary)
                }
            }
        )
    }

    // Diálogo de ingreso de Clave API
    if (showApiKeyDialog) {
        var keyDraft by remember(config.apiKey) { mutableStateOf(config.apiKey) }
        var showKeyPlain by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showApiKeyDialog = false },
            containerColor = appColors.surface,
            shape = RoundedCornerShape(22.dp),
            title = {
                Text(
                    text = "Clave API (${config.provider.displayName})",
                    color = appColors.textPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = config.provider.description,
                        color = appColors.textSecondary,
                        fontSize = 12.5.sp
                    )
                    OutlinedTextField(
                        value = keyDraft,
                        onValueChange = { keyDraft = it },
                        placeholder = { Text("Pega tu clave API aquí...") },
                        singleLine = true,
                        visualTransformation = if (showKeyPlain) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showKeyPlain = !showKeyPlain }) {
                                Icon(
                                    imageVector = if (showKeyPlain) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = "Mostrar u ocultar",
                                    tint = appColors.textSecondary
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(onClick = {
                            val pasted = clipboard.getText()?.text.orEmpty().trim()
                            if (pasted.isNotBlank()) keyDraft = pasted
                        }) {
                            Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp), tint = aiAccent)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Pegar", color = aiAccent, fontWeight = FontWeight.Bold)
                        }
                        if (keyDraft.isNotBlank()) {
                            TextButton(onClick = { keyDraft = "" }) {
                                Text("Borrar", color = Color(0xFFEF4444))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        FritoAiManager.setApiKey(context, keyDraft)
                        lastTestResult = null
                        showApiKeyDialog = false
                        Toast.makeText(
                            context,
                            if (keyDraft.trim().isNotBlank()) "Clave API guardada de forma cifrada" else "Clave API eliminada",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = aiAccent)
                ) {
                    Text("Guardar", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showApiKeyDialog = false }) {
                    Text("Cancelar", color = appColors.textSecondary)
                }
            }
        )
    }

    // Diálogo de selección/edición de Modelo
    if (showModelDialog) {
        var modelDraft by remember(config.model) { mutableStateOf(config.model) }

        AlertDialog(
            onDismissRequest = { showModelDialog = false },
            containerColor = appColors.surface,
            shape = RoundedCornerShape(22.dp),
            title = {
                Text(
                    text = "Modelo (${config.provider.displayName})",
                    color = appColors.textPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = modelDraft,
                        onValueChange = { modelDraft = it },
                        placeholder = { Text(config.provider.defaultModel) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (config.provider.suggestedModels.isNotEmpty()) {
                        Text(
                            text = "Sugeridos:",
                            color = appColors.textSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            config.provider.suggestedModels.forEach { suggested ->
                                val isSel = modelDraft.trim() == suggested
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isSel) aiAccent.copy(alpha = 0.22f) else appColors.background)
                                        .border(
                                            1.dp,
                                            if (isSel) aiAccent else dividerColor,
                                            RoundedCornerShape(10.dp)
                                        )
                                        .clickable { modelDraft = suggested }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = suggested,
                                        color = if (isSel) aiAccent else appColors.textPrimary,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        FritoAiManager.setModel(context, modelDraft)
                        lastTestResult = null
                        showModelDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = aiAccent)
                ) {
                    Text("Aplicar", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showModelDialog = false }) {
                    Text("Cancelar", color = appColors.textSecondary)
                }
            }
        )
    }

    // Diálogo de Endpoint personalizado
    if (showEndpointDialog) {
        var endpointDraft by remember(config.customEndpoint, config.provider) {
            mutableStateOf(config.effectiveEndpoint())
        }

        AlertDialog(
            onDismissRequest = { showEndpointDialog = false },
            containerColor = appColors.surface,
            shape = RoundedCornerShape(22.dp),
            title = {
                Text(
                    text = "URL del Endpoint",
                    color = appColors.textPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Endpoint compatible con Chat Completions (ej. https://.../v1/chat/completions).",
                        color = appColors.textSecondary,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = endpointDraft,
                        onValueChange = { endpointDraft = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        FritoAiManager.setCustomEndpoint(context, endpointDraft)
                        lastTestResult = null
                        showEndpointDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = aiAccent)
                ) {
                    Text("Guardar", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEndpointDialog = false }) {
                    Text("Cancelar", color = appColors.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun AiSettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    subtitleColor: Color? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    val appColors = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = appColors.textSecondary,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = appColors.textPrimary,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = subtitleColor ?: appColors.textSecondary,
                fontSize = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        trailingContent?.invoke()
    }
}

@Composable
private fun AiToggleRow(
    badgeColor: Color,
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val appColors = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(badgeColor.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = badgeColor,
                modifier = Modifier.size(21.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = appColors.textPrimary,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = appColors.textSecondary,
                fontSize = 12.5.sp,
                lineHeight = 17.sp
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = textColorForBackground(badgeColor),
                checkedTrackColor = badgeColor
            )
        )
    }
}
