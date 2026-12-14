package com.amp.kiosk.core.ui

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.amp.kiosk.R
import com.amp.kiosk.core.audio.AudioRoutes
import com.google.android.material.slider.Slider

/**
 * Device media-volume control bound to the active audio route. Shows the
 * route label and current level, moves `STREAM_MUSIC` through AudioManager,
 * and stays in sync with system volume changes (hardware keys, quick
 * settings) via a settings observer, with an update guard so slider drags
 * and observer callbacks can't feed back into each other. Registration is
 * tied to attach/detach, so hosts only need to add the view.
 */
class VolumeControlView(context: Context) : LinearLayout(context) {

    /** Extra hook for hosts that also mirror volume into the player. */
    var onUserVolumeChanged: ((level: Int, max: Int) -> Unit)? = null

    private val audioManager = context.getSystemService(android.media.AudioManager::class.java)
    private val routeView: TextView
    private val percentView: TextView
    private val slider: Slider

    private var applyingFromSlider = false
    private var routeObservation: AutoCloseable? = null
    private var volumeObserver: ContentObserver? = null

    init {
        orientation = LinearLayout.VERTICAL
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            ImageView(context).apply {
                setImageResource(R.drawable.ic_volume)
                setColorFilter(AmpTheme.onSurfaceVariant(context))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            LayoutParams(context.dp(24), context.dp(24)).apply { marginEnd = context.dp(10) }
        )
        routeView = AmpUi.caption(context).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        header.addView(routeView, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        percentView = AmpUi.caption(context)
        header.addView(percentView)
        addView(header)

        slider = Slider(context).apply {
            valueFrom = 0f
            stepSize = 1f
            isTickVisible = false
            addOnChangeListener { _, value, fromUser ->
                if (fromUser) {
                    applyingFromSlider = true
                    try {
                        setSystemVolume(value.toInt())
                    } finally {
                        applyingFromSlider = false
                    }
                }
                updatePercent(value.toInt())
            }
            addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: Slider) = Unit
                override fun onStopTrackingTouch(slider: Slider) {
                    onUserVolumeChanged?.invoke(slider.value.toInt(), slider.valueTo.toInt())
                }
            })
        }
        addView(
            slider,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        refresh()
    }

    private fun maxVolume(): Int =
        audioManager?.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 1

    private fun currentVolume(): Int =
        audioManager?.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) ?: 0

    private fun setSystemVolume(level: Int) {
        audioManager?.setStreamVolume(
            android.media.AudioManager.STREAM_MUSIC,
            level.coerceIn(0, maxVolume()),
            0
        )
    }

    private fun updatePercent(level: Int) {
        val max = maxVolume()
        val pct = if (max > 0) (level * 100 / max).coerceIn(0, 100) else 0
        percentView.text = context.getString(R.string.volume_percent, pct)
        slider.contentDescription = context.getString(
            R.string.volume_level_summary,
            routeView.text,
            pct
        )
    }

    /** Re-reads route, range and level from the system (call on resume). */
    fun refresh() {
        routeView.text = AudioRoutes.routeLabel(context)
        val max = maxVolume()
        if (slider.valueTo != max.toFloat()) slider.valueTo = max.toFloat()
        val level = currentVolume().coerceIn(0, max)
        if (slider.value != level.toFloat()) slider.value = level.toFloat()
        updatePercent(level)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        routeObservation?.close()
        routeObservation = AudioRoutes.observe(context) { label ->
            routeView.text = label
            updatePercent(slider.value.toInt())
        }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                if (!applyingFromSlider) refresh()
            }
        }
        volumeObserver = observer
        runCatching {
            // VOLUME_SETTINGS_URI is not public on every API level; observing
            // the system settings table (with descendants) catches the
            // per-stream volume writes regardless.
            context.contentResolver.registerContentObserver(
                Settings.System.CONTENT_URI,
                true,
                observer
            )
        }
        refresh()
    }

    override fun onDetachedFromWindow() {
        routeObservation?.close()
        routeObservation = null
        volumeObserver?.let {
            runCatching { context.contentResolver.unregisterContentObserver(it) }
        }
        volumeObserver = null
        super.onDetachedFromWindow()
    }
}
