package com.amp.kiosk.core.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.amp.kiosk.R
import java.util.Locale

/**
 * Two-dimensional saturation/brightness pad for a fixed hue: horizontal axis
 * is saturation (0 = white), vertical axis is brightness (bottom = black).
 * Touch, dpad and keyboard arrows all adjust the selection.
 */
class SaturationValueView(context: Context) : View(context) {

    var onSelectionChanged: ((saturation: Float, value: Float) -> Unit)? = null

    var hue: Float = 0f
        set(value) {
            field = ((value % 360f) + 360f) % 360f
            invalidate()
        }

    var saturation: Float = 1f
        private set

    var value: Float = 1f
        private set

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var hueShader: LinearGradient? = null
    private var shadeShader: LinearGradient? = null
    private var shaderWidth = -1
    private var shaderHeight = -1

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        contentDescription = context.getString(R.string.settings_accent_picker_sv)
    }

    fun setSelection(saturation: Float, value: Float, notify: Boolean = true) {
        this.saturation = saturation.coerceIn(0f, 1f)
        this.value = value.coerceIn(0f, 1f)
        updateDescription()
        invalidate()
        if (notify) onSelectionChanged?.invoke(this.saturation, this.value)
    }

    private fun ensureShaders() {
        if (width == shaderWidth && height == shaderHeight && hueShader != null) return
        shaderWidth = width
        shaderHeight = height
        val hueColor = AccentColors.hsvToRgb(hue, 1f, 1f)
        hueShader = LinearGradient(
            0f, 0f, width.toFloat(), 0f,
            Color.WHITE, hueColor, Shader.TileMode.CLAMP
        )
        shadeShader = LinearGradient(
            0f, 0f, 0f, height.toFloat(),
            Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        ensureShaders()
        paint.shader = hueShader
        paint.alpha = 255
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = shadeShader
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        val cx = saturation * width
        val cy = (1f - value) * height
        val radius = context.dp(12).toFloat()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = context.dp(2).toFloat()
        paint.color = Color.WHITE
        paint.alpha = 230
        canvas.drawCircle(cx, cy, radius, paint)
        paint.color = Color.BLACK
        paint.alpha = 120
        canvas.drawCircle(cx, cy, radius, paint)
        paint.style = Paint.Style.FILL
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) performClick()
                if (width <= 0 || height <= 0) return true
                val s = (event.x / width).coerceIn(0f, 1f)
                val v = 1f - (event.y / height).coerceIn(0f, 1f)
                setSelection(s, v)
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val step = 0.04f
        var handled = true
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> setSelection(saturation - step, value)
            KeyEvent.KEYCODE_DPAD_RIGHT -> setSelection(saturation + step, value)
            KeyEvent.KEYCODE_DPAD_UP -> setSelection(saturation, value + step)
            KeyEvent.KEYCODE_DPAD_DOWN -> setSelection(saturation, value - step)
            else -> handled = false
        }
        return handled || super.onKeyDown(keyCode, event)
    }

    private fun updateDescription() {
        val label = context.getString(R.string.settings_accent_picker_sv)
        contentDescription = String.format(
            Locale.US,
            "%s: saturation %d%%, brightness %d%%",
            label,
            (saturation * 100).toInt(),
            (value * 100).toInt()
        )
    }
}

/** Horizontal hue strip (0..359 degrees) with touch/dpad/keyboard support. */
class HueStripView(context: Context) : View(context) {

    var onHueChanged: ((hue: Float) -> Unit)? = null

    var hue: Float = 0f
        set(value) {
            field = ((value % 360f) + 360f) % 360f
            updateDescription()
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var gradient: LinearGradient? = null
    private var gradientWidth = -1

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        contentDescription = context.getString(R.string.settings_accent_picker_hue)
    }

    private fun ensureGradient() {
        if (width == gradientWidth && gradient != null) return
        gradientWidth = width
        val stops = IntArray(7) { i -> AccentColors.hsvToRgb(i * 60f, 1f, 1f) }
        gradient = LinearGradient(0f, 0f, width.toFloat(), 0f, stops, null, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        ensureGradient()
        paint.shader = gradient
        val corner = height / 2f
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), corner, corner, paint)
        paint.shader = null
        val x = (hue / 360f) * width
        val thumbHalf = context.dp(3).toFloat()
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.alpha = 235
        canvas.drawRoundRect(
            x - thumbHalf - context.dp(1),
            0f,
            x + thumbHalf + context.dp(1),
            height.toFloat(),
            corner,
            corner,
            paint
        )
        paint.color = AccentColors.hsvToRgb(hue, 1f, 1f)
        canvas.drawRoundRect(x - thumbHalf, context.dp(2).toFloat(), x + thumbHalf, (height - context.dp(2)).toFloat(), corner, corner, paint)
        paint.style = Paint.Style.FILL
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) performClick()
                if (width <= 0) return true
                hue = ((event.x / width).coerceIn(0f, 1f) * 360f) % 360f
                onHueChanged?.invoke(hue)
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val step = 4f
        var handled = true
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> hue -= step
            KeyEvent.KEYCODE_DPAD_RIGHT -> hue += step
            else -> handled = false
        }
        if (handled) onHueChanged?.invoke(hue)
        return handled || super.onKeyDown(keyCode, event)
    }

    private fun updateDescription() {
        val label = context.getString(R.string.settings_accent_picker_hue)
        contentDescription = String.format(Locale.US, "%s: %d°", label, hue.toInt())
    }
}
