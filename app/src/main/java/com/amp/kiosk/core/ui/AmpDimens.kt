package com.amp.kiosk.core.ui

import android.content.Context
import android.view.View
import kotlin.math.roundToInt

/** Density helpers. UI code must use these instead of raw pixel values. */
val Context.density: Float get() = resources.displayMetrics.density
val Context.scaledDensity: Float get() = resources.displayMetrics.scaledDensity

fun Context.dp(value: Number): Int = (value.toFloat() * density).roundToInt()
fun Context.dpF(value: Number): Float = value.toFloat() * density
fun Context.sp(value: Number): Int = (value.toFloat() * scaledDensity).roundToInt()

fun View.dp(value: Number): Int = context.dp(value)
fun View.dpF(value: Number): Float = context.dpF(value)

/** Resolves a window-size class from the current configuration. */
enum class AmpWindowSize {
    COMPACT,
    MEDIUM,
    EXPANDED;

    val isExpanded: Boolean get() = this == EXPANDED
    val isMediumOrLarger: Boolean get() = this != COMPACT

    companion object {
        fun of(context: Context): AmpWindowSize {
            val width = context.resources.configuration.screenWidthDp
            return when {
                width >= 840 -> EXPANDED
                width >= 600 -> MEDIUM
                else -> COMPACT
            }
        }
    }
}

fun AmpWindowSize.gridColumns(
    context: Context,
    targetItemWidthDp: Int,
    horizontalPaddingDp: Int = 20,
    minColumns: Int = 2,
    maxColumns: Int = 6
): Int {
    val usable = context.resources.configuration.screenWidthDp - horizontalPaddingDp * 2
    return (usable / targetItemWidthDp).coerceIn(minColumns, maxColumns)
}

/** True when the system asks for reduced motion. */
fun Context.animationsEnabled(): Boolean {
    val scale = android.provider.Settings.Global.getFloat(
        contentResolver,
        android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
        1f
    )
    return scale != 0f
}
