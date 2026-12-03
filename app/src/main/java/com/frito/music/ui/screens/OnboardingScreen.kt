package com.frito.music.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.frito.music.ui.theme.AppAnimations
import com.frito.music.ui.theme.LocalAppColors
import kotlinx.coroutines.launch

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OnboardingScreen(
    onFinish: () -> Unit,
    onRequestYouTubeLogin: () -> Unit = {},
    jumpToFinalTrigger: Int = 0
) {
    val totalPages = 7
    val pagerState = rememberPagerState(pageCount = { totalPages })
    val coroutineScope = rememberCoroutineScope()
    val appColors = LocalAppColors.current

    LaunchedEffect(jumpToFinalTrigger) {
        if (jumpToFinalTrigger > 0) {
            pagerState.animateScrollToPage(totalPages - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appColors.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = false,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) { page ->
            when (page) {
                0 -> WelcomePage(
                    onNext = { coroutineScope.launch { pagerState.animateScrollToPage(1) } }
                )
                1 -> NotificationPermissionPage(
                    onNext = { coroutineScope.launch { pagerState.animateScrollToPage(2) } }
                )
                2 -> StoragePermissionPage(
                    onNext = { coroutineScope.launch { pagerState.animateScrollToPage(3) } }
                )
                3 -> ManageStoragePermissionPage(
                    isActive = pagerState.currentPage == 3,
                    onNext = { coroutineScope.launch { pagerState.animateScrollToPage(4) } }
                )
                4 -> BatteryOptimizationPermissionPage(
                    isActive = pagerState.currentPage == 4,
                    onNext = { coroutineScope.launch { pagerState.animateScrollToPage(5) } }
                )
                5 -> YouTubeLoginRecommendationPage(
                    onLogin = { onRequestYouTubeLogin() },
                    onSkip = { coroutineScope.launch { pagerState.animateScrollToPage(6) } }
                )
                6 -> FinalPage(onFinish = onFinish)
            }
        }
        
        // Indicador de Paginación (ancho animado: 8dp ↔ 24dp)
        Row(
            modifier = Modifier
                .padding(bottom = 32.dp, top = 16.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            repeat(totalPages) { iteration ->
                val isSelected = pagerState.currentPage == iteration
                val color by animateColorAsState(
                    targetValue = if (isSelected) appColors.accent else appColors.textSecondary.copy(alpha = 0.5f),
                    animationSpec = tween(AppAnimations.DURATION_MEDIUM),
                    label = "dotColor_$iteration"
                )
                val width by animateDpAsState(
                    targetValue = if (isSelected) 24.dp else 8.dp,
                    animationSpec = tween(AppAnimations.DURATION_MEDIUM),
                    label = "dotWidth_$iteration"
                )
                Box(
                    modifier = Modifier
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(color)
                        .height(8.dp)
                        .width(width)
                )
            }
        }
    }
}

@Composable
fun WelcomePage(onNext: () -> Unit) {
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val scale by infiniteTransition.animateFloat(
        initialValue = 0.9f,
        targetValue = 1.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )
    val appColors = LocalAppColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Filled.LibraryMusic,
            contentDescription = null,
            tint = appColors.accent,
            modifier = Modifier
                .size(120.dp)
                .scale(scale)
        )
        Spacer(modifier = Modifier.height(48.dp))
        Text(
            text = "Bienvenido a Frito Music",
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            color = appColors.textPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Aquí escucharás música a tu gusto, sin límites. \nSiente el ritmo y descubre nuevas melodías.",
            fontSize = 16.sp,
            color = appColors.textSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(56.dp))
        Button(
            onClick = onNext,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = appColors.accent)
        ) {
            Text(
                text = "Siguiente",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = com.frito.music.ui.theme.textColorForBackground(appColors.accent)
            )
        }
    }
}

@Composable
fun NotificationPermissionPage(onNext: () -> Unit) {
    var permissionGranted by remember { mutableStateOf(false) }
    
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { isGranted -> 
            permissionGranted = isGranted
            if (isGranted) onNext()
        }
    )

    PermissionPageContent(
        icon = Icons.Filled.NotificationsActive,
        title = "No te pierdas nada",
        description = "Necesitamos acceso a las notificaciones para mostrarte la barra de reproducción mientras estás en otras aplicaciones y el progreso de tus descargas.",
        buttonText = if (permissionGranted) "Permiso Concedido" else "Conceder Permiso",
        isGranted = permissionGranted,
        onRequest = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                permissionGranted = true
                onNext()
            }
        },
        onSkip = onNext
    )
}

@Composable
fun StoragePermissionPage(onNext: () -> Unit) {
    var permissionGranted by remember { mutableStateOf(false) }
    
    val permissionString = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { isGranted -> 
            permissionGranted = isGranted
            if (isGranted) onNext()
        }
    )

    PermissionPageContent(
        icon = Icons.Filled.FolderSpecial,
        title = "Acceso a tu Música",
        description = "Para reproducir las canciones que tienes guardadas en tu dispositivo y poder guardar las nuevas descargas de Frito Music.",
        buttonText = if (permissionGranted) "Permiso Concedido" else "Conceder Permiso",
        isGranted = permissionGranted,
        onRequest = { launcher.launch(permissionString) },
        onSkip = onNext
    )
}

@Composable
fun ManageStoragePermissionPage(
    isActive: Boolean,
    onNext: () -> Unit
) {
    val context = LocalContext.current
    fun checkPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    var permissionGranted by remember { mutableStateOf(checkPermission()) }
    var hasRequestedSettings by remember { mutableStateOf(false) }
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, isActive) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                val granted = checkPermission()
                permissionGranted = granted
                if (isActive && hasRequestedSettings && granted) {
                    hasRequestedSettings = false
                    onNext()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val legacyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { isGranted ->
            permissionGranted = isGranted
            if (isGranted) onNext()
        }
    )

    PermissionPageContent(
        icon = Icons.Filled.CloudDownload,
        title = "Carpeta FritoMusic",
        description = "Permite guardar y organizar directamente tus canciones descargadas en la carpeta FritoMusic de tu almacenamiento principal.",
        buttonText = if (permissionGranted) "Continuar" else "Conceder Acceso a Almacenamiento",
        isGranted = permissionGranted,
        onRequest = {
            if (permissionGranted) {
                onNext()
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                hasRequestedSettings = true
                try {
                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                    context.startActivity(intent)
                } catch (e: Exception) {
                    val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                    context.startActivity(intent)
                }
            } else {
                legacyLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        },
        onSkip = onNext
    )
}

@Composable
fun FinalPage(onFinish: () -> Unit) {
    val infiniteTransition = rememberInfiniteTransition(label = "float")
    val offsetY by infiniteTransition.animateFloat(
        initialValue = -10f,
        targetValue = 10f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "float_y"
    )
    val appColors = LocalAppColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Filled.RocketLaunch,
            contentDescription = null,
            tint = appColors.accent,
            modifier = Modifier
                .size(100.dp)
                .offset(y = offsetY.dp)
        )
        Spacer(modifier = Modifier.height(48.dp))
        Text(
            text = "¡Todo listo!",
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            color = appColors.textPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Frito Music está preparado para darte la mejor experiencia musical.",
            fontSize = 16.sp,
            color = appColors.textSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(64.dp))
        
        Button(
            onClick = onFinish,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = appColors.accent)
        ) {
            Text(
                text = "Comenzar",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = com.frito.music.ui.theme.textColorForBackground(appColors.accent)
            )
        }
    }
}

@Composable
fun BatteryOptimizationPermissionPage(
    isActive: Boolean,
    onNext: () -> Unit
) {
    val context = LocalContext.current
    fun isBatteryUnrestricted(): Boolean {
        val pm = context.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
        return pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
    }

    var granted by remember { mutableStateOf(isBatteryUnrestricted()) }
    var hasRequested by remember { mutableStateOf(false) }
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, isActive) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                val ok = isBatteryUnrestricted()
                granted = ok
                if (isActive && hasRequested) {
                    hasRequested = false
                    if (ok) onNext()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    PermissionPageContent(
        icon = Icons.Filled.BatteryChargingFull,
        title = "Evitar cortes en pantalla bloqueada",
        description = "Permite que Frito Music funcione sin restricciones de batería para que las canciones sigan cambiando automáticamente incluso con el teléfono bloqueado.",
        buttonText = if (granted) "Sin restricciones • Continuar" else "Permitir sin restricciones",
        isGranted = granted,
        onRequest = {
            if (granted) {
                onNext()
            } else {
                hasRequested = true
                val intents = listOf(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:${context.packageName}")
                    },
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    }
                )
                for (intent in intents) {
                    try {
                        context.startActivity(intent)
                        break
                    } catch (_: Exception) {}
                }
            }
        },
        onSkip = onNext
    )
}

@Composable
fun YouTubeLoginRecommendationPage(
    onLogin: () -> Unit,
    onSkip: () -> Unit
) {
    val isLoggedIn by com.frito.music.data.repository.YouTubeLoginManager.isLoggedIn.collectAsState()
    PermissionPageContent(
        icon = Icons.Filled.PlayCircle,
        title = "Iniciar sesión para escuchar música por streaming",
        description = "Conecta tu cuenta si deseas reproducir música en streaming y sincronizar tus listas y favoritos.\n\nNo nos hacemos responsables por el uso que los usuarios le den a la app ni a las plataformas externas. No es obligatorio iniciar sesión para usar la aplicación.",
        buttonText = if (isLoggedIn) "Cuenta conectada" else "Iniciar sesión",
        isGranted = isLoggedIn,
        onRequest = onLogin,
        onSkip = onSkip
    )
}

@Composable
fun PermissionPageContent(
    icon: ImageVector,
    title: String,
    description: String,
    buttonText: String,
    isGranted: Boolean,
    onRequest: () -> Unit,
    onSkip: () -> Unit
) {
    val appColors = LocalAppColors.current
    
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(120.dp)
                .background(
                    if (isGranted) Color(0xFF4CAF50).copy(alpha = 0.2f) 
                    else appColors.accent.copy(alpha = 0.1f),
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isGranted) Icons.Filled.CheckCircle else icon,
                contentDescription = null,
                tint = if (isGranted) Color(0xFF4CAF50) else appColors.accent,
                modifier = Modifier.size(64.dp)
            )
        }
        
        Spacer(modifier = Modifier.height(48.dp))
        
        Text(
            text = title,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = appColors.textPrimary,
            textAlign = TextAlign.Center
        )
        
        Spacer(modifier = Modifier.height(16.dp))
        
        Text(
            text = description,
            fontSize = 16.sp,
            color = appColors.textSecondary,
            textAlign = TextAlign.Center
        )
        
        Spacer(modifier = Modifier.height(48.dp))
        
        Button(
            onClick = {
                if (isGranted) {
                    onSkip()
                } else {
                    onRequest()
                }
            },
            enabled = true,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isGranted) Color(0xFF4CAF50) else appColors.accent
            )
        ) {
            Text(
                text = buttonText,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = if (isGranted) Color.White else com.frito.music.ui.theme.textColorForBackground(appColors.accent)
            )
        }
        
        Spacer(modifier = Modifier.height(16.dp))
        
        TextButton(onClick = onSkip) {
            Text("Omitir por ahora", color = appColors.textSecondary)
        }
    }
}
