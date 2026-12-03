package com.frito.music

import com.frito.music.data.models.LyricLine
import com.frito.music.utils.BestPartDetector
import com.frito.music.utils.BestPartSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BestPartDetectorTest {

    @Test
    fun detectFromLyrics_findsRepeatedChorusWithTitle() {
        val durationMs = 210_000L // 3:30
        val lines = listOf(
            LyricLine(12_000L, "Walking through the quiet night alone"),
            LyricLine(18_000L, "Shadows fading out along the road"),
            LyricLine(25_000L, "Every single word is turning cold"),
            LyricLine(32_000L, "Waiting for the light to take control"),
            // Chorus 1 starts at 58s
            LyricLine(58_000L, "I am not afraid of the dark tonight"),
            LyricLine(62_000L, "From the ashes we will rise and fight"),
            LyricLine(66_000L, "Hold the fire burning in my eyes"),
            LyricLine(70_000L, "Afraid of the dark no more"),
            // Verse 2
            LyricLine(92_000L, "Broken mirrors lying on the floor"),
            LyricLine(99_000L, "Nothing ever felt like this before"),
            // Chorus 2 starts at 128s
            LyricLine(128_000L, "I am not afraid of the dark tonight"),
            LyricLine(132_000L, "From the ashes we will rise and fight"),
            LyricLine(136_000L, "Hold the fire burning in my eyes"),
            LyricLine(140_000L, "Afraid of the dark no more")
        )

        val result = BestPartDetector.detectFromLyrics(
            lines = lines,
            songTitle = "Afraid Of The Dark (Official Video)",
            durationMs = durationMs
        )

        assertNotNull(result)
        assertEquals(BestPartSource.LYRICS_CHORUS, result!!.source)
        // Debe aterrizar justo al inicio del primer estribillo (58_000ms - 350ms lead-in = 57_650ms)
        assertEquals(57_650L, result.timestampMs)
    }

    @Test
    fun musicalHeuristic_returnsReasonableChorusWindow() {
        val result = BestPartDetector.musicalHeuristic(200_000L)
        assertEquals(BestPartSource.MUSICAL_HEURISTIC, result.source)
        assertTrue(result.timestampMs in 55_000L..68_000L)
    }
}
