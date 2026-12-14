package com.amp.kiosk.core.ui

import android.content.Context
import android.graphics.Color
import androidx.annotation.AttrRes
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors

/** Colour helpers for semantic theme roles and accessible accent tones. */
object AmpColors {

    fun attr(context: Context, @AttrRes attr: Int, fallback: Int = Color.MAGENTA): Int =
        MaterialColors.getColor(context, attr, fallback)

    /** Black or white, whichever is more readable on [background]. */
    fun onColor(background: Int): Int =
        if (ColorUtils.calculateLuminance(background) > 0.45) Color.BLACK else Color.WHITE

    fun contrast(a: Int, b: Int): Double = ColorUtils.calculateContrast(a, b)

    /** Ensures an accent colour is visible (>= [minContrast]) on [background]. */
    fun readableOn(accent: Int, background: Int, minContrast: Double = 3.0): Int {
        if (contrast(accent, background) >= minContrast) return accent
        val towards = if (ColorUtils.calculateLuminance(background) < 0.5) Color.WHITE else Color.BLACK
        var low = 0f
        var high = 1f
        var best = accent
        repeat(12) {
            val fraction = (low + high) / 2f
            val candidate = ColorUtils.blendARGB(accent, towards, fraction)
            if (contrast(candidate, background) >= minContrast) {
                best = candidate
                high = fraction
            } else {
                low = fraction
            }
        }
        return best
    }

    fun withAlpha(color: Int, alpha: Float): Int = ColorUtils.setAlphaComponent(
        color,
        (alpha.coerceIn(0f, 1f) * 255).toInt()
    )

    fun isLight(color: Int): Boolean = ColorUtils.calculateLuminance(color) > 0.5
}
