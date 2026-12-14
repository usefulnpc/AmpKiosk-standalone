package com.amp.kiosk.core.ui

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.annotation.AttrRes
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.amp.kiosk.R
import com.amp.kiosk.core.preferences.AmpPreferences
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors

/**
 * Centralised AMP theme resolution.
 *
 * Theme mode and accent are user preferences. The base theme is applied
 * before `super.onCreate`; Material You dynamic colours are applied before
 * the content view is inflated. All component colours come from semantic
 * Material 3 roles.
 */
object AmpTheme {

    enum class AccentPreset(
        val value: Int,
        val darkOverlay: Int,
        val lightOverlay: Int
    ) {
        RED(0xFFE53935.toInt(), R.style.ThemeOverlay_Amp_Accent_Red, R.style.ThemeOverlay_Amp_Accent_Red_Light),
        PURPLE(0xFFB39DDB.toInt(), R.style.ThemeOverlay_Amp_Accent_Purple, R.style.ThemeOverlay_Amp_Accent_Purple_Light),
        GREEN(0xFF1DB954.toInt(), R.style.ThemeOverlay_Amp_Accent_Green, R.style.ThemeOverlay_Amp_Accent_Green_Light),
        BLUE(0xFF2979FF.toInt(), R.style.ThemeOverlay_Amp_Accent_Blue, R.style.ThemeOverlay_Amp_Accent_Blue_Light),
        AMBER(0xFFFFB300.toInt(), R.style.ThemeOverlay_Amp_Accent_Amber, R.style.ThemeOverlay_Amp_Accent_Amber_Light),
        TEAL(0xFF00BFA5.toInt(), R.style.ThemeOverlay_Amp_Accent_Teal, R.style.ThemeOverlay_Amp_Accent_Teal_Light);

        companion object {
            fun fromValue(value: Int): AccentPreset? = entries.firstOrNull { it.value == value }
            val swatches: List<AccentPreset> get() = entries.toList()
        }
    }

    fun applyActivityTheme(activity: Activity) {
        val prefs = AmpPreferences(activity)
        val mode = prefs.themeMode
        val themeRes = when (mode) {
            "light" -> R.style.Theme_AmpKiosk_Light
            "amoled" -> R.style.Theme_AmpKiosk_Amoled
            "material_you" -> R.style.Theme_AmpKiosk_MaterialYou
            else -> R.style.Theme_AmpKiosk
        }
        activity.setTheme(themeRes)

        if (mode != "material_you") {
            val preset = AccentPreset.fromValue(prefs.accentColorInt)
            if (preset != null) {
                val overlay = if (isDarkMode(mode)) preset.darkOverlay else preset.lightOverlay
                activity.theme.applyStyle(overlay, true)
            }
        }
    }

    /** Apply wallpaper-based colours for Material You (API 31+). */
    fun applyDynamicColors(activity: Activity) {
        if (AmpPreferences(activity).themeMode != "material_you") return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        DynamicColors.applyToActivityIfAvailable(activity)
    }

    fun isDark(context: Context): Boolean {
        val mode = AmpPreferences(context).themeMode
        return if (mode == "material_you") {
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            night == Configuration.UI_MODE_NIGHT_YES
        } else {
            mode != "light"
        }
    }

    private fun isDarkMode(mode: String): Boolean = mode != "light"

    fun color(context: Context, @AttrRes attr: Int, fallback: Int): Int =
        MaterialColors.getColor(context, attr, fallback)

    fun primary(context: Context): Int = color(
        context,
        com.google.android.material.R.attr.colorPrimary,
        context.getColor(if (isDark(context)) R.color.amp_dark_primary else R.color.amp_light_primary)
    )

    fun onPrimary(context: Context): Int = color(
        context,
        com.google.android.material.R.attr.colorOnPrimary,
        context.getColor(if (isDark(context)) R.color.amp_dark_on_primary else R.color.amp_light_on_primary)
    )

    fun surface(context: Context): Int = color(
        context,
        com.google.android.material.R.attr.colorSurface,
        context.getColor(if (isDark(context)) R.color.amp_dark_surface else R.color.amp_light_surface)
    )

    fun background(context: Context): Int = color(
        context,
        android.R.attr.colorBackground,
        context.getColor(if (isDark(context)) R.color.amp_dark_background else R.color.amp_light_background)
    )

    fun surfaceContainer(context: Context): Int = color(
        context,
        com.google.android.material.R.attr.colorSurfaceContainer,
        context.getColor(if (isDark(context)) R.color.amp_dark_surface_container else R.color.amp_light_surface_container)
    )

    fun surfaceContainerHigh(context: Context): Int = color(
        context,
        com.google.android.material.R.attr.colorSurfaceContainerHigh,
        context.getColor(if (isDark(context)) R.color.amp_dark_surface_container_high else R.color.amp_light_surface_container_high)
    )

    fun onSurface(context: Context): Int = color(
        context,
        com.google.android.material.R.attr.colorOnSurface,
        context.getColor(if (isDark(context)) R.color.amp_dark_on_surface else R.color.amp_light_on_surface)
    )

    fun onSurfaceVariant(context: Context): Int = color(
        context,
        com.google.android.material.R.attr.colorOnSurfaceVariant,
        context.getColor(if (isDark(context)) R.color.amp_dark_on_surface_variant else R.color.amp_light_on_surface_variant)
    )

    fun outline(context: Context): Int = color(
        context,
        com.google.android.material.R.attr.colorOutline,
        context.getColor(if (isDark(context)) R.color.amp_dark_outline else R.color.amp_light_outline)
    )

    fun error(context: Context): Int = color(
        context,
        com.google.android.material.R.attr.colorError,
        context.getColor(if (isDark(context)) R.color.amp_dark_error else R.color.amp_light_error)
    )

    /**
     * Accent used by AMP components. Preset accents resolve through their
     * theme overlay; custom accents are contrast-adjusted against the
     * current surface so they remain readable.
     */
    fun accentColor(context: Context): Int {
        val prefs = AmpPreferences(context)
        if (prefs.themeMode == "material_you") return primary(context)
        val preset = AccentPreset.fromValue(prefs.accentColorInt)
        if (preset != null) return primary(context)
        return AmpColors.readableOn(prefs.accentColorInt, surface(context), 3.0)
    }

    fun onAccent(context: Context): Int = AmpColors.onColor(accentColor(context))

    fun accentContainer(context: Context): Int =
        AmpColors.withAlpha(accentColor(context), if (isDark(context)) 0.24f else 0.16f)

    /** Applies system-bar icon contrast for the current theme. */
    fun applySystemBarAppearance(activity: Activity) {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        val light = !isDark(activity)
        controller.isAppearanceLightStatusBars = light
        controller.isAppearanceLightNavigationBars = light
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
    }

    // Legacy aliases used by older call sites.
    fun textPrimary(context: Context): Int = onSurface(context)
    fun textSecondary(context: Context): Int = onSurfaceVariant(context)
    fun surfaceColor(context: Context): Int = surface(context)
    fun surfaceElevatedColor(context: Context): Int = surfaceContainer(context)
}
