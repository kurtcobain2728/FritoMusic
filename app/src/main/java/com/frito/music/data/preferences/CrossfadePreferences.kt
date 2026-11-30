package com.frito.music.data.preferences

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CrossfadeConfig(
    val enabled: Boolean = false,
    val durationSeconds: Int = 4,
    val applyToOffline: Boolean = true,
    val applyToOnline: Boolean = true
)

object CrossfadePreferences {
    private const val PREFS_NAME = "frito_crossfade_prefs"
    private const val KEY_ENABLED = "crossfade_enabled"
    private const val KEY_DURATION = "crossfade_duration"
    private const val KEY_OFFLINE = "crossfade_offline"
    private const val KEY_ONLINE = "crossfade_online"

    @Volatile
    private var _configFlow: MutableStateFlow<CrossfadeConfig>? = null

    private fun getPrefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun readConfig(prefs: SharedPreferences): CrossfadeConfig {
        return CrossfadeConfig(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            durationSeconds = prefs.getInt(KEY_DURATION, 4).coerceIn(1, 12),
            applyToOffline = prefs.getBoolean(KEY_OFFLINE, true),
            applyToOnline = prefs.getBoolean(KEY_ONLINE, true)
        )
    }

    fun configFlow(context: Context): StateFlow<CrossfadeConfig> {
        val existing = _configFlow
        if (existing != null) return existing.asStateFlow()
        synchronized(this) {
            val again = _configFlow
            if (again != null) return again.asStateFlow()
            val flow = MutableStateFlow(readConfig(getPrefs(context)))
            _configFlow = flow
            return flow.asStateFlow()
        }
    }

    private fun updateFlow(transform: (CrossfadeConfig) -> CrossfadeConfig) {
        _configFlow?.let { it.value = transform(it.value) }
    }

    fun isEnabled(context: Context): Boolean {
        return configFlow(context).value.enabled
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        updateFlow { it.copy(enabled = enabled) }
    }

    fun getDurationSeconds(context: Context): Int {
        return configFlow(context).value.durationSeconds
    }

    fun setDurationSeconds(context: Context, duration: Int) {
        val clamped = duration.coerceIn(1, 12)
        getPrefs(context).edit().putInt(KEY_DURATION, clamped).apply()
        updateFlow { it.copy(durationSeconds = clamped) }
    }

    fun isApplyToOffline(context: Context): Boolean {
        return configFlow(context).value.applyToOffline
    }

    fun setApplyToOffline(context: Context, apply: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_OFFLINE, apply).apply()
        updateFlow { it.copy(applyToOffline = apply) }
    }

    fun isApplyToOnline(context: Context): Boolean {
        return configFlow(context).value.applyToOnline
    }

    fun setApplyToOnline(context: Context, apply: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_ONLINE, apply).apply()
        updateFlow { it.copy(applyToOnline = apply) }
    }
}
