package com.frito.music

import com.music.innertube.utils.parseCookieString
import com.music.innertube.utils.parseTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CookieParserTest {

    @Test
    fun parseCookieString_handlesValuesWithEqualsAndWhitespace() {
        val raw = " SAPISID=abc=123; __Secure-3PAPISID = xyz== ; malformed ; PREF=f4=40000 "
        val parsed = parseCookieString(raw)

        assertEquals(3, parsed.size)
        assertEquals("abc=123", parsed["SAPISID"])
        assertEquals("xyz==", parsed["__Secure-3PAPISID"])
        assertEquals("f4=40000", parsed["PREF"])
    }

    @Test
    fun parseCookieString_emptyOrNoEqualsReturnsEmpty() {
        assertTrue(parseCookieString("").isEmpty())
        assertTrue(parseCookieString("   ; invalid ; ").isEmpty())
    }

    @Test
    fun parseTime_parsesMmSsAndHhMmSsAndRejectsInvalid() {
        assertEquals(225, "3:45".parseTime())
        assertEquals(3723, "1:02:03".parseTime())
        assertNull("invalid".parseTime())
        assertNull("12".parseTime())
        assertNull("1:2:3:4".parseTime())
    }
}
