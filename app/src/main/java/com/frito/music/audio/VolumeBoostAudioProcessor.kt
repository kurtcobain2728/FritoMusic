package com.frito.music.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.tanh

/**
 * Procesador DSP de sobrevolumen en tiempo real (100% -> 150% -> 200%) integrado
 * directamente dentro del AudioSink de ExoPlayer.
 *
 * A diferencia de depender únicamente de android.media.audiofx.LoudnessEnhancer
 * (que muchos fabricantes como Samsung/Xiaomi/Pixel ignoran o limitan por HAL/Dolby),
 * este procesador amplifica las muestras PCM reales antes del mezclador del sistema
 * con un limitador analógico suave (soft-knee tanh) para máxima potencia sin clipping.
 */
@UnstableApi
class VolumeBoostAudioProcessor(
    private val boostPercentProvider: () -> Int
) : BaseAudioProcessor() {

    private var smoothedGain: Float = 1.0f

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT -> inputAudioFormat
            else -> AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val percent = boostPercentProvider().coerceIn(100, 200)
        val targetGain = computeLinearGain(percent)

        // Passthrough bit-exacto cuando está en 100% y la rampa ya convergió
        if (percent <= 100 && abs(smoothedGain - 1.0f) < 0.002f) {
            smoothedGain = 1.0f
            val out = replaceOutputBuffer(remaining)
            out.put(inputBuffer)
            out.flip()
            return
        }

        val knee = if (percent > 150) 0.68f else 0.75f
        val encoding = inputAudioFormat.encoding

        if (encoding == C.ENCODING_PCM_16BIT) {
            val sampleCount = remaining / 2
            val alignedBytes = sampleCount * 2
            val out = replaceOutputBuffer(alignedBytes)
            val step = if (sampleCount > 0) (targetGain - smoothedGain) / sampleCount.coerceAtMost(512) else 0f
            var g = smoothedGain

            for (i in 0 until sampleCount) {
                if (i < 512) g += step else g = targetGain
                val raw = inputBuffer.short.toFloat() / 32768.0f
                val boosted = softLimit(raw * g, knee)
                val pcm16 = (boosted * 32767.0f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                out.putShort(pcm16)
            }
            if (inputBuffer.hasRemaining()) {
                inputBuffer.position(inputBuffer.limit())
            }
            smoothedGain = targetGain
            out.flip()
        } else if (encoding == C.ENCODING_PCM_FLOAT) {
            val sampleCount = remaining / 4
            val alignedBytes = sampleCount * 4
            val out = replaceOutputBuffer(alignedBytes)
            val step = if (sampleCount > 0) (targetGain - smoothedGain) / sampleCount.coerceAtMost(512) else 0f
            var g = smoothedGain

            for (i in 0 until sampleCount) {
                if (i < 512) g += step else g = targetGain
                val raw = inputBuffer.float
                val boosted = softLimit(raw * g, knee)
                out.putFloat(boosted)
            }
            if (inputBuffer.hasRemaining()) {
                inputBuffer.position(inputBuffer.limit())
            }
            smoothedGain = targetGain
            out.flip()
        } else {
            val out = replaceOutputBuffer(remaining)
            out.put(inputBuffer)
            out.flip()
        }
    }

    override fun onFlush() {
        smoothedGain = computeLinearGain(boostPercentProvider().coerceIn(100, 200))
    }

    override fun onReset() {
        smoothedGain = 1.0f
    }

    companion object {
        /**
         * Curva perceptual real:
         * - 100% -> 1.00x (0.0 dB)
         * - 125% -> 1.54x (+3.75 dB)
         * - 150% -> 2.37x (+7.5 dB)
         * - 200% -> 5.01x (+14.0 dB con limitador suave)
         */
        fun computeLinearGain(percent: Int): Float {
            if (percent <= 100) return 1.0f
            val normalized = (percent - 100).coerceIn(0, 100) / 100.0
            val db = if (normalized <= 0.5) {
                normalized * 15.0 // 150% -> +7.5 dB
            } else {
                7.5 + (normalized - 0.5) * 13.0 // 200% -> +14.0 dB
            }
            return 10.0.pow(db / 20.0).toFloat()
        }

        /**
         * Limitador analógico suave (soft-knee tanh) que conserva el punch y evita
         * distorsión digital brusca incluso al 200%.
         */
        fun softLimit(sample: Float, knee: Float = 0.72f): Float {
            val absVal = abs(sample)
            if (absVal <= knee) return sample
            val headroom = (1.0f - knee).coerceAtLeast(0.05f)
            val excess = (absVal - knee) / headroom
            val limited = knee + headroom * tanh(excess.toDouble()).toFloat() * 0.992f
            return if (sample >= 0f) limited else -limited
        }
    }
}
