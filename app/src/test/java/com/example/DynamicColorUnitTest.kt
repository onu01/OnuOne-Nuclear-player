package com.example

import com.example.ui.theme.AlbumColorExtractor
import com.example.ui.theme.DynamicColorMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicColorUnitTest {

    @Test
    fun `DynamicColorMode maps persisted ids and defaults to ALBUM_ART`() {
        assertEquals(DynamicColorMode.ALBUM_ART, DynamicColorMode.fromId(null))
        assertEquals(DynamicColorMode.ALBUM_ART, DynamicColorMode.fromId("unknown"))
        assertEquals(DynamicColorMode.WALLPAPER, DynamicColorMode.fromId("wallpaper"))
        assertEquals(DynamicColorMode.STUDIO_DEFAULT, DynamicColorMode.fromId("studio_default"))
    }

    @Test
    fun `extractFromPixels identifies dominant crimson primary and cyan secondary`() {
        val crimson = 0xFFE11D48.toInt() // ~347 deg
        val cyan = 0xFF06B6D4.toInt()    // ~189 deg
        val darkBorder = 0xFF0A0A0A.toInt()

        val pixels = IntArray(100) { idx ->
            when {
                idx < 60 -> crimson
                idx < 85 -> cyan
                else -> darkBorder
            }
        }

        val palette = AlbumColorExtractor.extractFromPixels("https://example.com/art.jpg", pixels)
        assertNotNull(palette)
        val pHsl = AlbumColorExtractor.argbToHsl(palette!!.primaryArgb)
        val sHsl = AlbumColorExtractor.argbToHsl(palette.secondaryArgb)

        // Primary hue should land near crimson/red (~330..360 or 0..20)
        assertTrue(pHsl[0] >= 325f || pHsl[0] <= 20f)
        // Secondary hue should land near cyan (~170..215)
        assertTrue(sHsl[0] in 165f..220f)
    }

    @Test
    fun `extractFromPixels handles monochrome and empty pixel arrays safely`() {
        assertNull(AlbumColorExtractor.extractFromPixels("empty", IntArray(0)))

        val grayPixels = IntArray(40) { 0xFF70757A.toInt() }
        val monoPalette = AlbumColorExtractor.extractFromPixels("mono", grayPixels)
        assertNotNull(monoPalette)
    }

    @Test
    fun `buildThemeTokens enforces dark and light luminance bounds`() {
        val pixels = IntArray(64) { 0xFF8B5CF6.toInt() } // Violet album art
        val palette = AlbumColorExtractor.extractFromPixels("violet", pixels)!!

        val darkTokens = AlbumColorExtractor.buildThemeTokens(palette, darkTheme = true)
        val darkPrimaryLuma = AlbumColorExtractor.argbToHsl(
            (0xFF shl 24) or
                ((darkTokens.primary.red * 255).toInt() shl 16) or
                ((darkTokens.primary.green * 255).toInt() shl 8) or
                (darkTokens.primary.blue * 255).toInt()
        )[2]
        val darkBgLuma = AlbumColorExtractor.argbToHsl(
            (0xFF shl 24) or
                ((darkTokens.background.red * 255).toInt() shl 16) or
                ((darkTokens.background.green * 255).toInt() shl 8) or
                (darkTokens.background.blue * 255).toInt()
        )[2]
        assertTrue(darkPrimaryLuma >= 0.60f)
        assertTrue(darkBgLuma <= 0.12f)

        val lightTokens = AlbumColorExtractor.buildThemeTokens(palette, darkTheme = false)
        val lightPrimaryLuma = AlbumColorExtractor.argbToHsl(
            (0xFF shl 24) or
                ((lightTokens.primary.red * 255).toInt() shl 16) or
                ((lightTokens.primary.green * 255).toInt() shl 8) or
                (lightTokens.primary.blue * 255).toInt()
        )[2]
        val lightBgLuma = AlbumColorExtractor.argbToHsl(
            (0xFF shl 24) or
                ((lightTokens.background.red * 255).toInt() shl 16) or
                ((lightTokens.background.green * 255).toInt() shl 8) or
                (lightTokens.background.blue * 255).toInt()
        )[2]
        assertTrue(lightPrimaryLuma <= 0.45f)
        assertTrue(lightBgLuma >= 0.90f)
    }
}
