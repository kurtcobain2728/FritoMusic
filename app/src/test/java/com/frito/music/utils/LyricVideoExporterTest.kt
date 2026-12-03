package com.frito.music.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricVideoExporterTest {

    @Test
    fun isRemoteOrVirtualAudioPath_detectsHttpFritoStreamAndMissingLocalPath() {
        assertTrue(LyricVideoExporter.isRemoteOrVirtualAudioPath("http://example.com/a.mp3", null))
        assertTrue(LyricVideoExporter.isRemoteOrVirtualAudioPath("https://rr1---sn.googlevideo.com/videoplayback", null))
        assertTrue(LyricVideoExporter.isRemoteOrVirtualAudioPath("HTTPS://rr1---sn.googlevideo.com/videoplayback", null))
        assertTrue(LyricVideoExporter.isRemoteOrVirtualAudioPath("fritostream://dQw4w9WgXcQ", null))
        assertTrue(LyricVideoExporter.isRemoteOrVirtualAudioPath("", "dQw4w9WgXcQ"))
        assertTrue(LyricVideoExporter.isRemoteOrVirtualAudioPath("   ", "dQw4w9WgXcQ"))

        assertFalse(LyricVideoExporter.isRemoteOrVirtualAudioPath("", null))
        assertFalse(LyricVideoExporter.isRemoteOrVirtualAudioPath("/storage/emulated/0/Music/track.mp3", "dQw4w9WgXcQ"))
        assertFalse(LyricVideoExporter.isRemoteOrVirtualAudioPath("content://media/external/audio/media/42", null))
        assertFalse(LyricVideoExporter.isRemoteOrVirtualAudioPath("file:///sdcard/Music/track.flac", null))
    }

    @Test
    fun extractVideoIdFromSource_prefersExplicitIdThenFritoStreamUri() {
        assertEquals(
            "abc123XYZ",
            LyricVideoExporter.extractVideoIdFromSource("fritostream://ignored", "abc123XYZ")
        )
        assertEquals(
            "dQw4w9WgXcQ",
            LyricVideoExporter.extractVideoIdFromSource("fritostream://dQw4w9WgXcQ", null)
        )
        assertEquals(
            "dQw4w9WgXcQ",
            LyricVideoExporter.extractVideoIdFromSource("fritostream://dQw4w9WgXcQ?t=10", " ")
        )
        assertNull(LyricVideoExporter.extractVideoIdFromSource("/storage/emulated/0/Music/song.m4a", null))
        assertNull(LyricVideoExporter.extractVideoIdFromSource("fritostream://", null))
    }

    @Test
    fun buildYoutubeBoundedRangeHeader_returnsRangeOnlyForYoutubeMediaHostsWithClen() {
        assertEquals(
            "bytes=0-12344",
            LyricVideoExporter.buildYoutubeBoundedRangeHeader(
                "https://rr3---sn-4g5e6ns7.googlevideo.com/videoplayback?itag=251&clen=12345&dur=180"
            )
        )
        assertNull(
            LyricVideoExporter.buildYoutubeBoundedRangeHeader(
                "https://rr3---sn-4g5e6ns7.googlevideo.com/videoplayback?itag=251&dur=180"
            )
        )
        assertNull(
            LyricVideoExporter.buildYoutubeBoundedRangeHeader(
                "https://rr3---sn-4g5e6ns7.googlevideo.com/videoplayback?itag=251&clen=0"
            )
        )
        assertNull(
            LyricVideoExporter.buildYoutubeBoundedRangeHeader(
                "https://cdn.example.com/audio.m4a?clen=12345"
            )
        )
    }

    @Test
    fun argbToYuv420DirtyRect_updatesOnlyDirtyRegionWithExactBt601Values() {
        val frameW = 8
        val frameH = 8
        val outY = ByteArray(frameW * frameH) { 16.toByte() }
        val outU = ByteArray((frameW / 2) * (frameH / 2)) { 128.toByte() }
        val outV = ByteArray((frameW / 2) * (frameH / 2)) { 128.toByte() }

        val dirtyLeft = 2
        val dirtyTop = 2
        val dirtyW = 4
        val dirtyH = 4
        val dirtyPixels = IntArray(dirtyW * dirtyH) { idx ->
            val dy = idx / dirtyW
            if (dy < 2) 0xFFFFFFFF.toInt() else 0xFFFF0000.toInt()
        }

        LyricVideoExporter.argbToYuv420DirtyRect(
            dirtyPixels = dirtyPixels,
            dirtyLeft = dirtyLeft,
            dirtyTop = dirtyTop,
            dirtyWidth = dirtyW,
            dirtyHeight = dirtyH,
            frameWidth = frameW,
            outY = outY,
            outU = outU,
            outV = outV
        )

        // Píxeles fuera del rectángulo sucio deben mantenerse en negro limitado (16, 128, 128)
        assertEquals(16, outY[0].toInt() and 0xFF)
        assertEquals(16, outY[7 * frameW + 7].toInt() and 0xFF)
        assertEquals(128, outU[0].toInt() and 0xFF)
        assertEquals(128, outV[0].toInt() and 0xFF)
        assertEquals(128, outU[3 * 4 + 3].toInt() and 0xFF)
        assertEquals(128, outV[3 * 4 + 3].toInt() and 0xFF)

        // Mitad superior del dirty rect: blanco -> Y=235, U=128, V=128
        for (fy in 2..3) {
            for (fx in 2..5) {
                assertEquals(235, outY[fy * frameW + fx].toInt() and 0xFF)
            }
        }
        assertEquals(128, outU[(2 / 2) * 4 + (2 / 2)].toInt() and 0xFF)
        assertEquals(128, outV[(2 / 2) * 4 + (2 / 2)].toInt() and 0xFF)
        assertEquals(128, outU[(2 / 2) * 4 + (4 / 2)].toInt() and 0xFF)
        assertEquals(128, outV[(2 / 2) * 4 + (4 / 2)].toInt() and 0xFF)

        // Mitad inferior del dirty rect: rojo puro -> Y=82, U=90, V=240
        for (fy in 4..5) {
            for (fx in 2..5) {
                assertEquals(82, outY[fy * frameW + fx].toInt() and 0xFF)
            }
        }
        assertEquals(90, outU[(4 / 2) * 4 + (2 / 2)].toInt() and 0xFF)
        assertEquals(240, outV[(4 / 2) * 4 + (2 / 2)].toInt() and 0xFF)
        assertEquals(90, outU[(4 / 2) * 4 + (4 / 2)].toInt() and 0xFF)
        assertEquals(240, outV[(4 / 2) * 4 + (4 / 2)].toInt() and 0xFF)

        // Rectángulo vacío no debe lanzar excepción ni alterar datos
        LyricVideoExporter.argbToYuv420DirtyRect(
            dirtyPixels = IntArray(0),
            dirtyLeft = 0,
            dirtyTop = 0,
            dirtyWidth = 0,
            dirtyHeight = 0,
            frameWidth = frameW,
            outY = outY,
            outU = outU,
            outV = outV
        )
    }
}
