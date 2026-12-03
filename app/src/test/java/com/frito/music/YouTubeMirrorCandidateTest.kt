package com.frito.music

import com.frito.music.data.models.StreamableTrack
import com.frito.music.data.network.yt.YouTubeRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeMirrorCandidateTest {

    private fun track(
        videoId: String,
        title: String,
        artist: String,
        durationSec: Long = 235L
    ) = StreamableTrack(
        videoId = videoId,
        title = title,
        artist = artist,
        album = null,
        durationMs = durationSec * 1000L,
        thumbnailUrl = ""
    )

    @Test
    fun excludesOriginalVideoId_andRanksStudioAboveLiveOrCover() {
        val candidates = listOf(
            track("orig1111111", "Where Is My Mind?", "Pixies", 234),
            track("live2222222", "Where Is My Mind? (Live in Paris)", "Pixies", 240),
            track("cover333333", "Where Is My Mind? (Acoustic Cover)", "Pixies", 230),
            track("studio44444", "Where Is My Mind? (2007 Remaster)", "Pixies", 235)
        )

        val ranked = YouTubeRepository.rankMirrorCandidates(
            originalVideoId = "orig1111111",
            title = "Where Is My Mind?",
            artist = "Pixies",
            expectedDurationMs = 234_000L,
            candidates = candidates
        )

        assertFalse(ranked.any { it.videoId == "orig1111111" })
        assertEquals("studio44444", ranked.first().videoId)
    }

    @Test
    fun rejectsUnwantedVariantsAndBadDurations() {
        val candidates = listOf(
            track("karaoke1111", "Where Is My Mind? Karaoke", "Pixies", 234),
            track("slowed22222", "Where Is My Mind? (Slowed + Reverb)", "Pixies", 250),
            track("night333333", "Where Is My Mind? Nightcore", "Pixies", 200),
            track("eightd44444", "Where Is My Mind? 8D Audio", "Pixies", 234),
            track("short555555", "Where Is My Mind?", "Pixies", 25),
            track("loop6666666", "Where Is My Mind? 1 Hour Loop", "Pixies", 3600),
            track("valid777777", "Where Is My Mind?", "Pixies - Topic", 236)
        )

        val ranked = YouTubeRepository.rankMirrorCandidates(
            originalVideoId = "orig1111111",
            title = "Where Is My Mind?",
            artist = "Pixies",
            expectedDurationMs = 234_000L,
            candidates = candidates
        )

        assertEquals(listOf("valid777777"), ranked.map { it.videoId })
    }

    @Test
    fun matchesVideoStyleTitleWithLabelChannel() {
        val candidates = listOf(
            track("vid11111111", "Pixies - Where Is My Mind (Official Audio)", "4AD", 235),
            track("wrong222222", "Where Is My Mind (Trance Tribute)", "DJ Unknown", 235)
        )

        val ranked = YouTubeRepository.rankMirrorCandidates(
            originalVideoId = "orig1111111",
            title = "Where Is My Mind?",
            artist = "Pixies",
            expectedDurationMs = 235_000L,
            candidates = candidates
        )

        assertTrue(ranked.any { it.videoId == "vid11111111" })
        assertEquals("vid11111111", ranked.first().videoId)
        assertFalse(ranked.any { it.videoId == "wrong222222" })
    }

    @Test
    fun buildPlaybackProbeRange_usesTailByteForLargeYouTubeStreams() {
        assertEquals(
            "bytes=3258041-3258041",
            YouTubeRepository.buildPlaybackProbeRange(
                "https://rr1---sn.googlevideo.com/videoplayback?itag=140&clen=3258042&c=IOS"
            )
        )
        assertEquals(
            "bytes=0-0",
            YouTubeRepository.buildPlaybackProbeRange(
                "https://rr1---sn.googlevideo.com/videoplayback?itag=140&clen=500000"
            )
        )
        assertEquals(
            "bytes=0-0",
            YouTubeRepository.buildPlaybackProbeRange(
                "https://aac.saavncdn.com/123/track_320.mp4?clen=8000000"
            )
        )
    }
}
