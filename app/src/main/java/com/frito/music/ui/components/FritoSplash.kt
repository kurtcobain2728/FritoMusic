package com.frito.music.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Splash de arranque:
 *  1. El logo aparece con un "pop" suave (escala 0.93 -> 1.0 con rebote) y el halo se enciende.
 *  2. El arcoíris gira un poco mientras tanto.
 *  3. El logo sigue creciendo (zoom hacia el logo) y el splash se desvanece, dejando ver la app.
 *
 * El logo se ve desde el primer frame (no hay pantalla azul vacía): arranca al mismo tamaño
 * que el icono del splash del sistema y hace el "pop" hasta su tamaño final.
 * Se muestra una sola vez por arranque en frío (ver MainActivity).
 */
@Composable
fun FritoSplash(
    ready: Boolean = true,
    onFinished: () -> Unit,
) {
    // Arranca al tamaño del logo del splash del sistema (~0.93) para que no haya salto
    // de tamaño; después hace un "pop" suave hasta 1.0.
    val scale = remember { Animatable(0.93f) }
    val exitAlpha = remember { Animatable(1f) }
    val glow = remember { Animatable(0.2f) }
    val rotation = remember { Animatable(0f) }
    val readyState = rememberUpdatedState(ready)

    LaunchedEffect(Unit) {
        launch { scale.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 240f)) }
        launch { glow.animateTo(1f, tween(450)) }
        launch { rotation.animateTo(40f, tween(700)) }
        delay(720)
        // Esperar a que el contenido de la app esté listo (máx 3 s) para no mostrar el spinner después
        withTimeoutOrNull(3000) {
            while (!readyState.value) delay(50)
        }
        // Zoom hacia el logo mientras aparece la app (como el icono del X expandiéndose)
        launch { scale.animateTo(1.8f, tween(380, easing = FastOutSlowInEasing)) }
        exitAlpha.animateTo(0f, tween(380))
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = exitAlpha.value }
            .background(Color(0xFF111423)),
        contentAlignment = Alignment.Center,
    ) {
        FritoLogo(
            modifier = Modifier
                .size(190.dp)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                },
            glow = glow.value,
            rotation = rotation.value,
        )
    }
}
