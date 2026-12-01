package com.frito.music.data.repository

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistArtworkNormalizationTest {

    @Test
    fun `extractPrimaryArtistName cleans collaborations and unknown tags`() {
        assertEquals("Bruno Mars", ArtistArtworkRepository.extractPrimaryArtistName("Bruno Mars, Anderson .Paak"))
        assertEquals("Ado", ArtistArtworkRepository.extractPrimaryArtistName("Ado feat. Hatsune Miku"))
        assertEquals("Daft Punk", ArtistArtworkRepository.extractPrimaryArtistName("Daft Punk ft. Pharrell Williams"))
        assertEquals("Kanye West", ArtistArtworkRepository.extractPrimaryArtistName("Kanye West & Jay-Z"))
        assertEquals("Bad Bunny", ArtistArtworkRepository.extractPrimaryArtistName("Bad Bunny x J Balvin"))
        assertEquals("Artista desconocido", ArtistArtworkRepository.extractPrimaryArtistName("<unknown>"))
        assertEquals("Artista desconocido", ArtistArtworkRepository.extractPrimaryArtistName("   "))
    }

    @Test
    fun `normalizeArtistKey normalizes case and whitespace`() {
        assertEquals("bruno mars", ArtistArtworkRepository.normalizeArtistKey("  Bruno   Mars "))
        assertEquals("mr.kitty", ArtistArtworkRepository.normalizeArtistKey("Mr.Kitty"))
    }
}
