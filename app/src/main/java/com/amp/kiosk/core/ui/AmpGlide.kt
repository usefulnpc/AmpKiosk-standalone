package com.amp.kiosk.core.ui

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.widget.ImageView
import com.amp.kiosk.R
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition

/**
 * Artwork loading with size-bounded decoding and a stable cache key.
 * Guards against re-loading the same URI from a 500 ms playback ticker.
 */
object AmpGlide {

    fun loadArt(
        view: ImageView,
        uri: Any?,
        targetPx: Int,
        radiusDp: Float,
        description: CharSequence? = null,
        crossfade: Boolean = true
    ) {
        val key = buildString {
            append(uri?.toString().orEmpty())
            append('|').append(targetPx)
            append('|').append(radiusDp)
        }
        if (description != null) view.contentDescription = description
        val previous = view.getTag(R.id.amp_art_key)
        if (previous == key && view.drawable != null) return
        view.setTag(R.id.amp_art_key, key)

        val radiusPx = view.context.dp(radiusDp.toInt())
        val options = RequestOptions()
            .placeholder(R.drawable.ic_artwork_placeholder)
            .error(R.drawable.ic_artwork_placeholder)
            .diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.AUTOMATIC)
            .override(targetPx.coerceAtLeast(1))
        if (radiusPx > 0) {
            options.transform(CenterCrop(), RoundedCorners(radiusPx))
        } else {
            options.transform(CenterCrop())
        }

        val request = Glide.with(view)
            .load(uri)
            .apply(options)
        if (crossfade) request.transition(DrawableTransitionOptions.withCrossFade(160))
        request.into(view)
    }

    fun clear(view: ImageView) {
        view.setTag(R.id.amp_art_key, null)
        Glide.with(view).clear(view)
    }

    /**
     * Loads a bounded bitmap for processing (e.g. blurred player background).
     * A new call on the same view cancels the previous request; the callback
     * always fires on the main thread, with null on failure.
     */
    fun loadBitmap(
        view: ImageView,
        uri: Any?,
        sizePx: Int,
        onResult: (Bitmap?) -> Unit
    ) {
        val previous = view.getTag(R.id.amp_bitmap_target) as? CustomTarget<*>
        if (previous != null) Glide.with(view).clear(previous)
        val target = object : CustomTarget<Bitmap>(sizePx, sizePx) {
            override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                onResult(resource)
            }

            override fun onLoadFailed(errorDrawable: Drawable?) {
                onResult(null)
            }

            override fun onLoadCleared(placeholder: Drawable?) = Unit
        }
        view.setTag(R.id.amp_bitmap_target, target)
        Glide.with(view)
            .asBitmap()
            .load(uri)
            .override(sizePx, sizePx)
            .centerCrop()
            .diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.AUTOMATIC)
            .into(target)
    }
}
