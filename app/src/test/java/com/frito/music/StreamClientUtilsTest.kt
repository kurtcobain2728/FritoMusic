package com.frito.music

import com.frito.music.data.network.yt.StreamClientUtils
import com.music.innertube.models.YouTubeClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamClientUtilsTest {

    @Test
    fun isYouTubeMediaHost_matchesOnlyRealYouTubeDomains() {
        assertTrue(StreamClientUtils.isYouTubeMediaHost("rr3---sn-4g5e6ns7.googlevideo.com"))
        assertTrue(StreamClientUtils.isYouTubeMediaHost("music.youtube.com"))
        assertTrue(StreamClientUtils.isYouTubeMediaHost("youtube.com"))
        assertFalse(StreamClientUtils.isYouTubeMediaHost("evilgooglevideo.com"))
        assertFalse(StreamClientUtils.isYouTubeMediaHost("googlevideo.com.attacker.org"))
        assertFalse(StreamClientUtils.isYouTubeMediaHost("   "))
    }

    @Test
    fun resolveRequestProfile_usesValidOriginsAndRefererHeaders() {
        val webProfile = StreamClientUtils.resolveRequestProfile(
            "https://rr1---sn.googlevideo.com/videoplayback?c=WEB&cver=2.20260101"
        )
        assertEquals("WEB", webProfile.resolvedClientFamily)
        assertEquals(YouTubeClient.ORIGIN_YOUTUBE, webProfile.origin)
        assertEquals("${YouTubeClient.ORIGIN_YOUTUBE}/", webProfile.referer)
        assertTrue(webProfile.requiresPlaybackProbeRanges)

        val remixProfile = StreamClientUtils.resolveRequestProfile(
            "https://rr1---sn.googlevideo.com/videoplayback?c=WEB_REMIX&cver=1.20260101"
        )
        assertEquals("WEB_REMIX", remixProfile.resolvedClientFamily)
        assertEquals(YouTubeClient.ORIGIN_YOUTUBE_MUSIC, remixProfile.origin)
        assertEquals(YouTubeClient.REFERER_YOUTUBE_MUSIC, remixProfile.referer)

        val tvProfile = StreamClientUtils.resolveRequestProfile(
            "https://rr1---sn.googlevideo.com/videoplayback?c=TVHTML5"
        )
        assertEquals("TVHTML5", tvProfile.resolvedClientFamily)
        assertEquals(YouTubeClient.REFERER_YOUTUBE_TV, tvProfile.referer)

        val vrProfile = StreamClientUtils.resolveRequestProfile(
            "https://rr1---sn.googlevideo.com/videoplayback?c=ANDROID_VR"
        )
        assertEquals("ANDROID_VR", vrProfile.resolvedClientFamily)
        assertNull(vrProfile.origin)
        assertNull(vrProfile.referer)
        assertFalse(vrProfile.requiresPlaybackProbeRanges)
    }

    @Test
    fun patchClientVersion_andAppendPoToken_preserveExistingParams() {
        val original = "https://rr1.googlevideo.com/videoplayback?itag=251&cver=1.0"
        val patched = StreamClientUtils.patchClientVersion(original, "2.5")
        assertTrue(patched.contains("cver=2.5"))
        assertFalse(patched.contains("cver=1.0"))

        val withPot = StreamClientUtils.appendPoToken(patched, "abc123")
        assertTrue(withPot.endsWith("&pot=abc123"))
        assertEquals(withPot, StreamClientUtils.appendPoToken(withPot, "other"))
    }
}
