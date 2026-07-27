package com.monicapass.kmp.ui.settings

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CustomColorMathTest {
    @Test
    fun rgbHexParsingAndFormattingFollowAndroidEditorContract() {
        assertEquals(0xFFA1B2C3L, parseRgbHexOrNull("#a1b2c3"))
        assertEquals("#A1B2C3", formatRgbHex(0x12A1B2C3L))
        assertNull(parseRgbHexOrNull("#12345"))
        assertNull(parseRgbHexOrNull("#12GG34"))
        assertEquals("#A1B2C3", normalizeHexInput(" a1-b2-c3-ff"))
    }

    @Test
    fun hsvRoundTripPreservesOpaqueRgbValues() {
        listOf(
            0xFF000000L,
            0xFFFFFFFFL,
            0xFF6650A4L,
            0xFF1565C0L,
            0xFFE65100L,
            0xFF1B5E20L,
            0xFF26C6DAL,
        ).forEach { argb ->
            val hsv = argbToHsv(argb)
            assertEquals(argb, hsvToArgb(hsv.hue, hsv.saturation, hsv.value))
        }
    }

    @Test
    fun primaryHuesUseExpectedHsvAxes() {
        val red = argbToHsv(0xFFFF0000L)
        val green = argbToHsv(0xFF00FF00L)
        val blue = argbToHsv(0xFF0000FFL)

        assertTrue(abs(red.hue - 0f) < 0.001f)
        assertTrue(abs(green.hue - 120f) < 0.001f)
        assertTrue(abs(blue.hue - 240f) < 0.001f)
        assertEquals(1f, red.saturation)
        assertEquals(1f, red.value)
    }
}
