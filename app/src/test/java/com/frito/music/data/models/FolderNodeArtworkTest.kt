package com.frito.music.data.models

import org.junit.Assert.assertEquals
import org.junit.Test

class FolderNodeArtworkTest {

    @Test
    fun `folder with only subfolders inherits artwork from first alphabetical subfolder`() {
        val subB = FolderNode(
            name = "Zeta Album",
            path = "/Music/Artist/Zeta Album",
            audios = mutableListOf(
                AudioFile(
                    id = 2L,
                    title = "Track Z",
                    artist = "Artist",
                    path = "/Music/Artist/Zeta Album/z.mp3",
                    durationMs = 180_000L,
                    sizeBytes = 1000L,
                    albumUri = "file:///Music/Artist/Zeta Album/cover.jpg",
                    album = "Zeta Album",
                    dateAdded = 0L
                )
            )
        )
        val subA = FolderNode(
            name = "Alpha Album",
            path = "/Music/Artist/Alpha Album",
            audios = mutableListOf(
                AudioFile(
                    id = 1L,
                    title = "Track A",
                    artist = "Artist",
                    path = "/Music/Artist/Alpha Album/a.mp3",
                    durationMs = 200_000L,
                    sizeBytes = 1000L,
                    albumUri = "file:///Music/Artist/Alpha Album/cover.jpg",
                    album = "Alpha Album",
                    dateAdded = 0L
                )
            )
        )
        val parentOnlySubfolders = FolderNode(
            name = "Artist",
            path = "/Music/Artist",
            subfolders = linkedMapOf(
                "Zeta Album" to subB,
                "Alpha Album" to subA
            )
        )

        val candidates = parentOnlySubfolders.getRepresentativeArtworkCandidates()
        assertEquals("file:///Music/Artist/Alpha Album/cover.jpg", candidates.first())
        assertEquals("file:///Music/Artist/Zeta Album/cover.jpg", candidates[1])
        assertEquals("file:///Music/Artist/Alpha Album/cover.jpg", parentOnlySubfolders.getRepresentativeArtworkUri())
    }
}
