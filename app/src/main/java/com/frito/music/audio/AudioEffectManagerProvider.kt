package com.frito.music.audio

import android.annotation.SuppressLint
import android.content.Context

object AudioEffectManagerProvider {
    @SuppressLint("StaticFieldLeak")
    @Volatile
    private var equalizerManager: EqualizerManager? = null

    fun getManager(context: Context): EqualizerManager {
        return equalizerManager ?: synchronized(this) {
            equalizerManager ?: EqualizerManager(context.applicationContext).also {
                equalizerManager = it
            }
        }
    }
}
