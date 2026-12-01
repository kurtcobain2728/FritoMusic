package com.frito.music.data.preferences

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

enum class VideoCanvasMode(
    val key: String,
    val title: String,
    val subtitle: String
) {
    ALWAYS("always", "Siempre", "Muestra el video automáticamente en Wi-Fi y datos móviles"),
    WIFI_ONLY("wifi_only", "Solo Wi-Fi", "Ahorra datos móviles: activa el video solo en Wi-Fi"),
    MANUAL("manual", "Solo manual", "Empieza siempre con carátula; activa video tocando el botón");

    companion object {
        fun fromKey(key: String?): VideoCanvasMode = entries.firstOrNull { it.key == key } ?: ALWAYS
    }
}

enum class VideoCanvasQuality(
    val key: String,
    val title: String,
    val subtitle: String,
    val maxHeight: Int
) {
    AUTO("auto", "Automático", "Detecta tu red (Wi-Fi → 1080p, 4G/5G → 720p, red lenta → 480p)", 1080),
    P1080("1080", "1080p Full HD", "Máxima nitidez para Video Canvas", 1080),
    P720("720", "720p HD", "Excelente calidad con consumo equilibrado", 720),
    P480("480", "480p Estándar", "Carga ultrarrápida y mínimo consumo de datos", 480);

    companion object {
        fun fromKey(key: String?): VideoCanvasQuality = entries.firstOrNull { it.key == key } ?: AUTO
    }
}

/**
 * Preferencias centralizadas de comportamiento inteligente de reproducción, video,
 * reconexión Stream↔Offline, actualizaciones automáticas y metadatos.
 */
object AppBehaviorPreferences {
    private const val PREFS_NAME = "frito_behavior_prefs"

    private const val KEY_AUTOPLAY_ENABLED = "autoplay_enabled"
    private const val KEY_AUTO_RESUME_STREAM = "auto_resume_stream_on_reconnect"
    private const val KEY_PRELOAD_FULL_WIFI = "preload_full_track_wifi"
    private const val KEY_VIDEO_CANVAS_MODE = "video_canvas_mode"
    private const val KEY_VIDEO_CANVAS_QUALITY = "video_canvas_quality"
    private const val KEY_LAST_UPDATE_CHECK_MS = "last_update_check_ms"
    private const val KEY_DISMISSED_UPDATE_VERSION = "dismissed_update_version"
    private const val KEY_YT_LOGIN_TIP_DISMISSED = "yt_login_tip_dismissed"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isAutoplayEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOPLAY_ENABLED, true)

    fun setAutoplayEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTOPLAY_ENABLED, enabled).apply()
    }

    fun isAutoResumeStreamOnReconnect(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_RESUME_STREAM, false)

    fun setAutoResumeStreamOnReconnect(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_RESUME_STREAM, enabled).apply()
    }

    fun isPreloadFullTrackOnWifi(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PRELOAD_FULL_WIFI, true)

    fun setPreloadFullTrackOnWifi(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PRELOAD_FULL_WIFI, enabled).apply()
    }

    fun getVideoCanvasMode(context: Context): VideoCanvasMode =
        VideoCanvasMode.fromKey(prefs(context).getString(KEY_VIDEO_CANVAS_MODE, VideoCanvasMode.ALWAYS.key))

    fun setVideoCanvasMode(context: Context, mode: VideoCanvasMode) {
        prefs(context).edit().putString(KEY_VIDEO_CANVAS_MODE, mode.key).apply()
    }

    fun getVideoCanvasQuality(context: Context): VideoCanvasQuality =
        VideoCanvasQuality.fromKey(prefs(context).getString(KEY_VIDEO_CANVAS_QUALITY, VideoCanvasQuality.AUTO.key))

    fun setVideoCanvasQuality(context: Context, quality: VideoCanvasQuality) {
        prefs(context).edit().putString(KEY_VIDEO_CANVAS_QUALITY, quality.key).apply()
    }

    /**
     * Resuelve la altura máxima de video efectiva según la preferencia del usuario
     * y el estado actual de la red (cuando está en modo Automático).
     */
    fun resolveEffectiveVideoMaxHeight(context: Context): Int {
        return when (val pref = getVideoCanvasQuality(context)) {
            VideoCanvasQuality.P1080 -> 1080
            VideoCanvasQuality.P720 -> 720
            VideoCanvasQuality.P480 -> 480
            VideoCanvasQuality.AUTO -> detectRecommendedVideoHeight(context)
        }
    }

    fun isOnWifi(context: Context): Boolean {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    fun hasInternetConnection(context: Context): Boolean {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun detectRecommendedVideoHeight(context: Context): Int {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return 720
        val network = cm.activeNetwork ?: return 480
        val caps = cm.getNetworkCapabilities(network) ?: return 720
        val downKbps = caps.linkDownstreamBandwidthKbps
        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)

        return when {
            isWifi && (downKbps <= 0 || downKbps >= 8_000) -> 1080
            isWifi && downKbps >= 3_000 -> 720
            !isWifi && downKbps >= 15_000 -> 720
            !isWifi && downKbps in 1..4_000 -> 480
            isWifi -> 480
            else -> 720
        }
    }

    fun shouldAutoStartVideoCanvas(context: Context): Boolean {
        return when (getVideoCanvasMode(context)) {
            VideoCanvasMode.ALWAYS -> true
            VideoCanvasMode.WIFI_ONLY -> isOnWifi(context)
            VideoCanvasMode.MANUAL -> false
        }
    }

    fun getVideoCanvasSummary(context: Context): String {
        val mode = getVideoCanvasMode(context)
        val quality = getVideoCanvasQuality(context)
        return "${quality.title} • ${mode.title}"
    }

    fun shouldRunAutoUpdateCheck(context: Context, intervalMs: Long = 12L * 60L * 60L * 1000L): Boolean {
        val last = prefs(context).getLong(KEY_LAST_UPDATE_CHECK_MS, 0L)
        return (System.currentTimeMillis() - last) >= intervalMs
    }

    fun markAutoUpdateCheckRun(context: Context) {
        prefs(context).edit().putLong(KEY_LAST_UPDATE_CHECK_MS, System.currentTimeMillis()).apply()
    }

    fun getDismissedUpdateVersion(context: Context): String? =
        prefs(context).getString(KEY_DISMISSED_UPDATE_VERSION, null)

    fun setDismissedUpdateVersion(context: Context, version: String?) {
        prefs(context).edit().putString(KEY_DISMISSED_UPDATE_VERSION, version).apply()
    }

    fun isYtLoginTipDismissed(context: Context): Boolean =
        prefs(context).getBoolean(KEY_YT_LOGIN_TIP_DISMISSED, false)

    fun setYtLoginTipDismissed(context: Context, dismissed: Boolean) {
        prefs(context).edit().putBoolean(KEY_YT_LOGIN_TIP_DISMISSED, dismissed).apply()
    }
}
