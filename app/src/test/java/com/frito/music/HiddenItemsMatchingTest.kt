package com.frito.music

import com.frito.music.data.repository.HiddenItemsManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HiddenItemsMatchingTest {

    @Test
    fun matchesFolderBoundary_preventsSiblingPrefixFalsePositives() {
        val hidden = "/storage/emulated/0/Music/Rock/"
        assertTrue(HiddenItemsManager.matchesFolderBoundary("/storage/emulated/0/Music/Rock", hidden))
        assertTrue(HiddenItemsManager.matchesFolderBoundary("/storage/emulated/0/Music/Rock/song.mp3", hidden))
        assertTrue(HiddenItemsManager.matchesFolderBoundary("/storage/emulated/0/Music/Rock/90s/track.flac", hidden))

        assertFalse(HiddenItemsManager.matchesFolderBoundary("/storage/emulated/0/Music/Rockabilly", hidden))
        assertFalse(HiddenItemsManager.matchesFolderBoundary("/storage/emulated/0/Music/Rockabilly/song.mp3", hidden))
        assertFalse(HiddenItemsManager.matchesFolderBoundary("/storage/emulated/0/Music/Pop", ""))
    }

    @Test
    fun toRelativeDisplayPath_normalizesEmulatedAndSdCardRoots() {
        assertEquals("/Music/Rock", HiddenItemsManager.toRelativeDisplayPath("/storage/emulated/0/Music/Rock"))
        assertEquals("/Music/Jazz", HiddenItemsManager.toRelativeDisplayPath("/storage/emulated/10/Music/Jazz"))
        assertEquals("/Tarjeta SD/Audio", HiddenItemsManager.toRelativeDisplayPath("/storage/ABCD-1234/Audio"))
        assertEquals("/custom/path", HiddenItemsManager.toRelativeDisplayPath("/custom/path"))
    }
}
