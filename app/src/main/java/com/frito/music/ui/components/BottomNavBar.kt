package com.frito.music.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.frito.music.ui.theme.AppAnimations
import com.frito.music.ui.theme.FritoThemeEngine
import com.frito.music.ui.theme.Glassmorphism
import com.frito.music.ui.theme.LocalAppColors
import com.frito.music.ui.theme.LocalCustomThemeSpec
import com.frito.music.ui.theme.PixelSteppedShape
import com.frito.music.ui.theme.frutigerAeroSurface
import com.frito.music.ui.theme.glowShadow
import com.frito.music.ui.theme.liquidGlassSurface
import com.frito.music.ui.theme.rememberAppHaptics
import com.frito.music.ui.theme.vaporSynthSurface
import com.frito.music.ui.theme.win95Bevel
import java.util.Locale

data class BottomNavItem(
    val id: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val DefaultNavItems = listOf(
    BottomNavItem("inicio", "Inicio", Icons.Rounded.Home, Icons.Outlined.Home),
    BottomNavItem("biblioteca", "Biblioteca", Icons.Rounded.LibraryMusic, Icons.Outlined.LibraryMusic),
    BottomNavItem("stream", "Stream", Icons.Rounded.PlayCircle, Icons.Outlined.PlayCircle),
    BottomNavItem("buscar", "Buscar", Icons.Rounded.Search, Icons.Outlined.Search),
    BottomNavItem("mas", "Más", Icons.Rounded.GridView, Icons.Outlined.GridView)
)

/**
 * Barra de navegación estructural adaptable al Motor de Temas v2:
 * - GLASS / ELASTIC_PILL: cápsula flotante glassmorphism original con resorte bifásico.
 * - PIXEL_BOX (Pixel Art 16-Bit): dock RPG inferior con caja luminosa pixelada y bordes nítidos.
 * - NEON_SLASH (Cyberpunk HUD): dock angular oscuro con corte diagonal neón magenta sobre la pestaña activa.
 * - UNDERLINE: barra limpia minimalista con línea inferior luminosa.
 */
@Composable
fun BottomNavBar(
    currentTab: String,
    onTabSelected: (String) -> Unit,
    hasUpdateBadge: Boolean = false,
    modifier: Modifier = Modifier
) {
    val appColors = LocalAppColors.current
    val customSpec = LocalCustomThemeSpec.current
    val haptics = rememberAppHaptics()
    val isDark = appColors.isDark

    val navItems = remember { DefaultNavItems }
    val selectedIndex = navItems.indexOfFirst { it.id == currentTab }.coerceAtLeast(0)

    // Modo 1: Pixel Art 16-Bit Dock RPG
    if (customSpec.enabled && customSpec.navBarIndicator == "PIXEL_BOX") {
        val secondaryGold = remember(customSpec.accentSecondaryHex) {
            FritoThemeEngine.parseHexColor(customSpec.accentSecondaryHex, Color(0xFFFFD166))
        }
        val boxShape = remember { PixelSteppedShape(stepPx = 5f) }
        Row(
            modifier = modifier
                .fillMaxWidth()
                .background(appColors.surface)
                .drawBehind {
                    drawLine(
                        color = appColors.accent.copy(alpha = 0.7f),
                        start = Offset(0f, 0f),
                        end = Offset(size.width, 0f),
                        strokeWidth = 2.5.dp.toPx()
                    )
                }
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            navItems.forEachIndexed { index, item ->
                val isSelected = selectedIndex == index
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                        .padding(horizontal = 2.dp)
                        .then(
                            if (isSelected) {
                                Modifier
                                    .clip(boxShape)
                                    .background(appColors.accent.copy(alpha = 0.22f))
                                    .border(2.dp, appColors.accent, boxShape)
                            } else Modifier
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (!isSelected) {
                                haptics.light()
                                onTabSelected(item.id)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                contentDescription = item.label,
                                tint = if (isSelected) appColors.accent else appColors.textSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                            if (item.id == "mas" && hasUpdateBadge) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 4.dp, y = (-2).dp)
                                        .size(7.dp)
                                        .background(secondaryGold)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (item.id == "biblioteca") "Biblio" else item.label,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isSelected) secondaryGold else appColors.textSecondary,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        return
    }

    // Modo 2: Cyberpunk HUD Dock con Slash Diagonal Neón Magenta (fiel al mockup Cyberpunk)
    if (customSpec.enabled && customSpec.navBarIndicator == "NEON_SLASH") {
        val highlightNeon = remember(customSpec.highlightColorHex) {
            FritoThemeEngine.parseHexColor(customSpec.highlightColorHex, Color(0xFFFF0055))
        }
        BoxWithConstraints(
            modifier = modifier
                .fillMaxWidth()
                .height(66.dp)
                .background(Color(0xF5080B14))
                .drawBehind {
                    drawLine(
                        color = appColors.accent.copy(alpha = 0.78f),
                        start = Offset(0f, 0f),
                        end = Offset(size.width, 0f),
                        strokeWidth = 1.6.dp.toPx()
                    )
                }
        ) {
            val slotW = maxWidth / navItems.size
            val animOffset by animateDpAsState(
                targetValue = slotW * selectedIndex,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
                label = "cyberSlashX"
            )
            // Indicador trapezoidal / slash diagonal neón detrás de la pestaña activa
            Canvas(
                modifier = Modifier
                    .offset(x = animOffset)
                    .width(slotW)
                    .fillMaxHeight()
            ) {
                val slant = 12.dp.toPx()
                val slashPath = Path().apply {
                    moveTo(slant, 0f)
                    lineTo(size.width, 0f)
                    lineTo(size.width - slant, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(path = slashPath, color = highlightNeon.copy(alpha = 0.18f))
                // Línea superior magenta intensa + borde derecho inclinado brillante
                drawLine(
                    color = highlightNeon,
                    start = Offset(slant, 1.5.dp.toPx()),
                    end = Offset(size.width, 1.5.dp.toPx()),
                    strokeWidth = 3.dp.toPx()
                )
                drawLine(
                    color = highlightNeon,
                    start = Offset(size.width, 0f),
                    end = Offset(size.width - slant, size.height),
                    strokeWidth = 2.dp.toPx()
                )
            }

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                navItems.forEachIndexed { index, item ->
                    val isSelected = selectedIndex == index
                    val labelText = (if (item.id == "biblioteca") "BIBLIO" else item.label).uppercase(Locale.ROOT)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                if (!isSelected) {
                                    haptics.light()
                                    onTabSelected(item.id)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = item.label,
                                    tint = if (isSelected) highlightNeon else appColors.textSecondary,
                                    modifier = Modifier.size(23.dp)
                                )
                                if (item.id == "mas" && hasUpdateBadge) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .offset(x = 4.dp, y = (-2).dp)
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(appColors.accent)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = labelText,
                                fontSize = 9.5.sp,
                                letterSpacing = 0.8.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) Color.White else appColors.textSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
        return
    }

    // Modo 3: Walkman 80s Hardware Push-Buttons con LED Ámbar
    if (customSpec.enabled && customSpec.navBarIndicator == "HARDWARE_LED") {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .background(Color(0xFF13110F))
                .drawBehind {
                    drawLine(
                        color = Color.White.copy(alpha = 0.16f),
                        start = Offset(0f, 0f),
                        end = Offset(size.width, 0f),
                        strokeWidth = 1.2.dp.toPx()
                    )
                }
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            navItems.forEachIndexed { index, item ->
                val isSelected = selectedIndex == index
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                if (isSelected) listOf(Color(0xFF2B2723), Color(0xFF1D1A17))
                                else listOf(Color(0xFF3A3530), Color(0xFF23201D))
                            )
                        )
                        .border(
                            width = if (isSelected) 1.4.dp else 1.dp,
                            color = if (isSelected) appColors.accent.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (!isSelected) {
                                haptics.light()
                                onTabSelected(item.id)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .width(18.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (isSelected) appColors.accent else Color.White.copy(alpha = 0.16f))
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Icon(
                            imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                            contentDescription = item.label,
                            tint = if (isSelected) appColors.accent else appColors.textSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            text = (if (item.id == "biblioteca") "BIBLIO" else item.label).uppercase(Locale.ROOT),
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isSelected) appColors.accent else appColors.textSecondary,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        return
    }

    // Modo 4: Vaporwave 98 / Windows 95 Taskbar clásica con botones 3D biselados
    if (customSpec.enabled && customSpec.navBarIndicator == "WIN95_TASKBAR") {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .win95Bevel(pressed = false, fillColor = Color(0xFFC0C0C0))
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            navItems.forEachIndexed { index, item ->
                val isSelected = selectedIndex == index
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .win95Bevel(
                            pressed = isSelected,
                            fillColor = if (isSelected) Color(0xFFDFDFDF) else Color(0xFFC0C0C0)
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (!isSelected) {
                                haptics.light()
                                onTabSelected(item.id)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                            contentDescription = item.label,
                            tint = if (isSelected) Color(0xFF000080) else Color(0xFF202020),
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (item.id == "biblioteca") "Biblio" else item.label,
                            fontSize = 9.5.sp,
                            fontWeight = if (isSelected) FontWeight.Black else FontWeight.SemiBold,
                            color = if (isSelected) Color(0xFF000080) else Color.Black,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        return
    }

    // Modo 5: Liquid Glass Floating Crystal Dock (refracción + brillo especular + cápsula de cristal)
    if (customSpec.enabled && customSpec.navBarIndicator == "LIQUID_GLASS_PILL") {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            val dockShape = RoundedCornerShape(34.dp)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp)
                    .liquidGlassSurface(shape = dockShape, tintColor = appColors.accent, isHighlighted = false)
            ) {
                val slotWidth = maxWidth / navItems.size
                val animLeft by animateDpAsState(
                    targetValue = slotWidth * selectedIndex + 6.dp,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                    label = "liquidPillX"
                )
                // Cápsula refractiva brillante detrás de la pestaña activa
                Box(
                    modifier = Modifier
                        .offset(x = animLeft)
                        .width((slotWidth - 12.dp).coerceAtLeast(36.dp))
                        .fillMaxHeight()
                        .padding(vertical = 7.dp)
                        .liquidGlassSurface(shape = RoundedCornerShape(26.dp), tintColor = appColors.accent, isHighlighted = true)
                )
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    navItems.forEachIndexed { index, item ->
                        val isSelected = selectedIndex == index
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    if (!isSelected) {
                                        haptics.light()
                                        onTabSelected(item.id)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = item.label,
                                    tint = if (isSelected) appColors.accent else Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.size(23.dp)
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = item.label,
                                    fontSize = 9.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) Color.White else Color.White.copy(alpha = 0.68f),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
        return
    }

    // Modo 5B: Vaporwave Sunset Floating Neon Pill Dock (borde cian→fucsia + cápsula neón brillante)
    if (customSpec.enabled && customSpec.navBarIndicator == "VAPOR_NEON_PILL") {
        val cyanNeon = remember(customSpec.accentSecondaryHex) {
            FritoThemeEngine.parseHexColor(customSpec.accentSecondaryHex, Color(0xFF00F0FF))
        }
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            val dockShape = RoundedCornerShape(34.dp)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp)
                    .glowShadow(
                        color = cyanNeon,
                        alpha = 0.28f,
                        blurRadius = 18.dp,
                        offsetY = 4.dp,
                        shape = dockShape
                    )
                    .vaporSynthSurface(
                        shape = dockShape,
                        pinkAccent = appColors.accent,
                        cyanAccent = cyanNeon,
                        isHighlighted = false
                    )
            ) {
                val slotWidth = maxWidth / navItems.size
                val animLeft by animateDpAsState(
                    targetValue = slotWidth * selectedIndex + 6.dp,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                    label = "vaporPillX"
                )
                Box(
                    modifier = Modifier
                        .offset(x = animLeft)
                        .width((slotWidth - 12.dp).coerceAtLeast(36.dp))
                        .fillMaxHeight()
                        .padding(vertical = 7.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .background(
                            androidx.compose.ui.graphics.Brush.horizontalGradient(
                                listOf(appColors.accent.copy(alpha = 0.42f), Color(0xFF7C3AED).copy(alpha = 0.36f))
                            )
                        )
                        .border(
                            width = 1.4.dp,
                            brush = androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(appColors.accent, cyanNeon)),
                            shape = RoundedCornerShape(26.dp)
                        )
                )
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    navItems.forEachIndexed { index, item ->
                        val isSelected = selectedIndex == index
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    if (!isSelected) {
                                        haptics.light()
                                        onTabSelected(item.id)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label,
                                        tint = if (isSelected) appColors.accent else Color(0xFFE4C6F2),
                                        modifier = Modifier.size(23.dp)
                                    )
                                    if (item.id == "mas" && hasUpdateBadge) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .offset(x = 4.dp, y = (-2).dp)
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(cyanNeon)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = if (item.id == "biblioteca") "Biblio" else item.label,
                                    fontSize = 9.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) Color.White else Color(0xFFDAB6EC),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
        return
    }

    // Modo 5C: Frutiger Aero Glossy Aqua Dock (cristal convexo + burbuja 3D Aqua azul cielo activa)
    if (customSpec.enabled && customSpec.navBarIndicator == "FRUTIGER_AQUA_DOCK") {
        val emeraldGreen = remember(customSpec.accentSecondaryHex) {
            FritoThemeEngine.parseHexColor(customSpec.accentSecondaryHex, Color(0xFF28C74A))
        }
        val frutigerTabTints = remember {
            listOf(
                Color(0xFF0088E8), // Inicio (cielo)
                Color(0xFFE11D74), // Biblioteca (fresa brillante)
                Color(0xFFF59E0B), // Stream (ámbar sol)
                Color(0xFF7C3AED), // Buscar (amatista)
                Color(0xFF059669)  // Más (esmeralda)
            )
        }
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            val dockShape = RoundedCornerShape(34.dp)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .glowShadow(
                        color = Color(0xFF044A6E),
                        alpha = 0.25f,
                        blurRadius = 20.dp,
                        offsetY = 6.dp,
                        shape = dockShape
                    )
                    .frutigerAeroSurface(
                        shape = dockShape,
                        accentBlue = appColors.accent,
                        accentGreen = emeraldGreen,
                        isHighlighted = false
                    )
            ) {
                val slotWidth = maxWidth / navItems.size
                val animLeft by animateDpAsState(
                    targetValue = slotWidth * selectedIndex + 5.dp,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                    label = "frutigerOrbX"
                )
                // Burbuja activa Aqua Gel azul cielo brillante con cúpula especular
                Box(
                    modifier = Modifier
                        .offset(x = animLeft)
                        .width((slotWidth - 10.dp).coerceAtLeast(42.dp))
                        .fillMaxHeight()
                        .padding(vertical = 5.dp)
                        .frutigerAeroSurface(
                            shape = RoundedCornerShape(28.dp),
                            accentBlue = Color(0xFF00A2F0),
                            accentGreen = Color(0xFF007AD4),
                            glossyTint = true
                        )
                )
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    navItems.forEachIndexed { index, item ->
                        val isSelected = selectedIndex == index
                        val tabTint = frutigerTabTints.getOrElse(index) { appColors.accent }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    if (!isSelected) {
                                        haptics.light()
                                        onTabSelected(item.id)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label,
                                        tint = if (isSelected) Color.White else tabTint,
                                        modifier = Modifier.size(23.dp)
                                    )
                                    if (item.id == "mas" && hasUpdateBadge) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .offset(x = 4.dp, y = (-2).dp)
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFF00E5FF))
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = if (item.id == "biblioteca") "Biblio" else item.label,
                                    fontSize = 9.5.sp,
                                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    color = if (isSelected) Color.White else Color(0xFF083954),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
        return
    }

    // Modo 6: Barra clásica/dock con línea luminosa (UNDERLINE o BOTTOM_DOCK estándar)
    val isDocked = customSpec.enabled && customSpec.navBarPosition == "BOTTOM_DOCK"
    val lastSelectedIndex = remember { mutableIntStateOf(selectedIndex) }
    val movingForwardState = remember { mutableStateOf(true) }
    val movingForward = if (selectedIndex != lastSelectedIndex.intValue) {
        (selectedIndex > lastSelectedIndex.intValue).also { direction ->
            movingForwardState.value = direction
            lastSelectedIndex.intValue = selectedIndex
        }
    } else {
        movingForwardState.value
    }

    val barShape = if (isDocked) RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp) else RoundedCornerShape(32.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (isDocked) 0.dp else 18.dp,
                vertical = if (isDocked) 0.dp else 8.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .then(
                    if (!isDocked) {
                        Modifier.glowShadow(
                            color = Color.Black,
                            alpha = if (isDark) 0.50f else 0.16f,
                            blurRadius = 24.dp,
                            offsetY = 8.dp,
                            shape = barShape
                        )
                    } else Modifier
                )
                .clip(barShape)
                .background(
                    if (customSpec.enabled) {
                        appColors.surface.copy(alpha = 0.95f)
                    } else {
                        Glassmorphism.glassSurfaceColor(isDark)
                    }
                )
                .border(
                    width = 1.2.dp,
                    color = Glassmorphism.glassBorderColor(isDark),
                    shape = barShape
                )
        ) {
            val totalWidth = maxWidth
            val slotWidth = totalWidth / navItems.size
            val capsulePadding = 5.dp

            val targetLeft = slotWidth * selectedIndex + capsulePadding
            val targetRight = slotWidth * (selectedIndex + 1) - capsulePadding

            val leadSpring = spring<androidx.compose.ui.unit.Dp>(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            )
            val trailSpring = spring<androidx.compose.ui.unit.Dp>(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessLow
            )

            val animLeft by animateDpAsState(
                targetValue = targetLeft,
                animationSpec = if (movingForward) trailSpring else leadSpring,
                label = "indicatorLeft"
            )
            val animRight by animateDpAsState(
                targetValue = targetRight,
                animationSpec = if (movingForward) leadSpring else trailSpring,
                label = "indicatorRight"
            )

            val indicatorWidth = (animRight - animLeft).coerceAtLeast(slotWidth * 0.7f)

            if (customSpec.enabled && customSpec.navBarIndicator == "UNDERLINE") {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .offset(x = animLeft + 10.dp)
                        .width((indicatorWidth - 20.dp).coerceAtLeast(16.dp))
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(appColors.accent)
                )
            } else {
                Box(
                    modifier = Modifier
                        .offset(x = animLeft)
                        .width(indicatorWidth)
                        .fillMaxHeight()
                        .padding(vertical = 7.dp)
                        .glowShadow(
                            color = appColors.accent,
                            alpha = if (isDark) 0.28f else 0.18f,
                            blurRadius = 14.dp,
                            shape = RoundedCornerShape(25.dp)
                        )
                        .clip(RoundedCornerShape(25.dp))
                        .background(appColors.accent.copy(alpha = if (isDark) 0.16f else 0.12f))
                        .border(
                            width = 1.dp,
                            color = appColors.accent.copy(alpha = 0.40f),
                            shape = RoundedCornerShape(25.dp)
                        )
                )
            }

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                navItems.forEachIndexed { index, item ->
                    val isSelected = selectedIndex == index
                    val interactionSource = remember { MutableInteractionSource() }

                    val iconScale by animateFloatAsState(
                        targetValue = if (isSelected) 1.15f else 1.0f,
                        animationSpec = AppAnimations.elasticSpring,
                        label = "scale_${item.id}"
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(
                                interactionSource = interactionSource,
                                indication = null
                            ) {
                                if (!isSelected) {
                                    haptics.light()
                                    onTabSelected(item.id)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = item.label,
                                    tint = if (isSelected) appColors.accent else appColors.textSecondary,
                                    modifier = Modifier
                                        .size(24.dp)
                                        .scale(iconScale)
                                )
                                if (item.id == "mas" && hasUpdateBadge) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .offset(x = 4.dp, y = (-2).dp)
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF00E5FF))
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = item.label,
                                fontSize = 10.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) appColors.accent else appColors.textSecondary.copy(alpha = 0.85f),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Riel lateral vertical opcional cuando un tema elige `navBarPosition = "LEFT_RAIL"`.
 */
@Composable
fun SideNavRail(
    currentTab: String,
    onTabSelected: (String) -> Unit,
    hasUpdateBadge: Boolean = false,
    modifier: Modifier = Modifier
) {
    val appColors = LocalAppColors.current
    val customSpec = LocalCustomThemeSpec.current
    val haptics = rememberAppHaptics()
    val items = remember { DefaultNavItems }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(68.dp)
            .then(
                when {
                    customSpec.isLiquidGlass -> Modifier.liquidGlassSurface(shape = RoundedCornerShape(0.dp), tintColor = appColors.accent, isHighlighted = false)
                    customSpec.isVaporSunset -> Modifier.vaporSynthSurface(shape = RoundedCornerShape(0.dp), pinkAccent = appColors.accent, isHighlighted = false)
                    customSpec.isFrutigerAero -> Modifier.frutigerAeroSurface(shape = RoundedCornerShape(0.dp), accentBlue = appColors.accent, isHighlighted = false)
                    else -> Modifier.background(appColors.surface.copy(alpha = 0.94f))
                }
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
    ) {
        items.forEach { item ->
            val isSelected = item.id == currentTab
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(
                        if (customSpec.isPixelArt) PixelSteppedShape(5f)
                        else RoundedCornerShape(16.dp)
                    )
                    .background(if (isSelected) appColors.accent.copy(alpha = 0.2f) else Color.Transparent)
                    .then(
                        if (isSelected) Modifier.border(
                            width = 1.4.dp,
                            color = appColors.accent,
                            shape = if (customSpec.isPixelArt) PixelSteppedShape(5f) else RoundedCornerShape(16.dp)
                        ) else Modifier
                    )
                    .clickable {
                        if (!isSelected) {
                            haptics.light()
                            onTabSelected(item.id)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                        contentDescription = item.label,
                        tint = if (isSelected) appColors.accent else appColors.textSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                    if (item.id == "mas" && hasUpdateBadge) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 4.dp, y = (-2).dp)
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF00E5FF))
                        )
                    }
                }
            }
        }
    }
}
