package com.frito.music

import com.frito.music.downloader.StorageUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageUtilsSanitizeTest {

    @Test
    fun sanitizeFilename_replacesReservedAndControlCharacters() {
        val raw = "Artist: Track/01*Name?\"Live\"<HD>|Cut\u0001\nEnd"
        val sanitized = StorageUtils.sanitizeFilename(raw)
        assertFalse(sanitized.contains('/'))
        assertFalse(sanitized.contains('\\'))
        assertFalse(sanitized.contains(':'))
        assertFalse(sanitized.contains('*'))
        assertFalse(sanitized.contains('?'))
        assertFalse(sanitized.contains('"'))
        assertFalse(sanitized.contains('<'))
        assertFalse(sanitized.contains('>'))
        assertFalse(sanitized.contains('|'))
        assertEquals("Artist_ Track_01_Name__Live__HD__Cut__End", sanitized)
    }

    @Test
    fun sanitizeFilename_preventsTraversalAndDotsOnlyNames() {
        assertEquals("", StorageUtils.sanitizeFilename("."))
        assertEquals("", StorageUtils.sanitizeFilename(".."))
        assertEquals("", StorageUtils.sanitizeFilename("..."))
        assertEquals("", StorageUtils.sanitizeFilename("   "))
        val traversed = StorageUtils.sanitizeFilename("../../etc/passwd")
        assertFalse(traversed.contains('/'))
        assertFalse(traversed.contains('\\'))
        assertEquals("_.._etc_passwd", traversed)
    }

    @Test
    fun sanitizeFilename_enforcesMaxLengthAndTrimsTrailingDots() {
        val longName = "A".repeat(250) + "..."
        val sanitized = StorageUtils.sanitizeFilename(longName)
        assertTrue(sanitized.length <= 180)
        assertEquals("A".repeat(180), sanitized)
        assertEquals("Song Title", StorageUtils.sanitizeFilename("..Song Title.. "))
    }

    @Test
    fun mimeTypeForExtension_mapsSupportedAudioAndImageFormats() {
        assertEquals("audio/flac", StorageUtils.mimeTypeForExtension(".FLAC"))
        assertEquals("audio/mp4", StorageUtils.mimeTypeForExtension("m4a"))
        assertEquals("audio/opus", StorageUtils.mimeTypeForExtension("opus"))
        assertEquals("audio/webm", StorageUtils.mimeTypeForExtension("webm"))
        assertEquals("image/jpeg", StorageUtils.mimeTypeForExtension("jpg"))
        assertEquals("image/png", StorageUtils.mimeTypeForExtension("PNG"))
        assertEquals("audio/mpeg", StorageUtils.mimeTypeForExtension("mp3"))
    }
}
