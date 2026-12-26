package com.frito.music.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate

/**
 * Logo de FritoMusic dibujado con código (vectorial): disco/vinilo oscuro con un
 * círculo arcoíris en el centro y el agujero con aro blanco.
 *
 * Misma geometría y colores que el icono de la app, pero nítido a cualquier tamaño.
 */
@Composable
fun FritoLogo(
    modifier: Modifier = Modifier,
    glow: Float = 1f,
    rotation: Float = 0f,
) {
    Canvas(modifier = modifier) {
        val c = center
        val r = size.minDimension / 2f

        // Disco (vinilo)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF1E1F27), Color(0xFF12131A)),
                center = c,
                radius = r * 0.9f,
            ),
            radius = r * 0.9f,
            center = c,
        )

        // Anillo exterior
        drawCircle(
            color = Color(0xFF2E3340),
            radius = r * 0.875f,
            center = c,
            style = Stroke(width = r * 0.028f),
        )

        // Halo suave alrededor del círculo arcoíris
        if (glow > 0f) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFFFFFF).copy(alpha = 0.22f * glow.coerceIn(0f, 1f)),
                        Color.Transparent,
                    ),
                    center = c,
                    radius = r * 0.54f,
                ),
                radius = r * 0.54f,
                center = c,
            )
        }

        // Círculo arcoíris (gradiente sweep, mismo orden que el icono)
        val rainbow = listOf(
            Color(0xFFA15BF2),
            Color(0xFFE45DDE),
            Color(0xFFF95BAE),
            Color(0xFFFD6F70),
            Color(0xFFFC9F53),
            Color(0xFFFED858),
            Color(0xFFC2E36D),
            Color(0xFF6CE599),
            Color(0xFF3BE0C7),
            Color(0xFF41D9E2),
            Color(0xFF4CABEF),
            Color(0xFF676DF4),
            Color(0xFFA15BF2),
        )
        rotate(degrees = rotation, pivot = c) {
            drawCircle(
                brush = Brush.sweepGradient(colors = rainbow, center = c),
                radius = r * 0.4f,
                center = c,
            )
        }

        // Aro oscuro alrededor del agujero
        drawCircle(color = Color(0xFF070A10), radius = r * 0.117f, center = c)

        // Aro blanco
        drawCircle(
            color = Color(0xFFAFAFB7),
            radius = r * 0.088f,
            center = c,
            style = Stroke(width = r * 0.021f),
        )

        // Agujero central
        drawCircle(color = Color(0xFF0C0F19), radius = r * 0.07f, center = c)
    }
}
