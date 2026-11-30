package com.frito.music.audio

import android.content.Context
import android.media.audiofx.Equalizer
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class EqBand(
    val index: Short,
    val centerFreqHz: Int,
    val minLevel: Short,
    val maxLevel: Short,
    val currentLevel: Short
)

data class EqPreset(
    val index: Short,
    val name: String
)

class EqualizerManager(context: Context) {
    private var equalizer: Equalizer? = null
    private val prefs = context.applicationContext.getSharedPreferences("equalizer_prefs", Context.MODE_PRIVATE)

    private val _isEnabled = MutableStateFlow(prefs.getBoolean("is_enabled", false))
    val isEnabled = _isEnabled.asStateFlow()

    private val _bands = MutableStateFlow<List<EqBand>>(emptyList())
    val bands = _bands.asStateFlow()

    private val _presets = MutableStateFlow<List<EqPreset>>(emptyList())
    val presets = _presets.asStateFlow()

    private val _selectedPreset = MutableStateFlow(prefs.getInt("selected_preset", -1).toShort())
    val selectedPreset = _selectedPreset.asStateFlow()

    @Synchronized
    fun attachAudioSession(audioSessionId: Int) {
        if (audioSessionId <= 0) return
        release()
        try {
            val eq = Equalizer(0, audioSessionId)
            equalizer = eq
            eq.enabled = _isEnabled.value

            val numBands = eq.numberOfBands
            val bandLevelRange = eq.bandLevelRange
            val minLvl = bandLevelRange[0]
            val maxLvl = bandLevelRange[1]

            val numPresets = eq.numberOfPresets
            val newPresets = (0 until numPresets).map { i ->
                EqPreset(i.toShort(), eq.getPresetName(i.toShort()))
            }
            val allPresets = buildList {
                add(EqPreset(-1, "Personalizado"))
                addAll(newPresets)
            }
            _presets.value = allPresets

            val currentPreset = _selectedPreset.value
            val useNativePreset = currentPreset >= 0 && currentPreset < numPresets
            if (useNativePreset) {
                runCatching { eq.usePreset(currentPreset) }
            }

            val newBands = (0 until numBands).map { i ->
                val idx = i.toShort()
                val centerFreq = eq.getCenterFreq(idx) / 1000
                val hardwareLevel = eq.getBandLevel(idx)
                val targetLevel = if (useNativePreset) {
                    hardwareLevel
                } else {
                    prefs.getInt("band_$idx", hardwareLevel.toInt())
                        .toShort()
                        .coerceIn(minLvl, maxLvl)
                        .also { saved -> runCatching { eq.setBandLevel(idx, saved) } }
                }

                EqBand(
                    index = idx,
                    centerFreqHz = centerFreq,
                    minLevel = minLvl,
                    maxLevel = maxLvl,
                    currentLevel = targetLevel
                )
            }
            _bands.value = newBands
        } catch (e: Exception) {
            Log.w("EqualizerManager", "No se pudo adjuntar ecualizador a sesión $audioSessionId: ${e.message}")
            release()
        }
    }

    @Synchronized
    fun release() {
        runCatching { equalizer?.release() }
        equalizer = null
    }

    @Synchronized
    fun setEnabled(enabled: Boolean) {
        _isEnabled.value = enabled
        runCatching { equalizer?.enabled = enabled }
        prefs.edit().putBoolean("is_enabled", enabled).apply()
    }

    @Synchronized
    fun setBandLevel(bandIndex: Short, level: Short) {
        val currentBand = _bands.value.firstOrNull { it.index == bandIndex }
        val clampedLevel = if (currentBand != null) {
            level.coerceIn(currentBand.minLevel, currentBand.maxLevel)
        } else {
            level
        }
        runCatching { equalizer?.setBandLevel(bandIndex, clampedLevel) }
        val updatedBands = _bands.value.map {
            if (it.index == bandIndex) it.copy(currentLevel = clampedLevel) else it
        }
        _bands.value = updatedBands
        _selectedPreset.value = (-1).toShort()
        prefs.edit()
            .putInt("band_$bandIndex", clampedLevel.toInt())
            .putInt("selected_preset", -1)
            .apply()
    }

    @Synchronized
    fun usePreset(presetIndex: Short) {
        if (presetIndex.toInt() < 0) return
        val eq = equalizer ?: return
        val numPresets = runCatching { eq.numberOfPresets }.getOrDefault(0.toShort())
        if (presetIndex >= numPresets) return

        val applied = runCatching { eq.usePreset(presetIndex) }.isSuccess
        if (!applied) return

        _selectedPreset.value = presetIndex
        val editor = prefs.edit().putInt("selected_preset", presetIndex.toInt())

        val updatedBands = _bands.value.map { band ->
            val level = runCatching { eq.getBandLevel(band.index) }.getOrDefault(band.currentLevel)
            editor.putInt("band_${band.index}", level.toInt())
            band.copy(currentLevel = level)
        }
        editor.apply()
        _bands.value = updatedBands
    }
}
