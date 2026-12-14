package com.amp.kiosk.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

class LrcParserTest {
    @Test
    fun parsesSyncedLinesAndFindsActiveLine() {
        val raw = """
            [00:10.50]First line
            [00:25.00]Second line
            [01:02.25]Third line
        """.trimIndent()

        val lines = LrcParser.parse(raw)
        assertEquals(3, lines.size)
        assertEquals(10_500L, lines[0].timeMs)
        assertEquals("Second line", lines[1].text)
        assertEquals(0, LrcParser.activeLineIndex(lines, 15_000L))
        assertEquals(1, LrcParser.activeLineIndex(lines, 25_000L))
        assertEquals(2, LrcParser.activeLineIndex(lines, 70_000L))
    }
}
