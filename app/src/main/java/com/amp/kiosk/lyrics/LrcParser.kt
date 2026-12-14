package com.amp.kiosk.lyrics

data class LrcLine(val timeMs: Long, val text: String)

object LrcParser {
    private val lineRegex = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?](.*)""")

    fun parse(raw: String): List<LrcLine> {
        return raw.lineSequence()
            .mapNotNull { line ->
                val match = lineRegex.find(line.trim()) ?: return@mapNotNull null
                val min = match.groupValues[1].toLongOrNull() ?: return@mapNotNull null
                val sec = match.groupValues[2].toLongOrNull() ?: return@mapNotNull null
                val fracRaw = match.groupValues[3]
                val ms = when (fracRaw.length) {
                    0 -> 0L
                    1 -> fracRaw.toLong() * 100L
                    2 -> fracRaw.toLong() * 10L
                    else -> fracRaw.take(3).toLong()
                }
                val text = match.groupValues[4].trim()
                if (text.isEmpty()) null else LrcLine(min * 60_000L + sec * 1_000L + ms, text)
            }
            .sortedBy { it.timeMs }
            .toList()
    }

    fun activeLineIndex(lines: List<LrcLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var active = 0
        for (i in lines.indices) {
            if (lines[i].timeMs <= positionMs) active = i else break
        }
        return active
    }
}
