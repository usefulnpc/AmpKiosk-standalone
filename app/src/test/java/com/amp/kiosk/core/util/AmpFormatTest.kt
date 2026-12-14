package com.amp.kiosk.core.util

import org.junit.Assert.assertEquals
import org.junit.Test

class AmpFormatTest {

    @Test
    fun durationFormatsMinutesAndSeconds() {
        assertEquals("0:00", AmpFormat.duration(0L))
        assertEquals("1:05", AmpFormat.duration(65_000L))
        assertEquals("59:59", AmpFormat.duration(3_599_000L))
    }

    @Test
    fun durationFormatsHoursWhenNeeded() {
        assertEquals("1:00:00", AmpFormat.duration(3_600_000L))
        assertEquals("2:03:04", AmpFormat.duration(7_384_000L))
    }

    @Test
    fun durationClampsNegativeInput() {
        assertEquals("0:00", AmpFormat.duration(-5_000L))
    }

    @Test
    fun durationUsesSingleDigitMinutesWithoutPadding() {
        assertEquals("3:07", AmpFormat.duration(187_000L))
    }
}
