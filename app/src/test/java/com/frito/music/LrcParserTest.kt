package com.frito.music

import com.frito.music.utils.LrcParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserTest {

    @Test
    fun parse_parsesStandardAndMillisecondTimestampsSortedChronologically() {
        val raw = """
            [ti:Test Song]
            [ar:Test Artist]
            [01:02.345]Second verse &amp; chorus
            [00:10.50]<00:10.50>First {karaoke}line&#39;s start
            [00:25.5]Mid line &quot;quoted&quot;
        """.trimIndent()

        val lines = LrcParser.parse(raw)
        assertEquals(3, lines.size)

        assertEquals(10_500L, lines[0].timestampMs)
        assertEquals("First line's start", lines[0].text)

        assertEquals(25_500L, lines[1].timestampMs)
        assertEquals("Mid line \"quoted\"", lines[1].text)

        assertEquals(62_345L, lines[2].timestampMs)
        assertEquals("Second verse & chorus", lines[2].text)
    }

    @Test
    fun parse_expandsMultiTimestampChorusAndAppliesOffset() {
        val raw = """
            [offset:500]
            [00:10.00][01:00.00]Repeated chorus
            [00:00.20]Very early line
        """.trimIndent()

        val lines = LrcParser.parse(raw)
        assertEquals(3, lines.size)
        assertEquals(0L, lines[0].timestampMs)
        assertEquals("Very early line", lines[0].text)
        assertEquals(9_500L, lines[1].timestampMs)
        assertEquals("Repeated chorus", lines[1].text)
        assertEquals(59_500L, lines[2].timestampMs)
        assertEquals("Repeated chorus", lines[2].text)
    }

    @Test
    fun parse_returnsEmptyForBlankOrPlainTextWithoutTimestamps() {
        assertTrue(LrcParser.parse("").isEmpty())
        assertTrue(LrcParser.parse("Just plain lyrics\nWithout timestamps").isEmpty())
    }
}
