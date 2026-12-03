package com.frito.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.frito.music.data.repository.YouTubeAccountProfile

/**
 * Selector flotante multi-cuenta "Cambiar cuenta" (estilo cristal oscuro de la captura):
 * - Lista todas las cuentas guardadas con avatar, nombre, @handle y check ✓ en la cuenta activa.
 * - Permite cambiar de cuenta con un toque sin mezclar historial, favoritos ni suscripciones.
 * - "+ Agregar cuenta" inicia sesión con otra cuenta manteniendo las existentes.
 * - "✕ Administrar cuentas" permite cerrar sesión / quitar cualquier cuenta individualmente.
 * - "⚙ Ajustes" lleva directo a la pestaña Más / Ajustes.
 */
@Composable
fun YouTubeAccountSwitcherDialog(
    accounts: List<YouTubeAccountProfile>,
    activeAccountId: String?,
    fallbackName: String,
    fallbackEmail: String,
    fallbackHandle: String,
    fallbackAvatar: String,
    onDismiss: () -> Unit,
    onSwitchAccount: (String) -> Unit,
    onAddAccount: () -> Unit,
    onRemoveAccount: (String) -> Unit,
    onOpenSettings: () -> Unit
) {
    var isManagingAccounts by remember { mutableStateOf(false) }

    val activeAccount = remember(accounts, activeAccountId) {
        accounts.firstOrNull { it.id == activeAccountId } ?: accounts.firstOrNull()
    }
    val headerSub = remember(activeAccount, fallbackHandle, fallbackEmail) {
        val handle = activeAccount?.handle?.takeIf { it.isNotBlank() } ?: fallbackHandle
        val email = activeAccount?.email?.takeIf { it.isNotBlank() } ?: fallbackEmail
        handle.ifBlank { email }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 48.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 400.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xF5141418),
                                Color(0xF21B1A20),
                                Color(0xF5121216)
                            )
                        )
                    )
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(28.dp)
                    )
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                        onClick = {} // Absorbe clics internos
                    )
                    .padding(horizontal = 20.dp, vertical = 20.dp)
            ) {
                // Encabezado "Cambiar cuenta" + @handle activo
                Text(
                    text = if (isManagingAccounts) "Administrar cuentas" else "Cambiar cuenta",
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.3).sp
                )
                if (headerSub.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (isManagingAccounts) "Toca el botón rojo para cerrar sesión en una cuenta" else headerSub,
                        color = Color.White.copy(alpha = 0.56f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Lista de cuentas guardadas
                val displayAccounts = if (accounts.isNotEmpty()) {
                    accounts
                } else {
                    listOf(
                        YouTubeAccountProfile(
                            id = activeAccountId ?: "active",
                            name = fallbackName.ifBlank { "Usuario conectado" },
                            email = fallbackEmail,
                            handle = fallbackHandle,
                            avatarUrl = fallbackAvatar,
                            cookie = "",
                            visitorData = "",
                            dataSyncId = ""
                        )
                    )
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 240.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(displayAccounts, key = { it.id }) { profile ->
                        val isActive = profile.id == activeAccountId || (activeAccountId == null && profile == displayAccounts.first())
                        val subText = profile.handle.ifBlank { profile.email }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (isActive && !isManagingAccounts) Color.White.copy(alpha = 0.08f)
                                    else Color.Transparent
                                )
                                .clickable {
                                    if (!isManagingAccounts) {
                                        if (!isActive) {
                                            onSwitchAccount(profile.id)
                                        }
                                        onDismiss()
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Avatar circular
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF1DB954)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (profile.avatarUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = profile.avatarUrl,
                                        contentDescription = profile.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.AccountCircle,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = profile.name.ifBlank { "Cuenta de Streaming" },
                                    color = Color.White,
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (subText.isNotBlank()) {
                                    Text(
                                        text = subText,
                                        color = Color.White.copy(alpha = 0.60f),
                                        fontSize = 12.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (isManagingAccounts) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color(0xFFE53935).copy(alpha = 0.22f))
                                        .border(1.dp, Color(0xFFE53935).copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                                        .clickable {
                                            onRemoveAccount(profile.id)
                                            if (displayAccounts.size <= 1) {
                                                onDismiss()
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.Logout,
                                            contentDescription = "Cerrar sesión",
                                            tint = Color(0xFFFF6B6B),
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = "Salir",
                                            color = Color(0xFFFF6B6B),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            } else if (isActive) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Cuenta activa",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
                Spacer(modifier = Modifier.height(8.dp))

                // 1. + Agregar cuenta
                AccountSwitcherActionRow(
                    icon = Icons.Rounded.Add,
                    label = "Agregar cuenta",
                    onClick = {
                        onDismiss()
                        onAddAccount()
                    }
                )

                // 2. ✕ Administrar cuentas (alterna botones de salida por cuenta)
                AccountSwitcherActionRow(
                    icon = if (isManagingAccounts) Icons.Rounded.Check else Icons.Rounded.Close,
                    label = if (isManagingAccounts) "Listo" else "Administrar cuentas",
                    onClick = {
                        isManagingAccounts = !isManagingAccounts
                    }
                )

                // 3. ⚙ Ajustes
                AccountSwitcherActionRow(
                    icon = Icons.Rounded.Settings,
                    label = "Ajustes",
                    onClick = {
                        onDismiss()
                        onOpenSettings()
                    }
                )
            }
        }
    }
}

@Composable
private fun AccountSwitcherActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = Color.White.copy(alpha = 0.90f),
            modifier = Modifier.size(24.dp)
        )
        Text(
            text = label,
            color = Color.White,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/**
 * Alias de compatibilidad en caso de invocaciones simples anteriores.
 */
@Composable
fun YouTubeLogoutModal(
    accountName: String,
    accountEmail: String,
    accountAvatar: String = "",
    onDismiss: () -> Unit,
    onLogout: () -> Unit
) {
    YouTubeAccountSwitcherDialog(
        accounts = emptyList(),
        activeAccountId = null,
        fallbackName = accountName,
        fallbackEmail = accountEmail,
        fallbackHandle = "",
        fallbackAvatar = accountAvatar,
        onDismiss = onDismiss,
        onSwitchAccount = {},
        onAddAccount = {},
        onRemoveAccount = { onLogout() },
        onOpenSettings = {}
    )
}
