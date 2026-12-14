package com.amp.kiosk.features.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.amp.kiosk.BuildConfig
import com.amp.kiosk.R
import com.amp.kiosk.app.KioskNavigator
import com.amp.kiosk.core.preferences.AmpPreferences
import com.amp.kiosk.core.ui.AmpColors
import com.amp.kiosk.core.ui.AmpTheme
import com.amp.kiosk.core.ui.AmpUi
import com.amp.kiosk.core.ui.dp
import com.amp.kiosk.core.audio.AudioRoutes
import com.amp.kiosk.core.ui.AccentColors
import com.amp.kiosk.core.ui.HueStripView
import com.amp.kiosk.core.ui.SaturationValueView
import com.amp.kiosk.core.ui.VolumeControlView
import com.amp.kiosk.downloads.provider.DownloadProviders
import com.amp.kiosk.data.repository.LibraryStore
import com.amp.kiosk.downloads.TrackDownloadManager
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider
import kotlinx.coroutines.launch
import java.util.Locale

/** Settings: appearance, library access, downloads, kiosk and about. */
class SettingsFragment : Fragment() {

    private lateinit var prefs: AmpPreferences
    private lateinit var themeSummary: TextView
    private lateinit var accentSummary: TextView
    private lateinit var greetingSummary: TextView
    private lateinit var blurSummary: TextView
    private lateinit var providerSummary: TextView
    private lateinit var outputSummary: TextView
    private var routeObservation: AutoCloseable? = null
    private lateinit var locationSummary: TextView
    private lateinit var spotDlSummary: TextView
    private lateinit var librarySummary: TextView
    private lateinit var permissionSummary: TextView
    private lateinit var versionSummary: TextView

    private val customDirLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { requireContext().contentResolver.takePersistableUriPermission(uri, flags) }
        prefs.downloadCustomUri = uri.toString()
        prefs.downloadStorageMode = "custom"
        updateSummaries()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val context = requireContext()
        prefs = AmpPreferences(context)

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(20), context.dp(8), context.dp(20), context.dp(40))
        }

        content.addView(
            AmpUi.screenTitle(
                context,
                getString(R.string.settings_title),
                getString(R.string.app_tagline)
            ).apply { setPadding(0, 0, 0, context.dp(8)) }
        )

        content.addView(sectionHeader(context, R.string.settings_appearance))
        val appearance = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        themeSummary = summary(context)
        accentSummary = summary(context)
        appearance.addView(row(context, leadingIcon(context, R.drawable.ic_settings), R.string.settings_theme, themeSummary) {
            showThemeDialog()
        })
        appearance.addView(divider(context))
        appearance.addView(row(context, accentSwatch(context), R.string.settings_accent, accentSummary) {
            showAccentDialog()
        })
        appearance.addView(divider(context))
        appearance.addView(note(context, R.string.settings_accent_note))
        appearance.addView(divider(context))
        greetingSummary = summary(context)
        appearance.addView(row(context, leadingIcon(context, R.drawable.ic_home), R.string.settings_greeting, greetingSummary) {
            promptGreeting()
        })
        content.addView(card(context, appearance))

        content.addView(sectionHeader(context, R.string.settings_playback))
        val playback = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        playback.addView(blurSettingsRow(context))
        playback.addView(divider(context))
        playback.addView(note(context, R.string.settings_blur_note))
        content.addView(card(context, playback))

        content.addView(sectionHeader(context, R.string.settings_audio))
        val audio = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        outputSummary = summary(context)
        audio.addView(row(context, leadingIcon(context, R.drawable.ic_volume), R.string.settings_output_device, outputSummary) {
            openSoundSettings()
        })
        audio.addView(divider(context))
        audio.addView(volumeSettingsBox(context))
        content.addView(card(context, audio))

        content.addView(sectionHeader(context, R.string.settings_music))
        val music = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        librarySummary = summary(context)
        permissionSummary = summary(context)
        music.addView(row(context, leadingIcon(context, R.drawable.ic_refresh), R.string.settings_rescan, librarySummary) {
            LibraryStore.refresh()
        })
        music.addView(divider(context))
        music.addView(row(context, leadingIcon(context, R.drawable.ic_library_music), R.string.settings_permission, permissionSummary) {
            (requireActivity() as? KioskNavigator)?.requestAudioAccess()
        })
        content.addView(card(context, music))

        content.addView(sectionHeader(context, R.string.settings_downloads))
        val downloads = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        providerSummary = summary(context)
        locationSummary = summary(context)
        spotDlSummary = summary(context)
        downloads.addView(row(context, leadingIcon(context, R.drawable.ic_download), R.string.settings_download_method, providerSummary) {
            showDownloadMethodDialog()
        })
        downloads.addView(divider(context))
        downloads.addView(row(context, leadingIcon(context, R.drawable.ic_folder), R.string.settings_download_location, locationSummary) {
            showDownloadLocationDialog()
        })
        downloads.addView(divider(context))
        downloads.addView(row(context, leadingIcon(context, R.drawable.ic_spotify_cloud), R.string.settings_spotdl, spotDlSummary) {
            promptSpotDlUrl()
        })
        downloads.addView(divider(context))
        downloads.addView(note(context, R.string.settings_downloads_note))
        content.addView(card(context, downloads))

        content.addView(sectionHeader(context, R.string.settings_kiosk))
        val kiosk = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        kiosk.addView(row(context, leadingIcon(context, R.drawable.ic_home), R.string.settings_kiosk_launcher, summary(context, R.string.settings_kiosk_launcher_summary)) {
            try {
                startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, R.string.settings_launcher_unavailable, Toast.LENGTH_SHORT).show()
            }
        })
        content.addView(card(context, kiosk))

        content.addView(sectionHeader(context, R.string.settings_about))
        val about = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        versionSummary = summary(context)
        about.addView(row(context, leadingIcon(context, R.drawable.ic_music_note), R.string.app_name, versionSummary) {
            showNotices()
        })
        about.addView(divider(context))
        about.addView(row(context, leadingIcon(context, R.drawable.ic_error_outline), R.string.settings_notices, summary(context)) {
            showNotices()
        })
        content.addView(card(context, about))

        updateSummaries()
        return ScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
            addView(AmpUi.centeredContent(context, content, maxWidthDp = 760))
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                LibraryStore.state.collect { updateLibrarySummary() }
            }
        }
        routeObservation?.close()
        routeObservation = AudioRoutes.observe(requireContext()) { label ->
            if (::outputSummary.isInitialized) outputSummary.text = label
        }
    }

    override fun onDestroyView() {
        routeObservation?.close()
        routeObservation = null
        super.onDestroyView()
    }

    private fun sectionHeader(context: android.content.Context, titleRes: Int): View =
        AmpUi.sectionHeader(context, getString(titleRes)).apply {
            setPadding(context.dp(4), context.dp(20), context.dp(4), context.dp(8))
        }

    private fun card(context: android.content.Context, content: View): MaterialCardView =
        AmpUi.card(context, radiusDp = 22, content = content).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

    private fun summary(context: android.content.Context, textRes: Int? = null): TextView =
        AmpUi.caption(context, textRes?.let(context::getString).orEmpty()).apply {
            setPadding(0, context.dp(2), 0, 0)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }

    private fun leadingIcon(context: android.content.Context, iconRes: Int): View =
        ImageView(context).apply {
            setImageResource(iconRes)
            setColorFilter(AmpTheme.onSurfaceVariant(context))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

    private fun accentSwatch(context: android.content.Context): View = View(context).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(prefs.accentColorInt)
            setStroke(context.dp(1), AmpColors.withAlpha(AmpTheme.outline(context), 0.6f))
        }
    }

    private fun row(
        context: android.content.Context,
        leading: View,
        @androidx.annotation.StringRes titleRes: Int,
        summaryView: TextView,
        onClick: () -> Unit
    ): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.dp(68)
            setPadding(context.dp(16), context.dp(10), context.dp(12), context.dp(10))
            background = AmpUi.selectable(context)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        row.addView(
            leading,
            LinearLayout.LayoutParams(context.dp(24), context.dp(24)).apply {
                marginEnd = context.dp(16)
            }
        )
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(AmpUi.titleMedium(context, getString(titleRes)))
            addView(summaryView)
        }
        row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(
            ImageView(context).apply {
                setImageResource(R.drawable.ic_chevron_right)
                setColorFilter(AmpTheme.onSurfaceVariant(context))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            LinearLayout.LayoutParams(context.dp(20), context.dp(20)).apply {
                marginStart = context.dp(8)
            }
        )
        return row
    }

    private fun divider(context: android.content.Context): View =
        AmpUi.divider(context).apply {
            (layoutParams as? LinearLayout.LayoutParams)?.marginStart = context.dp(56)
        }

    private fun note(context: android.content.Context, @androidx.annotation.StringRes textRes: Int): TextView =
        AmpUi.caption(context, getString(textRes)).apply {
            setPadding(context.dp(16), context.dp(10), context.dp(16), context.dp(14))
        }

    private fun updateSummaries() {
        val context = requireContext()
        themeSummary.text = getString(
            when (prefs.themeMode) {
                "light" -> R.string.settings_theme_light
                "amoled" -> R.string.settings_theme_amoled
                "material_you" -> R.string.settings_theme_material_you
                else -> R.string.settings_theme_dark
            }
        )
        val preset = AmpTheme.AccentPreset.fromValue(prefs.accentColorInt)
        accentSummary.text = if (preset != null) {
            accentName(preset) + " · " + hex(prefs.accentColorInt)
        } else {
            hex(prefs.accentColorInt)
        }
        greetingSummary.text = prefs.customGreeting.ifBlank {
            getString(R.string.settings_greeting_auto)
        }
        blurSummary.text = getString(
            R.string.settings_blur_value_summary,
            prefs.playerBlurRadiusPx
        )
        val providers = DownloadProviders.all(prefs)
        val selectedProvider = DownloadProviders.byId(
            providers,
            DownloadProviders.resolveStoredId(providers, prefs.downloadProviderId)
        )
        providerSummary.text = selectedProvider?.let { getString(it.nameRes) }.orEmpty()
        if (::outputSummary.isInitialized) {
            outputSummary.text = AudioRoutes.routeLabel(requireContext())
        }
        updateLocationSummary()
        spotDlSummary.text = if (prefs.spotDlServerUrl.isBlank()) {
            getString(R.string.settings_spotdl_summary_off)
        } else {
            getString(R.string.settings_spotdl_summary_on, sanitizedUrl(prefs.spotDlServerUrl))
        }
        versionSummary.text = getString(
            R.string.settings_about_summary,
            BuildConfig.VERSION_NAME,
            BuildConfig.VERSION_CODE
        )
        updateLibrarySummary()
    }

    private fun updateLocationSummary() {
        val context = requireContext()
        val manager = TrackDownloadManager(context, prefs)
        locationSummary.text = when (prefs.downloadStorageMode) {
            "internal" -> getString(
                R.string.settings_storage_internal
            ) + " · " + manager.formatFreeSpace(manager.getInternalMusicDir())
            "nas_ftp" -> maskFtpUrl(prefs.downloadFtpUrl)
            "custom" -> customFolderLabel(prefs.downloadCustomUri)
            else -> {
                val sd = manager.getSdCardMusicDir()
                if (sd != null) {
                    getString(R.string.settings_storage_sd) + " · " + manager.formatFreeSpace(sd)
                } else {
                    getString(R.string.settings_storage_sd) + " · " +
                        getString(R.string.settings_storage_not_mounted)
                }
            }
        }
    }

    private fun updateLibrarySummary() {
        if (!::librarySummary.isInitialized) return
        val state = LibraryStore.state.value
        librarySummary.text = when {
            state.isLoading -> getString(R.string.settings_rescan_running)
            state.permissionDenied -> getString(R.string.settings_permission_off)
            state.errorMessage != null -> getString(R.string.settings_rescan_error)
            else -> resources.getQuantityString(
                R.plurals.settings_rescan_found,
                state.tracks.size,
                state.tracks.size
            )
        }
        permissionSummary.text = getString(
            if (state.permissionDenied) R.string.settings_permission_off
            else R.string.settings_permission_ok
        )
    }

    private fun showThemeDialog() {
        val context = requireContext()
        val modes = mutableListOf(
            "dark" to getString(R.string.settings_theme_dark),
            "light" to getString(R.string.settings_theme_light),
            "amoled" to getString(R.string.settings_theme_amoled)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            modes += "material_you" to getString(R.string.settings_theme_material_you)
        }
        val checked = modes.indexOfFirst { it.first == prefs.themeMode }.coerceAtLeast(0)
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.settings_theme_dialog)
            .setSingleChoiceItems(modes.map { it.second }.toTypedArray(), checked) { dialog, which ->
                dialog.dismiss()
                prefs.themeMode = modes[which].first
                Toast.makeText(context, R.string.settings_theme_changed, Toast.LENGTH_SHORT).show()
                requireActivity().recreate()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showAccentDialog() {
        val context = requireContext()
        val surface = AmpTheme.surface(context)
        val hsv = AccentColors.rgbToHsv(prefs.accentColorInt)
        var syncingHex = false

        fun currentColor(): Int = AccentColors.hsvToRgb(hsv)

        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(24), context.dp(8), context.dp(24), 0)
        }

        val presetRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        var applyFromPicker: (String?) -> Unit = {}
        val presetViews = mutableListOf<Pair<View, Int>>()
        AmpTheme.AccentPreset.entries.forEach { preset ->
            val swatch = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(context.dp(44), context.dp(44)).apply {
                    marginEnd = context.dp(10)
                }
                minimumWidth = context.dp(48)
                minimumHeight = context.dp(48)
                isClickable = true
                isFocusable = true
                contentDescription = accentName(preset)
                setOnClickListener {
                    val parsed = AccentColors.rgbToHsv(preset.value)
                    hsv[0] = parsed[0]; hsv[1] = parsed[1]; hsv[2] = parsed[2]
                    // Show the preset's exact hex, not the HSV round-trip.
                    applyFromPicker(AccentColors.toHex(preset.value))
                }
            }
            presetViews += swatch to preset.value
            presetRow.addView(swatch)
        }
        box.addView(presetRow)

        val svView = SaturationValueView(context).apply {
            hue = hsv[0]
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                context.dp(190)
            ).apply { topMargin = context.dp(14) }
            setSelection(hsv[1], hsv[2], notify = false)
        }
        box.addView(svView)

        val hueView = HueStripView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                context.dp(28)
            ).apply { topMargin = context.dp(10) }
        }
        hueView.hue = hsv[0]
        box.addView(hueView)

        val previewButton = com.google.android.material.button.MaterialButton(context).apply {
            text = getString(R.string.settings_accent_preview_button)
            isAllCaps = false
            minHeight = context.dp(48)
            isEnabled = false
        }
        val previewTab = TextView(context).apply {
            text = getString(R.string.settings_accent_preview_tab)
            setPadding(context.dp(16), context.dp(10), context.dp(16), context.dp(10))
            gravity = Gravity.CENTER
            minHeight = context.dp(48)
        }
        val previewRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(previewButton)
            addView(previewTab, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = context.dp(12) })
        }
        box.addView(previewRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = context.dp(14) })

        val previewProgress = com.google.android.material.progressindicator.LinearProgressIndicator(context).apply {
            max = 100
            progress = 65
            trackCornerRadius = context.dp(2)
        }
        box.addView(previewProgress, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = context.dp(10) })

        val hexInput = EditText(context).apply {
            hint = "#E53935"
            setSingleLine(true)
        }
        val hexError = AmpUi.caption(context, getString(R.string.settings_accent_invalid)).apply {
            setPadding(0, context.dp(4), 0, 0)
            isVisible = false
            setTextColor(AmpColors.attr(context, com.google.android.material.R.attr.colorError))
        }
        val hexRow = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(hexInput, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            addView(hexError)
        }
        box.addView(hexRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = context.dp(12) })

        val contrastNote = AmpUi.caption(context, getString(R.string.settings_accent_contrast_note)).apply {
            setPadding(0, context.dp(6), 0, 0)
            isVisible = false
        }
        box.addView(contrastNote)

        fun refreshPreview() {
            val raw = currentColor()
            val adjusted = AmpColors.readableOn(raw, surface, 3.0)
            val onAdjusted = AmpColors.onColor(adjusted)
            previewButton.backgroundTintList = android.content.res.ColorStateList.valueOf(adjusted)
            previewButton.setTextColor(onAdjusted)
            previewTab.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = context.dp(999).toFloat()
                setColor(adjusted)
            }
            previewTab.setTextColor(onAdjusted)
            previewProgress.setIndicatorColor(adjusted)
            contrastNote.isVisible = adjusted != raw
            presetViews.forEach { (view, value) ->
                val selected = value == raw
                view.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(value)
                    setStroke(
                        context.dp(if (selected) 3 else 1),
                        if (selected) AmpColors.onColor(value) else AmpColors.withAlpha(AmpTheme.outline(context), 0.6f)
                    )
                }
            }
        }

        applyFromPicker = { exactHex ->
            svView.hue = hsv[0]
            svView.setSelection(hsv[1], hsv[2], notify = false)
            hueView.hue = hsv[0]
            syncingHex = true
            hexInput.setText(exactHex ?: AccentColors.toHex(currentColor()))
            hexInput.setSelection(hexInput.text.length)
            syncingHex = false
            hexError.isVisible = false
            hexInput.error = null
            refreshPreview()
        }

        svView.onSelectionChanged = { saturation, value ->
            hsv[1] = saturation
            hsv[2] = value
            syncingHex = true
            hexInput.setText(AccentColors.toHex(currentColor()))
            hexInput.setSelection(hexInput.text.length)
            syncingHex = false
            hexError.isVisible = false
            refreshPreview()
        }
        hueView.onHueChanged = { hue ->
            hsv[0] = hue
            svView.hue = hue
            syncingHex = true
            hexInput.setText(AccentColors.toHex(currentColor()))
            hexInput.setSelection(hexInput.text.length)
            syncingHex = false
            hexError.isVisible = false
            refreshPreview()
        }
        hexInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) {
                if (syncingHex) return
                val raw = s?.toString().orEmpty()
                val parsed = AccentColors.parseHex(raw)
                if (parsed != null) {
                    val parsedHsv = AccentColors.rgbToHsv(parsed)
                    hsv[0] = parsedHsv[0]; hsv[1] = parsedHsv[1]; hsv[2] = parsedHsv[2]
                    svView.hue = hsv[0]
                    svView.setSelection(hsv[1], hsv[2], notify = false)
                    hueView.hue = hsv[0]
                    hexError.isVisible = false
                    hexInput.error = null
                    refreshPreview()
                } else {
                    hexError.isVisible = raw.isNotBlank()
                }
            }
        })

        hexInput.setText(AccentColors.toHex(prefs.accentColorInt))
        hexInput.setSelection(hexInput.text.length)
        refreshPreview()

        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.settings_accent_dialog)
            .setView(wrapDialogContent(context, box))
            .setPositiveButton(R.string.ok, null)
            .setNegativeButton(R.string.cancel, null)
            .setNeutralButton(R.string.settings_accent_reset_default, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val parsed = AccentColors.parseHex(hexInput.text.toString())
                if (parsed == null) {
                    hexInput.error = getString(R.string.settings_accent_invalid)
                    hexError.isVisible = true
                } else {
                    prefs.accentColorInt = parsed
                    dialog.dismiss()
                    requireActivity().recreate()
                }
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val parsed = AccentColors.rgbToHsv(AccentColors.DEFAULT)
                hsv[0] = parsed[0]; hsv[1] = parsed[1]; hsv[2] = parsed[2]
                applyFromPicker(AccentColors.toHex(AccentColors.DEFAULT))
            }
        }
        dialog.show()
    }

    private fun blurSettingsRow(context: android.content.Context): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(16), context.dp(14), context.dp(16), context.dp(6))
        }
        box.addView(AmpUi.titleMedium(context, getString(R.string.settings_blur_title)))
        blurSummary = AmpUi.caption(context).apply { setPadding(0, context.dp(2), 0, 0) }
        box.addView(blurSummary)
        val slider = Slider(context).apply {
            valueFrom = AmpPreferences.MIN_BLUR_RADIUS_PX.toFloat()
            valueTo = AmpPreferences.MAX_BLUR_RADIUS_PX.toFloat()
            stepSize = 1f
            value = prefs.playerBlurRadiusPx.toFloat()
            contentDescription = getString(R.string.settings_blur_title)
            addOnChangeListener { _, value, fromUser ->
                if (fromUser) {
                    prefs.playerBlurRadiusPx = value.toInt()
                    blurSummary.text = getString(
                        R.string.settings_blur_value_summary,
                        value.toInt()
                    )
                }
            }
        }
        box.addView(slider, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = context.dp(6) })
        return box
    }

    private fun promptGreeting() {
        val context = requireContext()
        val input = EditText(context).apply {
            hint = getString(R.string.settings_greeting_hint)
            setText(prefs.customGreeting)
            setSingleLine(true)
            setSelection(text.length)
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(AmpUi.caption(context, getString(R.string.settings_greeting_note)))
            addView(input, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(12) })
        }
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.settings_greeting_dialog)
            .setView(wrapDialogContent(context, box))
            .setPositiveButton(R.string.ok, null)
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                prefs.customGreeting = input.text.toString()
                dialog.dismiss()
                updateSummaries()
            }
        }
        dialog.show()
    }

    private fun volumeSettingsBox(context: android.content.Context): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(16), context.dp(14), context.dp(16), context.dp(6))
        }
        box.addView(AmpUi.titleMedium(context, getString(R.string.settings_volume_title)))
        box.addView(VolumeControlView(context), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = context.dp(8) })
        box.addView(AmpUi.caption(context, getString(R.string.settings_volume_note)).apply {
            setPadding(0, context.dp(4), 0, context.dp(10))
        })
        return box
    }

    private fun openSoundSettings() {
        try {
            startActivity(Intent(Settings.ACTION_SOUND_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(requireContext(), R.string.settings_sound_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showDownloadMethodDialog() {
        val context = requireContext()
        val providers = DownloadProviders.all(prefs)
        val selectedId = DownloadProviders.resolveStoredId(providers, prefs.downloadProviderId)
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(20), context.dp(8), context.dp(20), 0)
        }
        lateinit var dialog: AlertDialog
        providers.forEach { provider ->
            val available = provider.isAvailable
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = context.dp(64)
                setPadding(0, context.dp(6), 0, context.dp(6))
                if (available) {
                    background = AmpUi.selectable(context)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        prefs.downloadProviderId = provider.id
                        dialog.dismiss()
                        updateSummaries()
                    }
                }
                alpha = if (available) 1f else 0.45f
            }
            row.addView(RadioButton(context).apply {
                text = getString(provider.nameRes)
                isChecked = provider.id == selectedId
                isClickable = false
                isEnabled = available
                setTextColor(AmpTheme.onSurface(context))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = context.dp(8)
            })
            val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            column.addView(AmpUi.caption(context, getString(provider.descriptionRes)))
            val unavailableReason = provider.unavailableReasonRes
            if (!available && unavailableReason != null) {
                column.addView(AmpUi.caption(
                    context,
                    getString(R.string.provider_unavailable) + " — " +
                        getString(unavailableReason)
                ).apply { setPadding(0, context.dp(2), 0, 0) })
            }
            row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(row)
        }
        dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.settings_download_method_dialog)
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.show()
    }

    private fun showDownloadLocationDialog() {
        val context = requireContext()
        val manager = TrackDownloadManager(context, prefs)
        val options = listOf(
            Triple("internal", getString(R.string.settings_storage_internal), manager.formatFreeSpace(manager.getInternalMusicDir())),
            Triple("sd_card", getString(R.string.settings_storage_sd), manager.getSdCardMusicDir()?.let(manager::formatFreeSpace)),
            Triple("nas_ftp", getString(R.string.settings_storage_nas), null),
            Triple("custom", getString(R.string.settings_storage_custom), null)
        )
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(20), context.dp(8), context.dp(20), 0)
        }
        lateinit var dialog: AlertDialog
        options.forEach { (mode, label, free) ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = context.dp(56)
                background = AmpUi.selectable(context)
                setOnClickListener {
                    dialog.dismiss()
                    when (mode) {
                        "nas_ftp" -> promptFtp()
                        "custom" -> customDirLauncher.launch(null)
                        else -> {
                            prefs.downloadStorageMode = mode
                            updateSummaries()
                        }
                    }
                }
            }
            row.addView(RadioButton(context).apply {
                text = label
                isChecked = prefs.downloadStorageMode == mode
                isClickable = false
                setTextColor(AmpTheme.onSurface(context))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (free != null) {
                row.addView(AmpUi.caption(context, free))
            }
            box.addView(row)
        }
        dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.settings_download_location_dialog)
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.show()
    }

    private fun promptFtp() {
        val context = requireContext()
        val storedUrl = prefs.downloadFtpUrl
        val hasStoredCredentials = storedUrl.contains('@')
        val input = EditText(context).apply {
            hint = getString(R.string.settings_nas_hint)
            setText(sanitizedUrl(storedUrl))
            setSingleLine(true)
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(AmpUi.caption(context, getString(R.string.settings_nas_note)))
            if (hasStoredCredentials) {
                addView(AmpUi.caption(context, getString(R.string.settings_credentials_kept)).apply {
                    setPadding(0, context.dp(6), 0, 0)
                })
            }
            addView(input, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(12) })
        }
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.settings_nas_dialog)
            .setView(wrapDialogContent(context, box))
            .setPositiveButton(R.string.ok, null)
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val raw = input.text.toString().trim()
                val uri = runCatching { Uri.parse(raw) }.getOrNull()
                if (uri == null || !uri.scheme.equals("ftp", true) || uri.host.isNullOrBlank()) {
                    input.error = getString(R.string.settings_nas_invalid)
                } else {
                    prefs.downloadFtpUrl = withStoredCredentials(raw, storedUrl)
                    prefs.downloadStorageMode = "nas_ftp"
                    dialog.dismiss()
                    updateSummaries()
                }
            }
        }
        dialog.show()
    }

    private fun promptSpotDlUrl() {
        val context = requireContext()
        val storedUrl = prefs.spotDlServerUrl
        val hasStoredCredentials = storedUrl.contains('@')
        val input = EditText(context).apply {
            hint = "http://192.168.1.10:8800"
            setText(sanitizedUrl(storedUrl))
            setSingleLine(true)
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(AmpUi.caption(context, getString(R.string.settings_spotdl_message)))
            if (hasStoredCredentials) {
                addView(AmpUi.caption(context, getString(R.string.settings_credentials_kept)).apply {
                    setPadding(0, context.dp(6), 0, 0)
                })
            }
            addView(input, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(12) })
        }
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.settings_spotdl_dialog)
            .setView(wrapDialogContent(context, box))
            .setPositiveButton(R.string.ok, null)
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val raw = input.text.toString().trim()
                if (raw.isBlank()) {
                    prefs.spotDlServerUrl = ""
                    dialog.dismiss()
                    updateSummaries()
                    return@setOnClickListener
                }
                val uri = runCatching { Uri.parse(raw) }.getOrNull()
                if (uri == null || !(uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) ||
                    uri.host.isNullOrBlank()
                ) {
                    input.error = getString(R.string.settings_spotdl_invalid)
                } else {
                    prefs.spotDlServerUrl = withStoredCredentials(raw, storedUrl).trimEnd('/')
                    dialog.dismiss()
                    updateSummaries()
                }
            }
        }
        dialog.show()
    }

    private fun showNotices() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.settings_about_dialog)
            .setMessage(R.string.settings_notices_body)
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun wrapDialogContent(context: android.content.Context, content: View): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(24), context.dp(8), context.dp(24), 0)
            addView(content)
        }

    private fun accentName(preset: AmpTheme.AccentPreset): String = getString(
        when (preset) {
            AmpTheme.AccentPreset.RED -> R.string.settings_accent_red
            AmpTheme.AccentPreset.PURPLE -> R.string.settings_accent_purple
            AmpTheme.AccentPreset.GREEN -> R.string.settings_accent_green
            AmpTheme.AccentPreset.BLUE -> R.string.settings_accent_blue
            AmpTheme.AccentPreset.AMBER -> R.string.settings_accent_amber
            AmpTheme.AccentPreset.TEAL -> R.string.settings_accent_teal
        }
    )

    private fun hex(value: Int): String =
        String.format(Locale.US, "#%06X", 0xFFFFFF and value)

    private fun maskFtpUrl(raw: String): String {
        if (raw.isBlank()) return getString(R.string.settings_storage_not_selected)
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return getString(R.string.settings_storage_nas)
        val host = uri.host ?: return getString(R.string.settings_storage_nas)
        val port = if (uri.port > 0) ":${uri.port}" else ""
        val path = uri.path.orEmpty()
        return getString(R.string.settings_ftp_masked, "ftp://$host$port$path")
    }

    /** Drops user-info so credentials are never rendered in summaries or edit fields. */
    private fun sanitizedUrl(raw: String): String {
        if (raw.isBlank()) return raw
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return raw
        if (uri.userInfo.isNullOrBlank()) return raw
        val authority = uri.encodedAuthority?.substringAfterLast('@') ?: return raw
        return uri.buildUpon().encodedAuthority(authority).build().toString()
    }

    /** Reapplies saved credentials when the user edits a URL without retyping them. */
    private fun withStoredCredentials(entered: String, stored: String): String {
        if (entered.isBlank() || stored.isBlank()) return entered
        val enteredUri = runCatching { Uri.parse(entered) }.getOrNull() ?: return entered
        val storedUri = runCatching { Uri.parse(stored) }.getOrNull() ?: return entered
        if (!enteredUri.userInfo.isNullOrBlank()) return entered
        val storedUser = storedUri.encodedUserInfo ?: return entered
        if (!enteredUri.scheme.equals(storedUri.scheme, true)) return entered
        if (!enteredUri.host.equals(storedUri.host, true)) return entered
        if (enteredUri.port != storedUri.port) return entered
        val enteredAuthority = enteredUri.encodedAuthority ?: return entered
        return enteredUri.buildUpon()
            .encodedAuthority("$storedUser@$enteredAuthority")
            .build()
            .toString()
    }

    private fun customFolderLabel(raw: String): String {
        if (raw.isBlank()) return getString(R.string.settings_storage_not_selected)
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return getString(R.string.settings_custom_folder)
        val name = uri.lastPathSegment?.substringAfterLast(':')?.takeIf { it.isNotBlank() }
            ?: getString(R.string.settings_custom_folder)
        return getString(R.string.settings_custom_folder) + " · " + name
    }
}
