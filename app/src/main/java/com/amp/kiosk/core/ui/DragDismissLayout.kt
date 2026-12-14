package com.amp.kiosk.core.ui

import android.content.Context
import android.graphics.Rect
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Full-screen sheet container that can be pulled down with a finger.
 *
 * A downward drag that starts inside one of [dragTargets] (in this layout's
 * coordinates) intercepts the touch stream: the whole sheet follows the
 * finger. Releasing past the distance/fling threshold animates the sheet
 * off-screen and invokes [onDismissed]; releasing short animates it back.
 * Upward drags and drags elsewhere are left to children untouched.
 */
class DragDismissLayout(context: Context) : FrameLayout(context) {

    /** Views a downward drag may start on. Evaluated per gesture. */
    var dragTargets: () -> List<View> = { emptyList() }

    /** Called once the sheet has animated off-screen. */
    var onDismissed: (() -> Unit)? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var lastY = 0f
    private var dragging = false
    private var decided = false
    private var tracker: VelocityTracker? = null

    private val locationTmp = IntArray(2)

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tracker?.recycle()
                tracker = VelocityTracker.obtain().also { it.addMovement(ev) }
                downX = ev.x
                downY = ev.y
                downTime = ev.eventTime
                lastY = ev.y
                dragging = false
                decided = false
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                tracker?.addMovement(ev)
                if (decided) return dragging
                val dy = ev.y - downY
                if (abs(dy) > touchSlop) {
                    decided = true
                    dragging = dy > 0 && hitsDragTarget(downX, downY)
                    if (dragging) {
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                }
                return false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracker?.recycle()
                tracker = null
                decided = false
                dragging = false
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        tracker?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Reached when no child consumed DOWN (e.g. empty title-bar
                // area). Consume the stream so MOVEs keep coming here instead
                // of being re-hit-tested into children below the finger.
                dragging = hitsDragTarget(ev.x, ev.y)
                decided = true
                lastY = ev.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return true
                val dy = (ev.y - downY).coerceAtLeast(0f)
                translationY = dy
                lastY = ev.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                val dy = translationY
                val elapsedMs = (ev.eventTime - downTime).coerceAtLeast(1L)
                val vy = if (dragging) dy / (elapsedMs / 1000f) else 0f
                tracker?.recycle()
                tracker = null
                dragging = false
                decided = false
                val threshold = context.dp(120).toFloat()
                if (dy > threshold || vy in 900f..100000f) {
                    animateOffScreen()
                } else {
                    animateBack()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                tracker?.recycle()
                tracker = null
                dragging = false
                decided = false
                animateBack()
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    /** Animates the sheet off the bottom; used by the close button too. */
    fun dismissAnimated() {
        animateOffScreen()
    }

    private fun animateOffScreen() {
        val targetY = maxOf(height.toFloat(), translationY + 1f)
        animate()
            .translationY(targetY)
            .setDuration(220)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                translationY = 0f
                onDismissed?.invoke()
            }
            .start()
    }

    private fun animateBack() {
        animate()
            .translationY(0f)
            .setDuration(200)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun hitsDragTarget(x: Float, y: Float): Boolean {
        val out = Rect()
        for (target in dragTargets()) {
            if (!target.isAttachedToWindow) continue
            target.getGlobalVisibleRect(out)
            val mine = IntArray(2).also { getLocationOnScreen(it) }
            target.getLocationOnScreen(locationTmp)
            val left = (locationTmp[0] - mine[0]).toFloat()
            val top = (locationTmp[1] - mine[1]).toFloat()
            if (x in left..(left + out.width()) && y in top..(top + out.height())) {
                return true
            }
        }
        return false
    }
}
