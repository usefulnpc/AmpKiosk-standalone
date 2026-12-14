package com.amp.kiosk.core.ui

import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Pure RGB/HSV/hex conversions for the accent picker. Implemented without
 * android.graphics.Color so validation and synchronization can be unit
 * tested on the JVM. Colours are ARGB ints; hex form is `#RRGGBB`.
 */
object AccentColors {

    val DEFAULT = 0xFFE53935.toInt()

    /** Accepts an optional leading `#` followed by exactly six hex digits. */
    fun parseHex(raw: String): Int? {
        val trimmed = raw.trim()
        val digits = if (trimmed.startsWith("#")) trimmed.substring(1) else trimmed
        if (digits.length != 6) return null
        if (!digits.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        val rgb = digits.toInt(16)
        return (0xFF shl 24) or rgb
    }

    fun isValidHex(raw: String): Boolean = parseHex(raw) != null

    fun toHex(color: Int): String =
        String.format(Locale.US, "#%06X", 0xFFFFFF and color)

    /** @return float array [hue 0..360, saturation 0..1, value 0..1]. */
    fun rgbToHsv(color: Int): FloatArray {
        val r = ((color shr 16) and 0xFF) / 255f
        val g = ((color shr 8) and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        var hue = 0f
        if (delta != 0f) {
            hue = when (maxC) {
                r -> 60f * (((g - b) / delta) % 6f)
                g -> 60f * (((b - r) / delta) + 2f)
                else -> 60f * (((r - g) / delta) + 4f)
            }
            if (hue < 0f) hue += 360f
        }
        val saturation = if (maxC == 0f) 0f else delta / maxC
        return floatArrayOf(hue, saturation, maxC)
    }

    fun hsvToRgb(hueDegrees: Float, saturation: Float, value: Float): Int {
        val h = ((hueDegrees % 360f) + 360f) % 360f
        val s = saturation.coerceIn(0f, 1f)
        val v = value.coerceIn(0f, 1f)
        val c = v * s
        val x = c * (1f - ((h / 60f) % 2f - 1f).let { kotlin.math.abs(it) })
        val m = v - c
        val (r, g, b) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val ri = ((r + m) * 255f).toInt().coerceIn(0, 255)
        val gi = ((g + m) * 255f).toInt().coerceIn(0, 255)
        val bi = ((b + m) * 255f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    fun hsvToRgb(hsv: FloatArray): Int = hsvToRgb(hsv[0], hsv[1], hsv[2])
}
