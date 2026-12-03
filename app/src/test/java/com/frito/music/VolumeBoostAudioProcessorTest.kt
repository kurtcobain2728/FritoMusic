package com.frito.music

import com.frito.music.audio.VolumeBoostAudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class VolumeBoostAudioProcessorTest {

    @Test
    fun computeLinearGain_scalesCorrectlyFor100_150_200() {
        assertEquals(1.0f, VolumeBoostAudioProcessor.computeLinearGain(100), 0.001f)
        val gain150 = VolumeBoostAudioProcessor.computeLinearGain(150)
        val gain200 = VolumeBoostAudioProcessor.computeLinearGain(200)
        assertTrue("150% gain should be noticeably louder (~2.37x), was $gain150", gain150 in 2.1f..2.6f)
        assertTrue("200% gain should be substantially louder than 150% (~5.0x), was $gain200", gain200 > gain150 * 1.8f)
    }

    @Test
    fun softLimit_preventsDigitalClippingAndPreservesSign() {
        // Below knee: linear untouched
        assertEquals(0.4f, VolumeBoostAudioProcessor.softLimit(0.4f, knee = 0.72f), 0.0001f)
        assertEquals(-0.5f, VolumeBoostAudioProcessor.softLimit(-0.5f, knee = 0.72f), 0.0001f)

        // Heavy 200% overdrive: smoothly bounded under 1.0 without wrap/clip
        val highPos = VolumeBoostAudioProcessor.softLimit(4.5f, knee = 0.68f)
        val highNeg = VolumeBoostAudioProcessor.softLimit(-4.5f, knee = 0.68f)
        assertTrue(highPos in 0.85f..0.999f)
        assertTrue(highNeg in -0.999f..-0.85f)
        assertEquals(highPos, abs(highNeg), 0.0001f)
    }
}
