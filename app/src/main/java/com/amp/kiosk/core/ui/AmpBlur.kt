package com.amp.kiosk.core.ui

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min

/**
 * Manual bitmap blur for the player background. Works on every API level
 * (RenderEffect blur needs API 31+, but the kiosk also runs on API 29),
 * so the bitmap is downscaled first, blurred at the small size with a
 * separable box blur (3 passes, approximating a Gaussian), and let the
 * ImageView upscale it smoothly.
 */
object AmpBlur {

    private const val TARGET_WIDTH_PX = 144
    private const val MAX_SCALED_RADIUS = 24
    private const val PASSES = 3

    /**
     * Returns a downscaled copy of [source] blurred by [radiusPx] (expressed
     * in full-resolution pixels). Radius 0 returns the downscaled source
     * unblurred. The result is owned by the caller.
     */
    fun blurredCopy(source: Bitmap, radiusPx: Int): Bitmap {
        val scale = TARGET_WIDTH_PX.toFloat() / max(source.width, 1)
        val scaledW = max(1, (source.width * scale).toInt())
        val scaledH = max(1, (source.height * scale).toInt())
        val scaled = Bitmap.createScaledBitmap(source, scaledW, scaledH, true)
        if (radiusPx <= 0) return scaled
        val scaledRadius = (radiusPx * scale).toInt().coerceIn(1, MAX_SCALED_RADIUS)
        return boxBlur(scaled, scaledRadius)
    }

    private fun boxBlur(source: Bitmap, radius: Int): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= 1 || h <= 1) return source
        var pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        repeat(PASSES) {
            pixels = horizontalPass(pixels, w, h, radius)
            pixels = verticalPass(pixels, w, h, radius)
        }
        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        result.setPixels(pixels, 0, w, 0, 0, w, h)
        source.recycle()
        return result
    }

    private fun horizontalPass(src: IntArray, w: Int, h: Int, r: Int): IntArray {
        val dst = IntArray(src.size)
        val count = 2 * r + 1
        for (y in 0 until h) {
            val row = y * w
            var sumR = 0
            var sumG = 0
            var sumB = 0
            for (i in -r..r) {
                val v = src[row + i.coerceIn(0, w - 1)]
                sumR += (v shr 16) and 0xFF
                sumG += (v shr 8) and 0xFF
                sumB += v and 0xFF
            }
            for (x in 0 until w) {
                dst[row + x] = (src[row + x] and 0xFF000000.toInt()) or
                    (((sumR / count) shl 16) and 0xFF0000) or
                    (((sumG / count) shl 8) and 0xFF00) or
                    ((sumB / count) and 0xFF)
                val removeIdx = (x - r).coerceIn(0, w - 1)
                val addIdx = (x + r + 1).coerceIn(0, w - 1)
                val rv = src[row + removeIdx]
                val av = src[row + addIdx]
                sumR += ((av shr 16) and 0xFF) - ((rv shr 16) and 0xFF)
                sumG += ((av shr 8) and 0xFF) - ((rv shr 8) and 0xFF)
                sumB += (av and 0xFF) - (rv and 0xFF)
            }
        }
        return dst
    }

    private fun verticalPass(src: IntArray, w: Int, h: Int, r: Int): IntArray {
        val dst = IntArray(src.size)
        val count = 2 * r + 1
        for (x in 0 until w) {
            var sumR = 0
            var sumG = 0
            var sumB = 0
            for (i in -r..r) {
                val v = src[i.coerceIn(0, h - 1) * w + x]
                sumR += (v shr 16) and 0xFF
                sumG += (v shr 8) and 0xFF
                sumB += v and 0xFF
            }
            for (y in 0 until h) {
                val idx = y * w + x
                dst[idx] = (src[idx] and 0xFF000000.toInt()) or
                    (((sumR / count) shl 16) and 0xFF0000) or
                    (((sumG / count) shl 8) and 0xFF00) or
                    ((sumB / count) and 0xFF)
                val removeIdx = (y - r).coerceIn(0, h - 1)
                val addIdx = (y + r + 1).coerceIn(0, h - 1)
                val rv = src[removeIdx * w + x]
                val av = src[addIdx * w + x]
                sumR += ((av shr 16) and 0xFF) - ((rv shr 16) and 0xFF)
                sumG += ((av shr 8) and 0xFF) - ((rv shr 8) and 0xFF)
                sumB += (av and 0xFF) - (rv and 0xFF)
            }
        }
        return dst
    }
}
