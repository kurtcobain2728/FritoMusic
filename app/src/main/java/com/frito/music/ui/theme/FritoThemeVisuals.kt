package com.frito.music.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Forma escalonada 16-bit (esquinas mordidas en pixel, sin curvas suaves).
 */
fun PixelSteppedShape(stepPx: Float = 8f): Shape = GenericShape { size, _ ->
    val s = stepPx.coerceAtMost(minOf(size.width, size.height) / 4f)
    moveTo(s, 0f)
    lineTo(size.width - s, 0f)
    lineTo(size.width - s, s)
    lineTo(size.width, s)
    lineTo(size.width, size.height - s)
    lineTo(size.width - s, size.height - s)
    lineTo(size.width - s, size.height)
    lineTo(s, size.height)
    lineTo(s, size.height - s)
    lineTo(0f, size.height - s)
    lineTo(0f, s)
    lineTo(s, s)
    close()
}

/**
 * Forma poligonal Cyberpunk con cortes diagonales a 45° (esquinas biseladas HUD).
 */
fun ChamferCutShape(cutPx: Float = 26f, asymmetric: Boolean = false): Shape = GenericShape { size, _ ->
    val c = cutPx.coerceAtMost(minOf(size.width, size.height) / 3f)
    if (asymmetric) {
        val cSmall = c * 0.35f
        moveTo(cSmall, 0f)
        lineTo(size.width - c, 0f)
        lineTo(size.width, c)
        lineTo(size.width, size.height - cSmall)
        lineTo(size.width - cSmall, size.height)
        lineTo(c, size.height)
        lineTo(0f, size.height - c)
        lineTo(0f, cSmall)
        close()
    } else {
        moveTo(c, 0f)
        lineTo(size.width - c, 0f)
        lineTo(size.width, c)
        lineTo(size.width, size.height - c)
        lineTo(size.width - c, size.height)
        lineTo(c, size.height)
        lineTo(0f, size.height - c)
        lineTo(0f, c)
        close()
    }
}

/**
 * Forma hexagonal regular orientada verticalmente (para botón Play/Pause Cyberpunk).
 */
val CyberHexagonShape: Shape = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    val cx = w / 2f
    moveTo(cx, 0f)
    lineTo(w * 0.94f, h * 0.25f)
    lineTo(w * 0.94f, h * 0.75f)
    lineTo(cx, h)
    lineTo(w * 0.06f, h * 0.75f)
    lineTo(w * 0.06f, h * 0.25f)
    close()
}

/**
 * Modificador ultra-cristalino estilo Liquid Glass (iOS 26 / vidrio líquido refractario):
 * - Fondo translúcido multi-capa con degradado vítreo diagonal.
 * - Brillo especular superior suave (simulando refracción de luz sobre cristal curvo).
 * - Borde prismático nítido (blanco especular arriba-izquierda → hielo azul → champagne abajo-derecha).
 */
fun Modifier.liquidGlassSurface(
    shape: Shape = RoundedCornerShape(24.dp),
    tintColor: Color = Color(0xFFE5C17B),
    isHighlighted: Boolean = false
): Modifier = this
    .clip(shape)
    .background(
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = if (isHighlighted) 0.26f else 0.17f),
                tintColor.copy(alpha = if (isHighlighted) 0.14f else 0.06f),
                Color(0xFF9AD8FF).copy(alpha = 0.07f),
                Color.White.copy(alpha = if (isHighlighted) 0.18f else 0.11f)
            )
        )
    )
    .drawWithContent {
        drawContent()
        // Reflejo especular líquido en el tercio superior del cristal
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (isHighlighted) 0.24f else 0.14f),
                0.38f to Color.White.copy(alpha = 0.02f),
                0.42f to Color.Transparent
            ),
            size = Size(size.width, size.height * 0.45f)
        )
    }
    .border(
        width = if (isHighlighted) 1.5.dp else 1.15.dp,
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = if (isHighlighted) 0.80f else 0.62f),
                Color(0xFF9AD8FF).copy(alpha = 0.30f),
                Color.White.copy(alpha = 0.14f),
                tintColor.copy(alpha = if (isHighlighted) 0.65f else 0.42f)
            )
        ),
        shape = shape
    )

/**
 * Modificador de bisel 3D auténtico de Windows 95 / 98 (saliente o hundido al presionar).
 */
fun Modifier.win95Bevel(
    pressed: Boolean = false,
    fillColor: Color = Color(0xFFC0C0C0)
): Modifier = this.drawBehind {
    val w = size.width
    val h = size.height
    val b = 2.dp.toPx()
    drawRect(color = fillColor, topLeft = Offset.Zero, size = Size(w, h))
    val topLeftOuter = if (pressed) Color(0xFF404040) else Color(0xFFFFFFFF)
    val topLeftInner = if (pressed) Color(0xFF808080) else Color(0xFFDFDFDF)
    val botRightOuter = if (pressed) Color(0xFFFFFFFF) else Color(0xFF3A3A3A)
    val botRightInner = if (pressed) Color(0xFFDFDFDF) else Color(0xFF808080)

    // Borde exterior
    drawRect(color = topLeftOuter, topLeft = Offset.Zero, size = Size(w, b))
    drawRect(color = topLeftOuter, topLeft = Offset.Zero, size = Size(b, h))
    drawRect(color = botRightOuter, topLeft = Offset(0f, h - b), size = Size(w, b))
    drawRect(color = botRightOuter, topLeft = Offset(w - b, 0f), size = Size(b, h))
    // Borde interior
    drawRect(color = topLeftInner, topLeft = Offset(b, b), size = Size(w - b * 2, b * 0.7f))
    drawRect(color = topLeftInner, topLeft = Offset(b, b), size = Size(b * 0.7f, h - b * 2))
    drawRect(color = botRightInner, topLeft = Offset(b, h - b * 1.7f), size = Size(w - b * 2, b * 0.7f))
    drawRect(color = botRightInner, topLeft = Offset(w - b * 1.7f, b), size = Size(b * 0.7f, h - b * 2))
}

/**
 * Superficie translúcida estilo Vaporwave Sunset:
 * cristal violeta crepuscular con borde luminoso degradado fucsia neón → cian eléctrico.
 */
fun Modifier.vaporSynthSurface(
    shape: Shape = RoundedCornerShape(18.dp),
    pinkAccent: Color = Color(0xFFFF2A9D),
    cyanAccent: Color = Color(0xFF00F0FF),
    isHighlighted: Boolean = false
): Modifier = this
    .clip(shape)
    .background(
        Brush.linearGradient(
            colors = listOf(
                Color(0xFF28104A).copy(alpha = if (isHighlighted) 0.88f else 0.78f),
                Color(0xFF180832).copy(alpha = if (isHighlighted) 0.92f else 0.84f),
                pinkAccent.copy(alpha = if (isHighlighted) 0.24f else 0.11f)
            )
        )
    )
    .drawWithContent {
        drawContent()
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (isHighlighted) 0.16f else 0.08f),
                0.35f to Color.Transparent
            ),
            size = Size(size.width, size.height * 0.38f)
        )
    }
    .border(
        width = if (isHighlighted) 1.7.dp else 1.25.dp,
        brush = Brush.linearGradient(
            colors = listOf(
                pinkAccent.copy(alpha = if (isHighlighted) 0.95f else 0.75f),
                Color(0xFFC084FC).copy(alpha = 0.65f),
                cyanAccent.copy(alpha = if (isHighlighted) 0.95f else 0.75f)
            )
        ),
        shape = shape
    )

/**
 * Superficie auténtica Frutiger Aero (Windows Vista Aero / OS X Aqua / Nintendo Wii):
 * - Fondo vítreo translúcido luminoso celeste-blanco o verde esmeralda gel.
 * - Clásico brillo curvo blanco especular en la mitad superior (efecto cápsula Aqua Gel).
 * - Borde de cristal blanco nítido y luz cáustica inferior.
 */
fun Modifier.frutigerAeroSurface(
    shape: Shape = RoundedCornerShape(22.dp),
    accentBlue: Color = Color(0xFF0098E5),
    accentGreen: Color = Color(0xFF28C74A),
    isHighlighted: Boolean = false,
    glossyTint: Boolean = false
): Modifier = this
    .clip(shape)
    .background(
        when {
            glossyTint -> Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF7BE8FF).copy(alpha = 0.88f),
                    accentBlue.copy(alpha = 0.82f),
                    accentGreen.copy(alpha = 0.78f)
                )
            )
            isHighlighted -> Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.90f),
                    Color(0xFFD6F7FF).copy(alpha = 0.82f),
                    Color(0xFFA7F3D0).copy(alpha = 0.76f)
                )
            )
            else -> Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.82f),
                    Color(0xFFE0F7FF).copy(alpha = 0.72f),
                    Color(0xFFC8F5E8).copy(alpha = 0.64f)
                )
            )
        }
    )
    .drawWithContent {
        drawContent()
        // Brillo curvo especular superior característico de Frutiger Aero / OS X Aqua
        val glossPath = Path().apply {
            moveTo(0f, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width, size.height * 0.44f)
            quadraticBezierTo(
                size.width * 0.5f,
                size.height * 0.60f,
                0f,
                size.height * 0.44f
            )
            close()
        }
        drawPath(
            path = glossPath,
            brush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (glossyTint) 0.58f else 0.48f),
                0.75f to Color.White.copy(alpha = if (glossyTint) 0.16f else 0.10f),
                1f to Color.Transparent
            )
        )
        // Reflejo cáustico turquesa suave en el borde inferior
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Transparent,
                1f to Color(0xFF74F0FF).copy(alpha = if (isHighlighted || glossyTint) 0.34f else 0.18f)
            ),
            topLeft = Offset(0f, size.height * 0.76f),
            size = Size(size.width, size.height * 0.24f)
        )
    }
    .border(
        width = if (isHighlighted || glossyTint) 1.6.dp else 1.25.dp,
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.95f),
                Color(0xFF9CEEFF).copy(alpha = 0.65f),
                Color.White.copy(alpha = 0.78f)
            )
        ),
        shape = shape
    )

/**
 * Resuelve la forma estructural de tarjetas/contenedores según el tema activo.
 */
fun resolveThemedCardShape(spec: FritoThemeSpec, defaultRadiusDp: Int = 16): Shape {
    if (!spec.enabled) return RoundedCornerShape(defaultRadiusDp.dp)
    return when (spec.surfaceStyle) {
        "PIXEL_STEPPED" -> PixelSteppedShape(stepPx = 8f)
        "CHAMFER_CUT_45" -> ChamferCutShape(cutPx = 28f, asymmetric = true)
        "WIN95_BEVEL" -> RoundedCornerShape(0.dp)
        "WALKMAN_METAL" -> RoundedCornerShape(10.dp)
        "LIQUID_GLASS" -> RoundedCornerShape(26.dp)
        "VAPOR_SYNTH" -> RoundedCornerShape(18.dp)
        "FRUTIGER_AQUA_GEL" -> RoundedCornerShape(22.dp)
        else -> RoundedCornerShape(spec.cardCornerRadiusDp.coerceIn(4, 32).dp)
    }
}

/**
 * Capa ambiental GPU dibujada sobre el fondo global de la app:
 * - CRT_SCANLINES: líneas horizontales CRT + cuadrícula pixelada oscura (Pixel Art 16-Bit).
 * - CYBER_GRID: líneas diagonales tech + esquinas HUD cyan/amarillas (Cyberpunk HUD).
 * - BRUSHED_METAL: textura de aluminio cepillado oscuro + reflejo LED ámbar (Walkman 80s).
 * - VAPOR_GRID: horizonte retro vaporwave con rejilla en perspectiva cian/rosa (Vaporwave 98).
 * - LIQUID_GLASS_MESH: malla luminosa fluida de orbes refractivos (champagne, azul cristalino, violeta suave)
 *   detrás de todas las superficies de vidrio para que el efecto Liquid Glass brille al máximo.
 */
@Composable
fun FritoBackgroundOverlay(
    spec: FritoThemeSpec,
    modifier: Modifier = Modifier
) {
    if (!spec.enabled || spec.backgroundOverlay == "NONE") return
    val accent = remember(spec.accentColorHex) { FritoThemeEngine.parseHexColor(spec.accentColorHex, Color(0xFF00F0FF)) }
    val secondary = remember(spec.accentSecondaryHex) { FritoThemeEngine.parseHexColor(spec.accentSecondaryHex, Color(0xFFFCEE0A)) }
    val highlight = remember(spec.highlightColorHex) { FritoThemeEngine.parseHexColor(spec.highlightColorHex, Color(0xFFFF4D8D)) }
    val opacity = spec.overlayOpacity.coerceIn(0.04f, 0.55f)

    // Animación ultra-ligera solo para las burbujas flotantes de Frutiger Aero
    val bubbleDrift: Float = if (spec.backgroundOverlay == "FRUTIGER_AERO_AURORA") {
        val infinite = rememberInfiniteTransition(label = "frutigerBubbles")
        val drift by infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Restart),
            label = "bubblePhase"
        )
        drift
    } else 0f

    Canvas(modifier = modifier.fillMaxSize()) {
        when (spec.backgroundOverlay) {
            "CRT_SCANLINES" -> {
                val gridStep = 24.dp.toPx()
                val gridColor = accent.copy(alpha = opacity * 0.25f)
                var gx = 0f
                while (gx < size.width) {
                    drawLine(gridColor, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1f)
                    gx += gridStep
                }
                var gy = 0f
                while (gy < size.height) {
                    drawLine(gridColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
                    gy += gridStep
                }
                val lineStep = 4.dp.toPx()
                val scanColor = Color.Black.copy(alpha = opacity * 0.85f)
                var y = 0f
                while (y < size.height) {
                    drawLine(scanColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5f)
                    y += lineStep
                }
            }
            "CYBER_GRID" -> {
                val step = 36.dp.toPx()
                val lineColor = accent.copy(alpha = opacity * 0.24f)
                var startX = -size.height
                while (startX < size.width + size.height) {
                    drawLine(
                        color = lineColor,
                        start = Offset(startX, 0f),
                        end = Offset(startX + size.height * 0.65f, size.height),
                        strokeWidth = 1f
                    )
                    startX += step
                }
                val pad = 14.dp.toPx()
                val arm = 22.dp.toPx()
                val stroke = 2.dp.toPx()
                drawLine(accent.copy(alpha = 0.55f), Offset(pad, pad + 36.dp.toPx()), Offset(pad + arm, pad + 36.dp.toPx()), stroke)
                drawLine(accent.copy(alpha = 0.55f), Offset(pad, pad + 36.dp.toPx()), Offset(pad, pad + 36.dp.toPx() + arm), stroke)
                drawLine(secondary.copy(alpha = 0.55f), Offset(size.width - pad, pad + 36.dp.toPx()), Offset(size.width - pad - arm, pad + 36.dp.toPx()), stroke)
                drawLine(secondary.copy(alpha = 0.55f), Offset(size.width - pad, pad + 36.dp.toPx()), Offset(size.width - pad, pad + 36.dp.toPx() + arm), stroke)
            }
            "BRUSHED_METAL" -> {
                // Textura de aluminio cepillado sutil + aura LED ámbar superior
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = opacity * 0.45f), Color.Transparent),
                        center = Offset(size.width * 0.85f, size.height * 0.12f),
                        radius = size.width * 0.7f
                    ),
                    radius = size.width * 0.7f,
                    center = Offset(size.width * 0.85f, size.height * 0.12f)
                )
                val step = 3.dp.toPx()
                var y = 0f
                var toggle = false
                while (y < size.height) {
                    val col = if (toggle) Color.White.copy(alpha = 0.025f) else Color.Black.copy(alpha = 0.05f)
                    drawLine(col, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.1f)
                    toggle = !toggle
                    y += step
                }
            }
            "VAPOR_GRID" -> {
                // Degradado vaporwave crepuscular + rejilla perspectiva inferior
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color(0xFF006B70),
                        0.48f to Color(0xFF1F2B6B).copy(alpha = 0.55f),
                        0.72f to accent.copy(alpha = 0.24f),
                        1f to Color(0xFF130B2E).copy(alpha = 0.85f)
                    )
                )
                val horizonY = size.height * 0.66f
                val gridLine = secondary.copy(alpha = opacity * 0.75f)
                // Líneas horizontales en perspectiva creciente
                var t = 0.05f
                while (t <= 1.0f) {
                    val y = horizonY + (size.height - horizonY) * (t * t)
                    drawLine(gridLine, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.2f)
                    t += 0.11f
                }
                // Rayos fugando desde el centro del horizonte
                val vanish = Offset(size.width / 2f, horizonY)
                for (i in -6..6) {
                    val bottomX = size.width / 2f + i * (size.width * 0.22f)
                    drawLine(accent.copy(alpha = opacity * 0.65f), vanish, Offset(bottomX, size.height), strokeWidth = 1.2f)
                }
            }
            "LIQUID_GLASS_MESH" -> {
                // Malla refractiva luminosa: 4 orbes suaves de luz líquida detrás de los paneles de cristal
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.42f), accent.copy(alpha = 0.10f), Color.Transparent),
                        center = Offset(size.width * 0.15f, size.height * 0.16f),
                        radius = size.width * 0.82f
                    ),
                    radius = size.width * 0.82f,
                    center = Offset(size.width * 0.15f, size.height * 0.16f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(secondary.copy(alpha = 0.36f), secondary.copy(alpha = 0.09f), Color.Transparent),
                        center = Offset(size.width * 0.88f, size.height * 0.36f),
                        radius = size.width * 0.76f
                    ),
                    radius = size.width * 0.76f,
                    center = Offset(size.width * 0.88f, size.height * 0.36f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF9370DB).copy(alpha = 0.26f), Color.Transparent),
                        center = Offset(size.width * 0.25f, size.height * 0.76f),
                        radius = size.width * 0.78f
                    ),
                    radius = size.width * 0.78f,
                    center = Offset(size.width * 0.25f, size.height * 0.76f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(highlight.copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(size.width * 0.82f, size.height * 0.86f),
                        radius = size.width * 0.62f
                    ),
                    radius = size.width * 0.62f,
                    center = Offset(size.width * 0.82f, size.height * 0.86f)
                )
            }
            "VAPOR_SUNSET_HORIZON" -> {
                val w = size.width
                val h = size.height
                val horizonY = h * 0.34f
                val gridHorizonY = h * 0.72f

                // 1. Cielo crepuscular púrpura → magenta atardecer → índigo nocturno
                drawRect(
                    brush = Brush.verticalGradient(
                        0.00f to Color(0xFF100522),
                        0.18f to Color(0xFF2D0D4E),
                        0.32f to Color(0xFF7B1B6E),
                        0.36f to Color(0xFF421054),
                        0.68f to Color(0xFF14072A),
                        0.73f to Color(0xFF1B0938),
                        1.00f to Color(0xFF0A0418)
                    )
                )

                // Estrellas sutiles en la parte alta del cielo
                val starCoords = listOf(
                    0.12f to 0.06f, 0.24f to 0.04f, 0.38f to 0.08f, 0.64f to 0.05f,
                    0.79f to 0.09f, 0.89f to 0.05f, 0.18f to 0.13f, 0.72f to 0.14f,
                    0.46f to 0.04f, 0.93f to 0.12f, 0.07f to 0.11f
                )
                starCoords.forEachIndexed { idx, (sx, sy) ->
                    drawCircle(
                        color = if (idx % 2 == 0) Color.White.copy(alpha = 0.55f) else secondary.copy(alpha = 0.45f),
                        radius = (if (idx % 3 == 0) 1.8.dp else 1.1.dp).toPx(),
                        center = Offset(w * sx, h * sy)
                    )
                }

                // 2. SOL RETRO VAPORWAVE A RAYAS (dorado → coral → fucsia neón) con halo
                val sunCenter = Offset(w * 0.50f, h * 0.245f)
                val sunRadius = (w * 0.31f).coerceAtMost(h * 0.18f)

                // Halo radiante detrás del sol
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            highlight.copy(alpha = 0.52f),
                            accent.copy(alpha = 0.32f),
                            Color.Transparent
                        ),
                        center = sunCenter,
                        radius = sunRadius * 2.15f
                    ),
                    radius = sunRadius * 2.15f,
                    center = sunCenter
                )

                // Disco solar con recortes horizontales Outrun en su mitad inferior
                val sunClip = Path().apply {
                    addOval(
                        androidx.compose.ui.geometry.Rect(
                            left = sunCenter.x - sunRadius,
                            top = sunCenter.y - sunRadius,
                            right = sunCenter.x + sunRadius,
                            bottom = sunCenter.y + sunRadius
                        )
                    )
                }
                clipPath(sunClip) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.00f to Color(0xFFFFF275),
                            0.35f to Color(0xFFFFB84D),
                            0.65f to Color(0xFFFF4D8D),
                            1.00f to Color(0xFFB5179E)
                        ),
                        topLeft = Offset(sunCenter.x - sunRadius, sunCenter.y - sunRadius),
                        size = Size(sunRadius * 2f, sunRadius * 2f)
                    )
                    // 6 franjas horizontales retro crecientes hacia la base del sol
                    val sliceSpecs = listOf(
                        0.12f to 0.032f,
                        0.26f to 0.044f,
                        0.41f to 0.058f,
                        0.56f to 0.074f,
                        0.72f to 0.092f,
                        0.88f to 0.115f
                    )
                    sliceSpecs.forEach { (relY, relH) ->
                        val sy = sunCenter.y + sunRadius * relY
                        val sh = sunRadius * relH
                        drawRect(
                            color = Color(0xFF421054),
                            topLeft = Offset(sunCenter.x - sunRadius, sy),
                            size = Size(sunRadius * 2f, sh)
                        )
                    }
                }

                // 3. Silueta de montañas en el horizonte detrás de las palmeras
                val mountainPath = Path().apply {
                    moveTo(0f, horizonY + 26.dp.toPx())
                    lineTo(0f, horizonY - 12.dp.toPx())
                    lineTo(w * 0.16f, horizonY - 26.dp.toPx())
                    lineTo(w * 0.30f, horizonY - 4.dp.toPx())
                    lineTo(w * 0.44f, horizonY + 6.dp.toPx())
                    lineTo(w * 0.58f, horizonY + 4.dp.toPx())
                    lineTo(w * 0.72f, horizonY - 16.dp.toPx())
                    lineTo(w * 0.86f, horizonY - 28.dp.toPx())
                    lineTo(w, horizonY - 10.dp.toPx())
                    lineTo(w, horizonY + 34.dp.toPx())
                    close()
                }
                drawPath(mountainPath, color = Color(0xFF1A0730))

                // 4. Siluetas vectoriales de PALMERAS a ambos lados (como en el mockup)
                val palmColor = Color(0xFF130526)
                drawVaporPalmSilhouette(
                    base = Offset(w * 0.02f, horizonY + 22.dp.toPx()),
                    crown = Offset(w * 0.14f, horizonY - 48.dp.toPx()),
                    frondLen = w * 0.13f,
                    color = palmColor
                )
                drawVaporPalmSilhouette(
                    base = Offset(w * 0.12f, horizonY + 24.dp.toPx()),
                    crown = Offset(w * 0.21f, horizonY - 26.dp.toPx()),
                    frondLen = w * 0.095f,
                    color = palmColor
                )
                drawVaporPalmSilhouette(
                    base = Offset(w * 0.98f, horizonY + 22.dp.toPx()),
                    crown = Offset(w * 0.86f, horizonY - 46.dp.toPx()),
                    frondLen = w * 0.13f,
                    color = palmColor
                )
                drawVaporPalmSilhouette(
                    base = Offset(w * 0.88f, horizonY + 24.dp.toPx()),
                    crown = Offset(w * 0.78f, horizonY - 24.dp.toPx()),
                    frondLen = w * 0.095f,
                    color = palmColor
                )

                // 5. Rejilla perspectiva cian neón en la parte inferior
                // Resplandor magenta-cian en la línea de horizonte inferior
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.5f to accent.copy(alpha = 0.22f),
                        1f to Color.Transparent
                    ),
                    topLeft = Offset(0f, gridHorizonY - 24.dp.toPx()),
                    size = Size(w, 48.dp.toPx())
                )
                drawLine(
                    color = secondary.copy(alpha = 0.85f),
                    start = Offset(0f, gridHorizonY),
                    end = Offset(w, gridHorizonY),
                    strokeWidth = 1.8.dp.toPx()
                )
                // Líneas horizontales en perspectiva cuadrática
                var t = 0.06f
                while (t <= 1.0f) {
                    val y = gridHorizonY + (h - gridHorizonY) * (t * t)
                    drawLine(
                        color = secondary.copy(alpha = (0.28f + t * 0.52f).coerceAtMost(0.82f)),
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = (1.0f + t * 1.1f).dp.toPx()
                    )
                    t += 0.105f
                }
                // Líneas de fuga cian neón desde el punto central del horizonte
                val vanish = Offset(w * 0.5f, gridHorizonY)
                for (i in -7..7) {
                    val bottomX = w * 0.5f + i * (w * 0.18f)
                    drawLine(
                        color = secondary.copy(alpha = 0.62f),
                        start = vanish,
                        end = Offset(bottomX, h),
                        strokeWidth = 1.25.dp.toPx()
                    )
                }
            }
            "FRUTIGER_AERO_AURORA" -> {
                val w = size.width
                val h = size.height

                // 1. Cielo azul brillante Frutiger + pradera verde esmeralda soleada en diagonal
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF0A8FE6),
                            Color(0xFF28B9F8),
                            Color(0xFF4BE0F0),
                            Color(0xFF5EE37B),
                            Color(0xFF34C749)
                        ),
                        start = Offset(0f, 0f),
                        end = Offset(w * 0.92f, h)
                    )
                )

                // 2. Destello solar cálido en la esquina superior izquierda (Lens Flare Frutiger Aero)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.78f),
                            Color(0xFFD6F9FF).copy(alpha = 0.42f),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.08f, h * 0.05f),
                        radius = w * 0.85f
                    ),
                    radius = w * 0.85f,
                    center = Offset(w * 0.08f, h * 0.05f)
                )

                // Haz de luz solar diagonal suave
                val sunRay = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(w * 0.42f, 0f)
                    lineTo(w * 0.92f, h * 0.52f)
                    lineTo(w * 0.56f, h * 0.60f)
                    close()
                }
                drawPath(
                    path = sunRay,
                    brush = Brush.linearGradient(
                        colors = listOf(Color.White.copy(alpha = 0.24f), Color.Transparent),
                        start = Offset(0f, 0f),
                        end = Offset(w * 0.82f, h * 0.55f)
                    )
                )

                // 3. Cintas luminosas de Aurora Frutiger (ondas curvas translúcidas azul cielo y verde lima)
                val auroraTop = Path().apply {
                    moveTo(-w * 0.1f, h * 0.42f)
                    cubicTo(w * 0.25f, h * 0.18f, w * 0.68f, h * 0.48f, w * 1.1f, h * 0.22f)
                    lineTo(w * 1.1f, h * 0.48f)
                    cubicTo(w * 0.68f, h * 0.72f, w * 0.28f, h * 0.40f, -w * 0.1f, h * 0.64f)
                    close()
                }
                drawPath(
                    path = auroraTop,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.22f),
                            Color(0xFF74F0FF).copy(alpha = 0.28f),
                            Color(0xFFA7F3D0).copy(alpha = 0.24f)
                        ),
                        start = Offset(0f, h * 0.25f),
                        end = Offset(w, h * 0.55f)
                    )
                )

                val auroraGreen = Path().apply {
                    moveTo(-w * 0.1f, h * 0.76f)
                    cubicTo(w * 0.30f, h * 0.56f, w * 0.72f, h * 0.82f, w * 1.1f, h * 0.58f)
                    lineTo(w * 1.1f, h * 1.05f)
                    lineTo(-w * 0.1f, h * 1.05f)
                    close()
                }
                drawPath(
                    path = auroraGreen,
                    brush = Brush.verticalGradient(
                        0f to Color(0xFF7EF56E).copy(alpha = 0.42f),
                        0.6f to Color(0xFF28C74A).copy(alpha = 0.56f),
                        1f to Color(0xFF1AA84A).copy(alpha = 0.65f)
                    )
                )

                // 4. Orbes bokeh soleados suaves en el fondo
                val bokehList = listOf(
                    Triple(0.22f, 0.18f, 34f), Triple(0.84f, 0.14f, 44f),
                    Triple(0.14f, 0.54f, 28f), Triple(0.76f, 0.44f, 38f),
                    Triple(0.50f, 0.28f, 24f), Triple(0.90f, 0.72f, 48f),
                    Triple(0.28f, 0.82f, 36f), Triple(0.62f, 0.88f, 30f)
                )
                bokehList.forEach { (bx, by, rDp) ->
                    val r = rDp.dp.toPx()
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = 0.30f), Color.Transparent),
                            center = Offset(w * bx, h * by),
                            radius = r
                        ),
                        radius = r,
                        center = Offset(w * bx, h * by)
                    )
                }

                // 5. Burbujas 3D de agua cristalina flotando suavemente
                val bubbles = listOf(
                    Triple(0.10f, 0.22f, 22f), Triple(0.88f, 0.20f, 28f),
                    Triple(0.78f, 0.34f, 14f), Triple(0.18f, 0.39f, 13f),
                    Triple(0.92f, 0.48f, 20f), Triple(0.08f, 0.64f, 26f),
                    Triple(0.24f, 0.72f, 12f), Triple(0.82f, 0.68f, 18f),
                    Triple(0.68f, 0.12f, 11f), Triple(0.36f, 0.14f, 9f),
                    Triple(0.14f, 0.86f, 16f), Triple(0.88f, 0.84f, 24f)
                )
                bubbles.forEachIndexed { idx, (bx, by, rDp) ->
                    val dy = sin(bubbleDrift + idx * 0.9f) * 9.dp.toPx()
                    val dx = cos(bubbleDrift * 0.7f + idx * 1.1f) * 4.dp.toPx()
                    drawFrutigerWaterBubble(
                        center = Offset(w * bx + dx, h * by + dy),
                        radius = rDp.dp.toPx()
                    )
                }
            }
        }
    }
}

/**
 * Dibuja una silueta vectorial nítida de palmera tropical Vaporwave (tronco curvo + 6 hojas arqueadas).
 */
private fun DrawScope.drawVaporPalmSilhouette(
    base: Offset,
    crown: Offset,
    frondLen: Float,
    color: Color
) {
    // Tronco curvado con grosor progresivo
    val ctrl = Offset((base.x + crown.x) * 0.5f + (crown.x - base.x) * 0.18f, (base.y + crown.y) * 0.46f)
    val trunk = Path().apply {
        moveTo(base.x - 5.dp.toPx(), base.y)
        quadraticBezierTo(ctrl.x - 3.dp.toPx(), ctrl.y, crown.x - 1.5.dp.toPx(), crown.y)
        lineTo(crown.x + 1.5.dp.toPx(), crown.y)
        quadraticBezierTo(ctrl.x + 3.dp.toPx(), ctrl.y, base.x + 5.dp.toPx(), base.y)
        close()
    }
    drawPath(trunk, color = color)

    // 6 hojas de palmera arqueadas hacia afuera
    val anglesDeg = listOf(-165f, -130f, -95f, -45f, -10f, 25f)
    anglesDeg.forEachIndexed { idx, deg ->
        val rad = Math.toRadians(deg.toDouble())
        val len = frondLen * (if (idx == 2 || idx == 3) 0.92f else 1.05f)
        val tip = Offset(
            crown.x + (cos(rad) * len).toFloat(),
            crown.y + (sin(rad) * len).toFloat() + len * 0.32f
        )
        val mid = Offset(
            (crown.x + tip.x) * 0.5f,
            (crown.y + tip.y) * 0.5f - len * 0.26f
        )
        val leaf = Path().apply {
            moveTo(crown.x, crown.y)
            quadraticBezierTo(mid.x, mid.y - 5.dp.toPx(), tip.x, tip.y)
            quadraticBezierTo(mid.x, mid.y + 4.dp.toPx(), crown.x, crown.y)
            close()
        }
        drawPath(leaf, color = color)
    }
}

/**
 * Dibuja una burbuja 3D cristalina estilo Frutiger Aero con reflejo especular curvo y luz cáustica.
 */
private fun DrawScope.drawFrutigerWaterBubble(
    center: Offset,
    radius: Float
) {
    // Esfera translúcida con borde acuoso luminoso
    drawCircle(
        brush = Brush.radialGradient(
            0.0f to Color.White.copy(alpha = 0.04f),
            0.68f to Color(0xFF9DF2FF).copy(alpha = 0.14f),
            0.90f to Color.White.copy(alpha = 0.42f),
            1.0f to Color.White.copy(alpha = 0.68f),
            center = center,
            radius = radius
        ),
        radius = radius,
        center = center
    )
    // Contorno fino brillante
    drawCircle(
        color = Color.White.copy(alpha = 0.72f),
        radius = radius,
        center = center,
        style = Stroke(width = 1.1.dp.toPx())
    )
    // Reflejo especular blanco arriba-izquierda
    drawCircle(
        color = Color.White.copy(alpha = 0.92f),
        radius = radius * 0.24f,
        center = Offset(center.x - radius * 0.34f, center.y - radius * 0.34f)
    )
    // Pequeño destello secundario
    drawCircle(
        color = Color.White.copy(alpha = 0.65f),
        radius = radius * 0.10f,
        center = Offset(center.x - radius * 0.12f, center.y - radius * 0.52f)
    )
    // Rebote cáustico verde-agua abajo-derecha
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFA7FFEB).copy(alpha = 0.42f), Color.Transparent),
            center = Offset(center.x + radius * 0.32f, center.y + radius * 0.36f),
            radius = radius * 0.42f
        ),
        radius = radius * 0.42f,
        center = Offset(center.x + radius * 0.32f, center.y + radius * 0.36f)
    )
}

/**
 * Marco de carátula Monitor CRT 16-Bit (Pixel Art 16-Bit).
 */
@Composable
fun FritoCrtMonitorFrame(
    accentColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .drawBehind {
                val w = size.width
                val h = size.height
                val px = 4.dp.toPx()
                drawRect(color = Color(0xFF070512), topLeft = Offset(px * 1.4f, px * 1.6f), size = Size(w, h))
                drawRect(color = Color(0xFF6B6E7D), topLeft = Offset.Zero, size = Size(w, h))
                drawRect(color = Color(0xFF9EA2B5), topLeft = Offset.Zero, size = Size(w, px * 1.4f))
                drawRect(color = Color(0xFF8C90A3), topLeft = Offset.Zero, size = Size(px * 1.4f, h))
                drawRect(color = Color(0xFF3E404D), topLeft = Offset(0f, h - px * 1.8f), size = Size(w, px * 1.8f))
                drawRect(color = Color(0xFF474957), topLeft = Offset(w - px * 1.5f, 0f), size = Size(px * 1.5f, h))
                drawRect(color = Color(0xFF1A1828), topLeft = Offset.Zero, size = Size(w, h), style = Stroke(width = 2.dp.toPx()))
                val screwOffset = 10.dp.toPx()
                val screwSize = 4.dp.toPx()
                val screwColor = Color(0xFF2B2D38)
                listOf(
                    Offset(screwOffset, screwOffset),
                    Offset(w - screwOffset - screwSize, screwOffset),
                    Offset(screwOffset, h - screwOffset - screwSize),
                    Offset(w - screwOffset - screwSize, h - screwOffset - screwSize)
                ).forEach { pos ->
                    drawRect(color = screwColor, topLeft = pos, size = Size(screwSize, screwSize))
                }
                drawRect(color = accentColor, topLeft = Offset(w - 28.dp.toPx(), h - 10.dp.toPx()), size = Size(8.dp.toPx(), 4.dp.toPx()))
            }
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 22.dp)
            .background(Color(0xFF0C0A18))
            .padding(3.dp),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

/**
 * Marco de carátula Cyberpunk HUD con borde gradiente cian→amarillo y 4 miras tácticas.
 */
@Composable
fun FritoCyberHexArtworkFrame(
    cyanAccent: Color,
    yellowAccent: Color,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val polyShape = remember { ChamferCutShape(cutPx = 56f, asymmetric = false) }
    Box(
        modifier = modifier
            .drawBehind {
                val w = size.width
                val h = size.height
                val arm = 28.dp.toPx()
                val strokeW = 3.5.dp.toPx()
                val pad = 4.dp.toPx()

                drawLine(cyanAccent, Offset(pad, pad), Offset(pad + arm, pad), strokeW, cap = StrokeCap.Square)
                drawLine(cyanAccent, Offset(pad, pad), Offset(pad, pad + arm), strokeW, cap = StrokeCap.Square)
                drawLine(cyanAccent, Offset(pad, h - pad), Offset(pad + arm, h - pad), strokeW, cap = StrokeCap.Square)
                drawLine(cyanAccent, Offset(pad, h - pad), Offset(pad, h - pad - arm), strokeW, cap = StrokeCap.Square)
                drawLine(yellowAccent, Offset(w - pad, pad), Offset(w - pad - arm, pad), strokeW, cap = StrokeCap.Square)
                drawLine(yellowAccent, Offset(w - pad, pad), Offset(w - pad, pad + arm), strokeW, cap = StrokeCap.Square)
                drawLine(yellowAccent, Offset(w - pad, h - pad), Offset(w - pad - arm, h - pad), strokeW, cap = StrokeCap.Square)
                drawLine(yellowAccent, Offset(w - pad, h - pad), Offset(w - pad, h - pad - arm), strokeW, cap = StrokeCap.Square)

                drawRoundRect(
                    brush = Brush.horizontalGradient(listOf(cyanAccent.copy(alpha = 0.22f), yellowAccent.copy(alpha = 0.22f))),
                    topLeft = Offset(10.dp.toPx(), 10.dp.toPx()),
                    size = Size(w - 20.dp.toPx(), h - 20.dp.toPx()),
                    cornerRadius = CornerRadius(24.dp.toPx(), 24.dp.toPx())
                )
            }
            .padding(14.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(polyShape)
                .background(Color(0xFF0B0E18)),
            contentAlignment = Alignment.Center
        ) {
            content()
            Canvas(modifier = Modifier.fillMaxSize()) {
                val c = 56f.coerceAtMost(minOf(size.width, size.height) / 3f)
                val p = Path().apply {
                    moveTo(c, 0f)
                    lineTo(size.width - c, 0f)
                    lineTo(size.width, c)
                    lineTo(size.width, size.height - c)
                    lineTo(size.width - c, size.height)
                    lineTo(c, size.height)
                    lineTo(0f, size.height - c)
                    lineTo(0f, c)
                    close()
                }
                drawPath(
                    path = p,
                    brush = Brush.linearGradient(listOf(cyanAccent, yellowAccent), Offset.Zero, Offset(size.width, size.height)),
                    style = Stroke(width = 3.dp.toPx(), join = StrokeJoin.Miter)
                )
            }
        }
    }
}

/**
 * Marco Walkman 80s: carcasa de casete analógico con ventana translúcida de la carátula,
 * etiqueta naranja HI-BIAS y DOS carretes giratorios reales sincronizados con [isPlaying].
 */
@Composable
fun FritoWalkmanCassetteFrame(
    isPlaying: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val reelAngle: Float = if (isPlaying) {
        val infinite = rememberInfiniteTransition(label = "walkmanReels")
        val deg by infinite.animateFloat(
            initialValue = 0f,
            targetValue = -360f,
            animationSpec = infiniteRepeatable(tween(3400, easing = LinearEasing), RepeatMode.Restart),
            label = "reelDeg"
        )
        deg
    } else 0f

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF2B2723), Color(0xFF171412))))
            .border(2.dp, Color(0xFF4C453E), RoundedCornerShape(18.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Cinta superior estilo etiqueta naranja Sony Walkman C-90
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(Brush.horizontalGradient(listOf(accentColor, Color(0xFFD95300))))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("SIDE A • C-90", color = Color(0xFF14100D), fontSize = 11.sp, fontWeight = FontWeight.Black)
            Text("FRITO HI-BIAS", color = Color(0xFF14100D), fontSize = 11.sp, fontWeight = FontWeight.Black)
        }

        // Ventana principal ahumada con carátula y carretes superpuestos en la franja inferior
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF0E0C0A))
                .border(1.5.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            content()
            // Ventana translúcida de carretes giratorios sobre la parte inferior de la portada
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xCC12100E))
                    .border(1.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .size(height = 42.dp, width = 200.dp)
                ) {
                    val cy = size.height / 2f
                    val r = (size.height * 0.44f).coerceAtLeast(12f)
                    val leftCenter = Offset(r + 6.dp.toPx(), cy)
                    val rightCenter = Offset(size.width - r - 6.dp.toPx(), cy)

                    // Cinta magnética visible entre ambos carretes
                    drawRoundRect(
                        color = Color(0xFF3E2918),
                        topLeft = Offset(leftCenter.x + r * 0.7f, cy - 8.dp.toPx()),
                        size = Size((rightCenter.x - leftCenter.x - r * 1.4f).coerceAtLeast(10f), 16.dp.toPx()),
                        cornerRadius = CornerRadius(4.dp.toPx())
                    )
                    drawLine(
                        color = accentColor.copy(alpha = 0.75f),
                        start = Offset(leftCenter.x + r * 0.8f, cy),
                        end = Offset(rightCenter.x - r * 0.8f, cy),
                        strokeWidth = 2.dp.toPx()
                    )

                    // Dibujar ambos carretes dentados rotando
                    listOf(leftCenter, rightCenter).forEach { c ->
                        drawCircle(color = Color(0xFF2E2A26), radius = r, center = c)
                        drawCircle(color = Color(0xFFD6CEC4), radius = r, center = c, style = Stroke(2.dp.toPx()))
                        rotate(degrees = reelAngle, pivot = c) {
                            for (spoke in 0 until 6) {
                                rotate(degrees = spoke * 60f, pivot = c) {
                                    drawLine(
                                        color = Color(0xFFF5EFE6),
                                        start = Offset(c.x, c.y - r * 0.35f),
                                        end = Offset(c.x, c.y - r * 0.88f),
                                        strokeWidth = 2.5.dp.toPx(),
                                        cap = StrokeCap.Round
                                    )
                                }
                            }
                        }
                        drawCircle(color = Color(0xFF0E0C0A), radius = r * 0.34f, center = c)
                        drawCircle(color = accentColor, radius = r * 0.34f, center = c, style = Stroke(1.8.dp.toPx()))
                    }
                }
            }
        }
    }
}

/**
 * Marco Vaporwave 98 / Windows 95: ventana 3D biselada gris #C0C0C0 con barra de título degradada
 * azul→rosa vaporwave ("Reproduciendo.exe") y botones clásicos [_][□][X].
 */
@Composable
fun FritoWin95WindowFrame(
    windowTitle: String = "Reproduciendo.exe",
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Column(
        modifier = modifier
            .win95Bevel(pressed = false, fillColor = Color(0xFFC0C0C0))
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Barra de título degradada Win95 → Vaporwave
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.horizontalGradient(listOf(Color(0xFF000080), Color(0xFF6D28D9), Color(0xFFFF71CE))))
                .padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = windowTitle,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                listOf("_", "□", "×").forEach { sym ->
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .win95Bevel(pressed = false, fillColor = Color(0xFFC0C0C0)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(sym, color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Black)
                    }
                }
            }
        }

        // Contenido hundido (bevel inverso) con la carátula
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .win95Bevel(pressed = true, fillColor = Color(0xFF000000))
                .padding(3.dp),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}

/**
 * Marco Liquid Glass & Vinilo Hi-Fi: plato tornamesa de cristal líquido con disco de vinilo
 * negro surcado girando suavemente (con la portada real impresa en la etiqueta central),
 * brillo especular cristalino y brazo metálico dorado con aguja que baja al reproducir.
 */
@Composable
fun FritoLiquidVinylTurntableFrame(
    isPlaying: Boolean,
    goldAccent: Color,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val discRotation: Float = if (isPlaying) {
        val infinite = rememberInfiniteTransition(label = "liquidVinylSpin")
        val deg by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
            label = "vinylDeg"
        )
        deg
    } else 0f

    val armAngle by animateFloatAsState(
        targetValue = if (isPlaying) 20f else 3f,
        animationSpec = tween(550),
        label = "tonearmAngle"
    )

    Box(
        modifier = modifier
            .liquidGlassSurface(shape = RoundedCornerShape(32.dp), tintColor = goldAccent, isHighlighted = isPlaying)
            .padding(14.dp),
        contentAlignment = Alignment.Center
    ) {
        // Disco de vinilo giratorio con surcos realistas y reflejo especular
        Box(
            modifier = Modifier
                .fillMaxSize(0.92f)
                .graphicsLayer { rotationZ = discRotation },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val r = minOf(size.width, size.height) / 2f
                val center = Offset(size.width / 2f, size.height / 2f)
                // Base del vinilo negro brillante
                drawCircle(color = Color(0xFF0C0D10), radius = r, center = center)
                // Surcos concéntricos finos
                var gr = r * 0.44f
                while (gr < r * 0.96f) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.055f),
                        radius = gr,
                        center = center,
                        style = Stroke(width = 1.dp.toPx())
                    )
                    gr += 4.5.dp.toPx()
                }
                // Brillo especular diagonal estilo vinilo real
                drawArc(
                    brush = Brush.sweepGradient(
                        0.0f to Color.Transparent,
                        0.12f to Color.White.copy(alpha = 0.14f),
                        0.24f to Color.Transparent,
                        0.60f to Color.Transparent,
                        0.72f to goldAccent.copy(alpha = 0.14f),
                        0.84f to Color.Transparent
                    ),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = true
                )
                // Borde cristalino sutil del plato
                drawCircle(
                    color = Color.White.copy(alpha = 0.22f),
                    radius = r - 1.dp.toPx(),
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }

            // Etiqueta circular central con la carátula real de la canción
            Box(
                modifier = Modifier
                    .fillMaxSize(0.46f)
                    .clip(CircleShape)
                    .border(2.dp, goldAccent.copy(alpha = 0.85f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                content()
                // Eje metálico central del tornamesa
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0E1016))
                        .border(2.dp, goldAccent, CircleShape)
                )
            }
        }

        // Brazo metálico dorado animado (Tonearm) en la esquina superior derecha
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pivot = Offset(size.width * 0.87f, size.height * 0.14f)
            // Base circular metálica del brazo
            drawCircle(color = Color(0xFF1F222C), radius = 15.dp.toPx(), center = pivot)
            drawCircle(color = goldAccent, radius = 15.dp.toPx(), center = pivot, style = Stroke(2.dp.toPx()))
            drawCircle(color = goldAccent, radius = 5.dp.toPx(), center = pivot)

            rotate(degrees = armAngle, pivot = pivot) {
                val elbow = Offset(pivot.x - 4.dp.toPx(), pivot.y + size.height * 0.44f)
                val tip = Offset(elbow.x - 24.dp.toPx(), elbow.y + 22.dp.toPx())
                // Sombra sutil del brazo
                drawLine(Color.Black.copy(alpha = 0.45f), Offset(pivot.x + 2f, pivot.y + 4f), Offset(elbow.x + 2f, elbow.y + 4f), 4.dp.toPx(), StrokeCap.Round)
                // Varilla metálica dorada
                drawLine(goldAccent, pivot, elbow, 3.2.dp.toPx(), StrokeCap.Round)
                drawLine(goldAccent, elbow, tip, 3.2.dp.toPx(), StrokeCap.Round)
                // Cápsula / aguja Hi-Fi
                drawCircle(color = Color.White, radius = 4.5.dp.toPx(), center = tip)
                drawCircle(color = goldAccent, radius = 2.5.dp.toPx(), center = tip)
            }
        }
    }
}

/**
 * Botón cuadrado arcade biselado 3D (Pixel Art 16-Bit).
 */
@Composable
fun FritoArcadeBevelButton(
    containerColor: Color,
    sizeDp: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val shiftY = if (pressed) 3.dp else 0.dp
    val pixelShape = remember { PixelSteppedShape(stepPx = 6f) }

    Box(
        modifier = modifier
            .size(sizeDp)
            .offset(y = shiftY)
            .drawBehind {
                val w = size.width
                val h = size.height
                val bevel = 4.dp.toPx()
                if (!pressed) {
                    drawRect(color = Color(0xFF070512), topLeft = Offset(3.dp.toPx(), 5.dp.toPx()), size = Size(w, h))
                }
                drawRect(color = containerColor, topLeft = Offset.Zero, size = Size(w, h))
                drawRect(color = Color.White.copy(alpha = 0.35f), topLeft = Offset.Zero, size = Size(w, bevel))
                drawRect(color = Color.White.copy(alpha = 0.22f), topLeft = Offset.Zero, size = Size(bevel, h))
                drawRect(color = Color.Black.copy(alpha = 0.32f), topLeft = Offset(0f, h - bevel), size = Size(w, bevel))
                drawRect(color = Color.Black.copy(alpha = 0.22f), topLeft = Offset(w - bevel, 0f), size = Size(bevel, h))
                drawRect(color = Color(0xFF0E0B1D), topLeft = Offset.Zero, size = Size(w, h), style = Stroke(width = 2.dp.toPx()))
            }
            .clip(pixelShape)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content
    )
}

/**
 * Botón hexagonal luminoso Cyberpunk para Play/Pause.
 */
@Composable
fun FritoCyberHexButton(
    cyanAccent: Color,
    yellowAccent: Color,
    sizeDp: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    Box(
        modifier = modifier
            .size(sizeDp)
            .drawBehind {
                val w = size.width
                val h = size.height
                val cx = w / 2f
                val hexPath = Path().apply {
                    moveTo(cx, 2.dp.toPx())
                    lineTo(w * 0.93f, h * 0.25f)
                    lineTo(w * 0.93f, h * 0.75f)
                    lineTo(cx, h - 2.dp.toPx())
                    lineTo(w * 0.07f, h * 0.75f)
                    lineTo(w * 0.07f, h * 0.25f)
                    close()
                }
                drawPath(path = hexPath, color = cyanAccent.copy(alpha = if (pressed) 0.42f else 0.22f), style = Stroke(width = 10.dp.toPx()))
                drawPath(path = hexPath, color = if (pressed) cyanAccent.copy(alpha = 0.24f) else Color(0xFF0E1525))
                drawPath(path = hexPath, brush = Brush.linearGradient(listOf(cyanAccent, yellowAccent)), style = Stroke(width = 2.6.dp.toPx(), join = StrokeJoin.Miter))
            }
            .clip(CyberHexagonShape)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content
    )
}

/**
 * Tecla física metálica estilo Sony Walkman 80s (aluminio cepillado con LED superior).
 */
@Composable
fun FritoWalkmanMetalButton(
    accentColor: Color,
    isPrimary: Boolean,
    sizeDp: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val shape = RoundedCornerShape(12.dp)

    Box(
        modifier = modifier
            .size(sizeDp)
            .offset(y = if (pressed) 2.dp else 0.dp)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    if (pressed) listOf(Color(0xFF221F1C), Color(0xFF34302C))
                    else listOf(Color(0xFF423D38), Color(0xFF24201C))
                )
            )
            .border(
                width = if (isPrimary) 1.6.dp else 1.dp,
                color = if (isPrimary) accentColor.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.22f),
                shape = shape
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content
    )
}

/**
 * Botón clásico 3D biselado gris Windows 95 que se hunde al presionarlo.
 */
@Composable
fun FritoWin95BevelButton(
    sizeDp: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    Box(
        modifier = modifier
            .size(sizeDp)
            .win95Bevel(pressed = pressed, fillColor = Color(0xFFC0C0C0))
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content
    )
}

/**
 * Orbe de Cristal Líquido (Liquid Glass) con reflejo especular superior y borde prismático.
 */
@Composable
fun FritoLiquidGlassOrbButton(
    goldAccent: Color,
    isPrimary: Boolean,
    sizeDp: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    Box(
        modifier = modifier
            .size(sizeDp)
            .liquidGlassSurface(
                shape = CircleShape,
                tintColor = goldAccent,
                isHighlighted = isPrimary || pressed
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content
    )
}

/**
 * Marco de carátula Vaporwave Sunset:
 * - Sol retro a rayas brillando justo detrás de la parte superior del marco.
 * - Doble bisel metálico cromo + fucsia neón con resplandor synthwave.
 * - Estampilla auténtica VHS OSD ("PLAY ▶" arriba a la izquierda y "1989" arriba a la derecha)
 *   + sutiles líneas de rastreo VHS en los bordes.
 */
@Composable
fun FritoVhsChromeSunsetFrame(
    pinkAccent: Color,
    cyanAccent: Color,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .drawBehind {
                val w = size.width
                val h = size.height
                // Halo solar atardecer asomando detrás de la parte superior de la portada
                val sunCenter = Offset(w * 0.50f, h * 0.14f)
                val sunR = w * 0.36f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFFFD166).copy(alpha = 0.65f),
                            pinkAccent.copy(alpha = 0.42f),
                            Color.Transparent
                        ),
                        center = sunCenter,
                        radius = sunR * 1.65f
                    ),
                    radius = sunR * 1.65f,
                    center = sunCenter
                )
                // Sol dorado-rosa que sobresale sutilmente por detrás del borde superior
                drawCircle(
                    brush = Brush.verticalGradient(
                        listOf(Color(0xFFFFF275), Color(0xFFFF9A56), pinkAccent),
                        startY = sunCenter.y - sunR,
                        endY = sunCenter.y + sunR
                    ),
                    radius = sunR * 0.78f,
                    center = sunCenter
                )
                // Resplandor neón exterior del marco cromado
                drawRoundRect(
                    brush = Brush.linearGradient(
                        listOf(pinkAccent.copy(alpha = 0.36f), cyanAccent.copy(alpha = 0.30f))
                    ),
                    topLeft = Offset(4.dp.toPx(), 10.dp.toPx()),
                    size = Size(w - 8.dp.toPx(), h - 14.dp.toPx()),
                    cornerRadius = CornerRadius(10.dp.toPx())
                )
            }
            .padding(top = 14.dp, start = 8.dp, end = 8.dp, bottom = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        Color(0xFFF8D7FF),
                        pinkAccent,
                        Color(0xFF8E9AAF),
                        cyanAccent,
                        pinkAccent
                    )
                )
            )
            .padding(3.5.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(Color(0xFF140724))
            .border(1.2.dp, Color.White.copy(alpha = 0.75f), RoundedCornerShape(5.dp)),
        contentAlignment = Alignment.Center
    ) {
        content()

        // Líneas sutiles de seguimiento CRT/VHS
        Canvas(modifier = Modifier.fillMaxSize()) {
            val step = 5.dp.toPx()
            var y = 0f
            while (y < size.height) {
                drawLine(
                    color = Color.Black.copy(alpha = 0.12f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1f
                )
                y += step
            }
        }

        // Estampilla VHS OSD superior ("PLAY ▶" / "PAUSE ❚❚" y "1989")
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.52f), Color.Transparent)
                    )
                )
                .padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isPlaying) "PLAY ▶" else "PAUSE ❚❚",
                color = Color.White,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 1.2.sp
            )
            Text(
                text = "1989",
                color = Color(0xFFFFE4F2),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 1.4.sp
            )
        }
    }
}

/**
 * Marco de carátula Frutiger Aero: Caja de CD de policarbonato transparente (Jewel Case 2007)
 * con lomo izquierdo transparente estriado, pestañas de sujeción de folleto, reflejo diagonal
 * cristalino sobre la portada y gotas de agua 3D en las esquinas.
 */
@Composable
fun FritoCdJewelCaseFrame(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .drawBehind {
                // Sombra suave cristalina bajo la caja de CD
                drawRoundRect(
                    color = Color(0xFF044468).copy(alpha = 0.28f),
                    topLeft = Offset(4.dp.toPx(), 10.dp.toPx()),
                    size = Size(size.width - 4.dp.toPx(), size.height - 4.dp.toPx()),
                    cornerRadius = CornerRadius(12.dp.toPx())
                )
            }
            .clip(RoundedCornerShape(10.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.72f),
                        Color(0xFFB5F0FF).copy(alpha = 0.45f),
                        Color.White.copy(alpha = 0.65f)
                    )
                )
            )
            .border(
                width = 1.8.dp,
                brush = Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.96f),
                        Color(0xFF8BE8FF).copy(alpha = 0.72f),
                        Color.White.copy(alpha = 0.92f)
                    )
                ),
                shape = RoundedCornerShape(10.dp)
            )
            .padding(5.dp)
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            // Lomo transparente estriado clásico de caja de CD a la izquierda
            Canvas(
                modifier = Modifier
                    .width(20.dp)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(topStart = 5.dp, bottomStart = 5.dp))
            ) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.62f),
                            Color(0xFF8CE6FF).copy(alpha = 0.34f),
                            Color.White.copy(alpha = 0.78f),
                            Color(0xFF0C5C84).copy(alpha = 0.26f)
                        )
                    )
                )
                // Estrías horizontales moldeadas del plástico transparente
                val ridgeStep = 4.5.dp.toPx()
                var ry = 6.dp.toPx()
                while (ry < size.height - 6.dp.toPx()) {
                    drawLine(
                        color = Color.White.copy(alpha = 0.72f),
                        start = Offset(2.dp.toPx(), ry),
                        end = Offset(size.width - 3.dp.toPx(), ry),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawLine(
                        color = Color(0xFF084C6E).copy(alpha = 0.16f),
                        start = Offset(2.dp.toPx(), ry + 1.4.dp.toPx()),
                        end = Offset(size.width - 3.dp.toPx(), ry + 1.4.dp.toPx()),
                        strokeWidth = 0.8.dp.toPx()
                    )
                    ry += ridgeStep
                }
                // División de la bisagra derecha del lomo
                drawLine(
                    color = Color.White.copy(alpha = 0.9f),
                    start = Offset(size.width - 1.dp.toPx(), 0f),
                    end = Offset(size.width - 1.dp.toPx(), size.height),
                    strokeWidth = 1.5.dp.toPx()
                )
            }

            // Área principal de la portada con reflejo de cristal diagonal y pestañas del CD
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .padding(start = 2.dp)
                    .clip(RoundedCornerShape(topEnd = 5.dp, bottomEnd = 5.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(topEnd = 5.dp, bottomEnd = 5.dp)),
                contentAlignment = Alignment.Center
            ) {
                content()

                // Reflejo diagonal cristalino + pestañas plásticas del folleto + 3 gotitas de agua
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    // Reflejo brillante diagonal de la tapa acrílica transparente
                    val sheen = Path().apply {
                        moveTo(0f, 0f)
                        lineTo(w * 0.86f, 0f)
                        lineTo(0f, h * 0.72f)
                        close()
                    }
                    drawPath(
                        path = sheen,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.34f),
                                Color.White.copy(alpha = 0.12f),
                                Color.Transparent
                            ),
                            start = Offset(0f, 0f),
                            end = Offset(w * 0.55f, h * 0.55f)
                        )
                    )
                    // 2 pequeñas muescas plásticas sujetando el folleto a la derecha
                    val tabW = 6.dp.toPx()
                    val tabH = 18.dp.toPx()
                    listOf(h * 0.24f, h * 0.70f).forEach { ty ->
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.65f),
                            topLeft = Offset(w - tabW, ty),
                            size = Size(tabW, tabH),
                            cornerRadius = CornerRadius(3.dp.toPx())
                        )
                    }
                    // 3 gotitas cristalinas sutiles sobre la tapa acrílica
                    drawFrutigerWaterBubble(Offset(w * 0.12f, h * 0.14f), 6.dp.toPx())
                    drawFrutigerWaterBubble(Offset(w * 0.86f, h * 0.84f), 7.5.dp.toPx())
                    drawFrutigerWaterBubble(Offset(w * 0.78f, h * 0.90f), 4.dp.toPx())
                }
            }
        }
    }
}

/**
 * Botón circular cromado con doble aro neón fucsia/cian para Vaporwave Sunset.
 */
@Composable
fun FritoVaporChromeRingButton(
    pinkAccent: Color,
    cyanAccent: Color,
    isPrimary: Boolean,
    sizeDp: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    Box(
        modifier = modifier
            .size(sizeDp)
            .drawBehind {
                val r = minOf(size.width, size.height) / 2f
                val center = Offset(size.width / 2f, size.height / 2f)
                // Resplandor neón exterior
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            (if (isPrimary) pinkAccent else cyanAccent).copy(alpha = if (pressed) 0.55f else 0.36f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = r * 1.48f
                    ),
                    radius = r * 1.48f,
                    center = center
                )
            }
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = if (isPrimary) {
                        listOf(Color(0xFF4A1468), Color(0xFF1F0A38))
                    } else {
                        listOf(Color(0xFF2B1248), Color(0xFF150826))
                    }
                )
            )
            .border(
                width = if (isPrimary) 3.dp else 1.6.dp,
                brush = Brush.linearGradient(
                    if (isPrimary) listOf(Color.White, pinkAccent, Color(0xFFE0B0FF), cyanAccent)
                    else listOf(pinkAccent.copy(alpha = 0.85f), cyanAccent.copy(alpha = 0.85f))
                ),
                shape = CircleShape
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content
    )
}

/**
 * Orbe de Gel Aqua brillante estilo Frutiger Aero (Windows Vista / OS X Aqua / Wii):
 * - Primario (Play/Pause): esfera esmeralda → turquesa con gran cúpula especular blanca arriba
 *   y rebote de luz cáustica aguamarina abajo.
 * - Secundario (Prev/Next): esfera de cristal plateado-celeste brillante.
 */
@Composable
fun FritoFrutigerAquaOrbButton(
    isPrimary: Boolean,
    sizeDp: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    Box(
        modifier = modifier
            .size(sizeDp)
            .drawBehind {
                val r = minOf(size.width, size.height) / 2f
                val center = Offset(size.width / 2f, size.height / 2f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            (if (isPrimary) Color(0xFF18E299) else Color(0xFF56D4FF)).copy(alpha = if (pressed) 0.62f else 0.44f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = r * 1.45f
                    ),
                    radius = r * 1.45f,
                    center = center
                )
            }
            .clip(CircleShape)
            .background(
                if (isPrimary) {
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF39F0A0),
                            Color(0xFF00C2D6),
                            Color(0xFF0076C8)
                        )
                    )
                } else {
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFFFFFFFF),
                            Color(0xFFC5F2FF),
                            Color(0xFF69C9F0)
                        )
                    )
                }
            )
            .drawWithContent {
                drawContent()
                val w = size.width
                val h = size.height
                // Brillo curvo superior tipo cúpula de gel Aqua
                drawOval(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = if (isPrimary) 0.80f else 0.88f),
                        1f to Color.White.copy(alpha = 0.04f)
                    ),
                    topLeft = Offset(w * 0.14f, h * 0.05f),
                    size = Size(w * 0.72f, h * 0.44f)
                )
                // Luz cáustica aguamarina reflejada en el fondo del orbe
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF9EFFF0).copy(alpha = if (isPrimary) 0.58f else 0.42f),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.5f, h * 0.86f),
                        radius = w * 0.40f
                    ),
                    topLeft = Offset(w * 0.18f, h * 0.66f),
                    size = Size(w * 0.64f, h * 0.30f)
                )
            }
            .border(
                width = if (isPrimary) 2.2.dp else 1.5.dp,
                brush = Brush.verticalGradient(
                    listOf(Color.White, Color(0xFF8BE8FF), Color.White.copy(alpha = 0.85f))
                ),
                shape = CircleShape
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content
    )
}
