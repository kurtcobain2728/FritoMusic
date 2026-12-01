package com.frito.music.downloader

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets

class AudioTagWriterTest {

    @Test
    fun `writeMp3Id3v23 writes valid ID3v23 frames and preserves audio payload`() {
        val tempFile = File.createTempFile("frito_test_", ".mp3")
        try {
            val fakeAudioPayload = byteArrayOf(
                0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64.toByte(),
                0x11, 0x22, 0x33, 0x44, 0x55, 0x66
            )
            tempFile.writeBytes(fakeAudioPayload)

            val fakeCover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x01, 0x02)
            val ok = AudioTagWriter.writeTags(
                tempFile,
                AudioTagWriter.AudioTags(
                    title = "Canción de Prueba",
                    artist = "Frito Artist",
                    album = "Álbum Hi-Fi",
                    trackNumber = 3,
                    coverBytes = fakeCover
                )
            )
            assertTrue("writeTags should succeed on MP3", ok)

            val written = tempFile.readBytes()
            assertEquals('I'.code.toByte(), written[0])
            assertEquals('D'.code.toByte(), written[1])
            assertEquals('3'.code.toByte(), written[2])
            assertEquals(0x03.toByte(), written[3])

            val contentAscii = String(written, StandardCharsets.ISO_8859_1)
            assertTrue(contentAscii.contains("TIT2"))
            assertTrue(contentAscii.contains("TPE1"))
            assertTrue(contentAscii.contains("TALB"))
            assertTrue(contentAscii.contains("TRCK"))
            assertTrue(contentAscii.contains("APIC"))

            val tail = written.copyOfRange(written.size - fakeAudioPayload.size, written.size)
            assertArrayEquals("Original MP3 audio frames must be intact", fakeAudioPayload, tail)

            // Writing a second time replaces previous ID3v2 tag without duplicating audio
            val ok2 = AudioTagWriter.writeTags(
                tempFile,
                AudioTagWriter.AudioTags(title = "Nuevo Título", artist = "Otro Artista")
            )
            assertTrue(ok2)
            val rewritten = tempFile.readBytes()
            val tail2 = rewritten.copyOfRange(rewritten.size - fakeAudioPayload.size, rewritten.size)
            assertArrayEquals("Audio frames must remain intact after re-tagging", fakeAudioPayload, tail2)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `writeFlacTags writes VORBIS_COMMENT and PICTURE while preserving audio frames`() {
        val tempFile = File.createTempFile("frito_test_", ".flac")
        try {
            val streamInfoBody = ByteArray(34) { (it + 1).toByte() }
            val fakeAudioFrames = byteArrayOf(0xFF.toByte(), 0xF8.toByte(), 0x69, 0x02, 0xAA.toByte(), 0xBB.toByte())
            val out = ByteArrayOutputStream()
            out.write("fLaC".toByteArray(StandardCharsets.ISO_8859_1))
            // Last metadata block flag (0x80) | STREAMINFO (0x00), length = 34
            out.write(0x80)
            out.write(0x00)
            out.write(0x00)
            out.write(34)
            out.write(streamInfoBody)
            out.write(fakeAudioFrames)
            tempFile.writeBytes(out.toByteArray())

            val fakeCover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
            val ok = AudioTagWriter.writeTags(
                tempFile,
                AudioTagWriter.AudioTags(
                    title = "FLAC Master",
                    artist = "Studio Band",
                    album = "Lossless LP",
                    trackNumber = 7,
                    coverBytes = fakeCover
                )
            )
            assertTrue("writeTags should succeed on FLAC", ok)

            val bytes = tempFile.readBytes()
            assertEquals("fLaC", String(bytes, 0, 4, StandardCharsets.ISO_8859_1))
            val textView = String(bytes, StandardCharsets.UTF_8)
            assertTrue(textView.contains("TITLE=FLAC Master"))
            assertTrue(textView.contains("ARTIST=Studio Band"))
            assertTrue(textView.contains("ALBUM=Lossless LP"))
            assertTrue(textView.contains("TRACKNUMBER=7"))
            val tail = bytes.copyOfRange(bytes.size - fakeAudioFrames.size, bytes.size)
            assertArrayEquals("FLAC audio payload must remain intact", fakeAudioFrames, tail)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `writeTags returns false for unsupported extensions`() {
        val tempFile = File.createTempFile("frito_test_", ".wav")
        try {
            tempFile.writeBytes(byteArrayOf(1, 2, 3, 4))
            assertFalse(AudioTagWriter.writeTags(tempFile, AudioTagWriter.AudioTags("A", "B")))
        } finally {
            tempFile.delete()
        }
    }
}
