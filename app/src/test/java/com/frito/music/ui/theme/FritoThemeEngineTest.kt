package com.frito.music.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FritoThemeEngineTest {

    @Test
    fun `exportToJson and importFromJson round-trip preserves theme spec v2`() {
        val original = FritoThemeEngine.CYBERPUNK_HUD

        val json = FritoThemeEngine.exportToJson(original)
        val parsed = FritoThemeEngine.importFromJson(json)
        assertTrue(parsed.isSuccess)
        assertEquals(original, parsed.getOrThrow())
    }

    @Test
    fun `importFromJson rejects malformed hex colors and corrupt json`() {
        val badHexJson = """
            {
              "name": "Roto",
              "backgroundColorHex": "NOT_A_COLOR",
              "surfaceColorHex": "#1A1A1A",
              "accentColorHex": "#1DB954",
              "textPrimaryHex": "#FFFFFF",
              "textSecondaryHex": "#B3B3B3"
            }
        """.trimIndent()
        assertTrue(FritoThemeEngine.importFromJson(badHexJson).isFailure)
        assertTrue(FritoThemeEngine.importFromJson("{not valid json").isFailure)
    }

    @Test
    fun `built-in presets include all 7 official structural themes and validate cleanly`() {
        assertEquals(7, FritoThemeEngine.FEATURED_NATIVE_THEMES.size)
        assertTrue(FritoThemeEngine.FEATURED_NATIVE_THEMES.any { it.id == "pixel_art_16bit" && it.isPixelArt })
        assertTrue(FritoThemeEngine.FEATURED_NATIVE_THEMES.any { it.id == "cyberpunk_hud_2077" && it.isCyberpunk })
        assertTrue(FritoThemeEngine.FEATURED_NATIVE_THEMES.any { it.id == "walkman_cassette_80s" && it.isWalkman })
        assertTrue(FritoThemeEngine.FEATURED_NATIVE_THEMES.any { it.id == "vaporwave_win98" && it.isVaporwave })
        assertTrue(FritoThemeEngine.FEATURED_NATIVE_THEMES.any { it.id == "liquid_glass_hifi" && it.isLiquidGlass })
        assertTrue(FritoThemeEngine.FEATURED_NATIVE_THEMES.any {
            it.id == "vaporwave_sunset_84" && it.isVaporSunset && it.hasScenicBackdrop &&
                it.artworkShape == "VHS_CHROME_SUNSET" && it.progressBarStyle == "SYNTHWAVE_SPECTRUM"
        })
        assertTrue(FritoThemeEngine.FEATURED_NATIVE_THEMES.any {
            it.id == "frutiger_aero_2008" && it.isFrutigerAero && it.hasScenicBackdrop &&
                it.artworkShape == "CD_JEWEL_CASE" && it.progressBarStyle == "AQUA_DROPLET_SLIDER"
        })
        FritoThemeEngine.BUILT_IN_PRESETS.forEach { preset ->
            val roundTrip = FritoThemeEngine.importFromJson(FritoThemeEngine.exportToJson(preset))
            assertTrue("Preset ${preset.name} must validate cleanly", roundTrip.isSuccess)
            assertEquals("Round-trip for ${preset.name} should preserve tokens", preset, roundTrip.getOrThrow())
            assertTrue(FritoThemeEngine.isValidHexColor(preset.backgroundColorHex))
            assertTrue(FritoThemeEngine.isValidHexColor(preset.accentColorHex))
            assertTrue(FritoThemeEngine.isValidHexColor(preset.accentSecondaryHex))
            assertTrue(FritoThemeEngine.isValidHexColor(preset.highlightColorHex))
        }
        assertFalse(FritoThemeEngine.isValidHexColor("#12345"))
        assertTrue(FritoThemeEngine.isValidHexColor("#AA112233"))
    }

    @Test
    fun `fritotheme ZIP pack round-trip preserves spec and bundled font`() {
        val tempDir = java.nio.file.Files.createTempDirectory("frito_pack_test_").toFile()
        try {
            val dummyFont = File(tempDir, "retro.ttf").apply { writeBytes(byteArrayOf(0, 1, 0, 0, 10, 20, 30)) }
            val packFile = File(tempDir, "pixel_test.fritotheme")
            FritoThemePackManager.writePackZip(
                targetFile = packFile,
                spec = FritoThemeEngine.PIXEL_ART_16BIT,
                fontFile = dummyFont
            )
            assertTrue(packFile.exists() && packFile.length() > 0L)

            val extractDir = File(tempDir, "extracted")
            val parsed = FritoThemePackManager.parseThemeBytes(packFile.readBytes(), extractDir)
            assertTrue("ZIP .fritotheme should parse cleanly", parsed.isSuccess)
            val spec = parsed.getOrThrow()
            assertEquals("Pixel Art 16-Bit", spec.name)
            assertEquals("RPG_BLOCKS", spec.progressBarStyle)
            assertEquals("CRT_MONITOR", spec.artworkShape)
            assertEquals("CUSTOM", spec.fontPack)
            assertNotNull(spec.customFontPath)
            assertTrue(File(spec.customFontPath!!).exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
