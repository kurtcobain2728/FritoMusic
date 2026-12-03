package com.frito.music

import com.frito.music.data.ai.FritoAiManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FritoAiParserTest {

    @Test
    fun parseRecommendationsJson_handlesMarkdownCodeFence() {
        val raw = """
            Aquí tienes tu selección:
            ```json
            {
              "headline": "Noche de Rock Alternativo",
              "songs": [
                {"title": "Helena", "artist": "My Chemical Romance", "reason": "Por tu gusto en rock emocional"},
                {"title": "Another Life", "artist": "Motionless In White", "reason": "Energía oscura similar"}
              ]
            }
            ```
        """.trimIndent()

        val parsed = FritoAiManager.parseRecommendationsJson(raw)
        assertNotNull(parsed)
        assertEquals("Noche de Rock Alternativo", parsed!!.headline)
        assertEquals(2, parsed.suggestions.size)
        assertEquals("Helena", parsed.suggestions[0].title)
        assertEquals("My Chemical Romance", parsed.suggestions[0].artist)
        assertEquals("Por tu gusto en rock emocional", parsed.suggestions[0].reason)
    }

    @Test
    fun parseRecommendationsJson_returnsNullOnInvalidPayload() {
        assertNull(FritoAiManager.parseRecommendationsJson("Sin JSON válido"))
        assertNull(FritoAiManager.parseRecommendationsJson("""{"headline":"Vacío","songs":[]}"""))
    }
}
