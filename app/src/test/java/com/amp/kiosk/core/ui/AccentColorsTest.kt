package com.amp.kiosk.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AccentColorsTest {

    @Test
    fun parseHexAcceptsHashAndBareSixDigits() {
        assertEquals(0xFFE53935.toInt(), AccentColors.parseHex("#E53935"))
        assertEquals(0xFFE53935.toInt(), AccentColors.parseHex("E53935"))
        assertEquals(0xFFE53935.toInt(), AccentColors.parseHex("e53935"))
        assertEquals(0xFF00FF00.toInt(), AccentColors.parseHex(" #00ff00 "))
    }

    @Test
    fun parseHexRejectsInvalidInput() {
        assertNull(AccentColors.parseHex(""))
        assertNull(AccentColors.parseHex("#"))
        assertNull(AccentColors.parseHex("#12345"))
        assertNull(AccentColors.parseHex("#1234567"))
        assertNull(AccentColors.parseHex("#GGGGGG"))
        assertNull(AccentColors.parseHex("#12 456"))
        assertNull(AccentColors.parseHex("red"))
        assertNull(AccentColors.parseHex("#E53"))
    }

    @Test
    fun validityMirrorsParsing() {
        assertTrue(AccentColors.isValidHex("#1E88E5"))
        assertFalse(AccentColors.isValidHex("1E88E"))
        assertFalse(AccentColors.isValidHex("blue"))
    }

    @Test
    fun hexRoundTrips() {
        for (color in listOf(0xFFE53935.toInt(), 0xFF009688.toInt(), 0xFF000000.toInt(), 0xFFFFFFFF.toInt())) {
            assertEquals(color, AccentColors.parseHex(AccentColors.toHex(color)))
        }
        assertEquals("#E53935", AccentColors.toHex(0xFFE53935.toInt()))
    }

    @Test
    fun hsvPrimariesConvertBothWays() {
        assertEquals(0xFFFF0000.toInt(), AccentColors.hsvToRgb(0f, 1f, 1f))
        assertEquals(0xFF00FF00.toInt(), AccentColors.hsvToRgb(120f, 1f, 1f))
        assertEquals(0xFF0000FF.toInt(), AccentColors.hsvToRgb(240f, 1f, 1f))
        assertEquals(0xFF000000.toInt(), AccentColors.hsvToRgb(200f, 0.5f, 0f))
        assertEquals(0xFFFFFFFF.toInt(), AccentColors.hsvToRgb(200f, 0f, 1f))
    }

    @Test
    fun rgbToHsvForAmpRed() {
        val hsv = AccentColors.rgbToHsv(0xFFE53935.toInt())
        assertTrue("hue=${hsv[0]}", abs(hsv[0] - 1.4f) < 1.5f)
        assertTrue("sat=${hsv[1]}", abs(hsv[1] - 0.77f) < 0.03f)
        assertTrue("val=${hsv[2]}", abs(hsv[2] - 0.90f) < 0.03f)
    }

    @Test
    fun hsvRoundTripPreservesColours() {
        val samples = listOf(
            0xFFE53935.toInt(),
            0xFF8E24AA.toInt(),
            0xFF43A047.toInt(),
            0xFF1E88E5.toInt(),
            0xFFFB8C00.toInt(),
            0xFF00897B.toInt(),
            0xFF808080.toInt()
        )
        for (color in samples) {
            val roundTripped = AccentColors.hsvToRgb(AccentColors.rgbToHsv(color))
            val dr = abs(((color shr 16) and 0xFF) - ((roundTripped shr 16) and 0xFF))
            val dg = abs(((color shr 8) and 0xFF) - ((roundTripped shr 8) and 0xFF))
            val db = abs((color and 0xFF) - (roundTripped and 0xFF))
            assertTrue(
                "round-trip drift for ${AccentColors.toHex(color)}: dr=$dr dg=$dg db=$db",
                dr <= 1 && dg <= 1 && db <= 1
            )
        }
        assertNotNull(AccentColors.parseHex(AccentColors.toHex(AccentColors.DEFAULT)))
    }
}
