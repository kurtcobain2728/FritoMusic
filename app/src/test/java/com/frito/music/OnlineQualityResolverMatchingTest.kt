package com.frito.music

import com.frito.music.downloader.OnlineQualityResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineQualityResolverMatchingTest {

    @Test
    fun isStrictCandidateMatch_acceptsCloseMetadataAndDiacritics() {
        assertTrue(
            OnlineQualityResolver.isStrictCandidateMatch(
                candidateTitle = "Cancion Animal (Remasterizado)",
                candidateArtist = "Soda Stereo",
                targetTitle = "Canción Animal",
                targetArtist = "Soda Stereo"
            )
        )
        assertTrue(
            OnlineQualityResolver.isStrictCandidateMatch(
                candidateTitle = "Tití Me Preguntó",
                candidateArtist = "Bad Bunny",
                targetTitle = "Titi Me Pregunto",
                targetArtist = "Bad Bunny"
            )
        )
    }

    @Test
    fun isStrictCandidateMatch_rejectsKaraokeAndWrongArtists() {
        assertFalse(
            OnlineQualityResolver.isStrictCandidateMatch(
                candidateTitle = "Bohemian Rhapsody (Karaoke Version)",
                candidateArtist = "Karaoke Band",
                targetTitle = "Bohemian Rhapsody",
                targetArtist = "Queen"
            )
        )
        assertFalse(
            OnlineQualityResolver.isStrictCandidateMatch(
                candidateTitle = "Bohemian Rhapsody",
                candidateArtist = "Random Cover Artist",
                targetTitle = "Bohemian Rhapsody",
                targetArtist = "Queen"
            )
        )
        assertTrue(
            OnlineQualityResolver.isStrictCandidateMatch(
                candidateTitle = "Song Tribute",
                candidateArtist = "Band",
                targetTitle = "Song Tribute",
                targetArtist = "Band"
            )
        )
    }

    @Test
    fun inferExtensionFromFormatOrUrl_detectsOpusFlacAndM4a() {
        assertEquals("opus", OnlineQualityResolver.inferExtensionFromFormatOrUrl("webm", "audio/webm", "https://x"))
        assertEquals("opus", OnlineQualityResolver.inferExtensionFromFormatOrUrl(null, null, "https://rr1?mime=audio%2Fwebm"))
        assertEquals("flac", OnlineQualityResolver.inferExtensionFromFormatOrUrl(null, "audio/flac", "https://x"))
        assertEquals("m4a", OnlineQualityResolver.inferExtensionFromFormatOrUrl("m4a", "audio/mp4", "https://x"))
    }
}
