package com.amp.kiosk.core.ui

import android.content.Context
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.ViewCompat
import androidx.core.widget.TextViewCompat
import com.amp.kiosk.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.progressindicator.CircularProgressIndicator
import com.google.android.material.progressindicator.LinearProgressIndicator

/** Shared component builders so screens share one visual language. */
object AmpUi {

    fun text(
        context: Context,
        @androidx.annotation.StyleRes style: Int,
        value: CharSequence = "",
        color: Int = AmpTheme.onSurface(context)
    ): TextView = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, style)
        text = value
        setTextColor(color)
        includeFontPadding = false
    }

    fun display(context: Context, value: CharSequence = ""): TextView =
        text(context, R.style.AmpText_DisplaySmall, value)

    fun headline(context: Context, value: CharSequence = ""): TextView =
        text(context, R.style.AmpText_HeadlineSmall, value)

    fun titleLarge(context: Context, value: CharSequence = ""): TextView =
        text(context, R.style.AmpText_TitleLarge, value)

    fun titleMedium(context: Context, value: CharSequence = ""): TextView =
        text(context, R.style.AmpText_TitleMedium, value)

    fun body(context: Context, value: CharSequence = ""): TextView =
        text(context, R.style.AmpText_BodyMedium, value, AmpTheme.onSurfaceVariant(context))

    fun caption(context: Context, value: CharSequence = ""): TextView =
        text(context, R.style.AmpText_BodySmall, value, AmpTheme.onSurfaceVariant(context))

    fun label(context: Context, value: CharSequence = ""): TextView =
        text(context, R.style.AmpText_LabelLarge, value)

    fun screenTitle(context: Context, title: CharSequence, subtitle: CharSequence? = null): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(headline(context, title).apply {
                ViewCompat.setAccessibilityHeading(this, true)
            })
            if (!subtitle.isNullOrBlank()) {
                addView(caption(context, subtitle).apply {
                    setPadding(0, context.dp(4), 0, 0)
                })
            }
        }

    fun sectionHeader(
        context: Context,
        title: CharSequence,
        actionText: CharSequence? = null,
        onAction: (() -> Unit)? = null
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL
        addView(titleMedium(context, title).apply {
            ViewCompat.setAccessibilityHeading(this, true)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (actionText != null && onAction != null) {
            addView(textButton(context, actionText, onAction))
        }
    }

    fun iconButton(
        context: Context,
        @DrawableRes icon: Int,
        @StringRes descriptionRes: Int,
        onClick: () -> Unit
    ): ImageButton = ImageButton(context).apply {
        setImageResource(icon)
        contentDescription = context.getString(descriptionRes)
        background = selectableBorderless(context)
        setColorFilter(AmpTheme.onSurface(context))
        val pad = context.dp(12)
        setPadding(pad, pad, pad, pad)
        minimumWidth = context.dp(48)
        minimumHeight = context.dp(48)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setOnClickListener { onClick() }
    }

    fun iconButton(
        context: Context,
        @DrawableRes icon: Int,
        description: CharSequence,
        tint: Int = AmpTheme.onSurface(context),
        onClick: () -> Unit
    ): ImageButton = ImageButton(context).apply {
        setImageResource(icon)
        contentDescription = description
        background = selectableBorderless(context)
        setColorFilter(tint)
        val pad = context.dp(12)
        setPadding(pad, pad, pad, pad)
        minimumWidth = context.dp(48)
        minimumHeight = context.dp(48)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setOnClickListener { onClick() }
    }

    fun filledButton(
        context: Context,
        text: CharSequence,
        @DrawableRes icon: Int = 0,
        containerColor: Int = AmpTheme.accentColor(context),
        contentColor: Int = AmpColors.onColor(containerColor),
        onClick: () -> Unit
    ): MaterialButton = MaterialButton(context).apply {
        this.text = text
        setTextColor(contentColor)
        iconTint = android.content.res.ColorStateList.valueOf(contentColor)
        if (icon != 0) setIconResource(icon)
        backgroundTintList = android.content.res.ColorStateList.valueOf(containerColor)
        cornerRadius = context.dp(28)
        minHeight = context.dp(48)
        insetTop = 0
        insetBottom = 0
        isAllCaps = false
        TextViewCompat.setTextAppearance(this, R.style.AmpText_LabelLarge)
        setOnClickListener { onClick() }
    }

    fun textButton(
        context: Context,
        text: CharSequence,
        onClick: () -> Unit
    ): MaterialButton = MaterialButton(
        context,
        null,
        com.google.android.material.R.attr.borderlessButtonStyle
    ).apply {
        this.text = text
        setTextColor(AmpTheme.accentColor(context))
        iconTint = android.content.res.ColorStateList.valueOf(AmpTheme.accentColor(context))
        isAllCaps = false
        minHeight = context.dp(48)
        insetTop = 0
        insetBottom = 0
        TextViewCompat.setTextAppearance(this, R.style.AmpText_LabelLarge)
        setOnClickListener { onClick() }
    }

    fun card(
        context: Context,
        radiusDp: Int = 16,
        background: Int = AmpTheme.surfaceContainer(context),
        content: View
    ): MaterialCardView = MaterialCardView(context).apply {
        radius = context.dpF(radiusDp)
        setCardBackgroundColor(background)
        cardElevation = 0f
        strokeWidth = 0
        isClickable = false
        isFocusable = false
        addView(content)
    }

    fun divider(context: Context): View = View(context).apply {
        setBackgroundColor(AmpTheme.outline(context).let { AmpColors.withAlpha(it, 0.35f) })
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
    }

    fun stateView(
        context: Context,
        @DrawableRes icon: Int,
        title: CharSequence,
        message: CharSequence?,
        actionText: CharSequence? = null,
        onAction: (() -> Unit)? = null
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = android.view.Gravity.CENTER
        val pad = context.dp(32)
        setPadding(pad, pad, pad, pad)
        addView(ImageView(context).apply {
            setImageResource(icon)
            setColorFilter(AmpTheme.onSurfaceVariant(context))
            layoutParams = LinearLayout.LayoutParams(context.dp(56), context.dp(56))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })
        addView(titleLarge(context, title).apply {
            gravity = android.view.Gravity.CENTER
            setPadding(0, context.dp(20), 0, 0)
            ViewCompat.setAccessibilityHeading(this, true)
        })
        if (!message.isNullOrBlank()) {
            addView(body(context, message).apply {
                gravity = android.view.Gravity.CENTER
                setPadding(0, context.dp(8), 0, 0)
                maxWidth = context.dp(380)
            })
        }
        if (actionText != null && onAction != null) {
            addView(filledButton(context, actionText, onClick = onAction).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = context.dp(24) }
            })
        }
    }

    fun loadingView(context: Context, message: CharSequence): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = android.view.Gravity.CENTER
        addView(CircularProgressIndicator(context).apply {
            isIndeterminate = true
            setIndicatorColor(AmpTheme.accentColor(context))
            setTrackColor(AmpColors.withAlpha(AmpTheme.onSurfaceVariant(context), 0.18f))
        })
        addView(caption(context, message).apply {
            setPadding(0, context.dp(16), 0, 0)
            gravity = android.view.Gravity.CENTER
        })
    }

    fun progressLine(context: Context): LinearProgressIndicator = LinearProgressIndicator(context).apply {
        isIndeterminate = true
        setIndicatorColor(AmpTheme.accentColor(context))
        setTrackColor(AmpColors.withAlpha(AmpTheme.onSurfaceVariant(context), 0.16f))
        trackCornerRadius = context.dp(2)
    }

    fun selectableBorderless(context: Context): android.graphics.drawable.Drawable? {
        val tv = TypedValue()
        return if (context.theme.resolveAttribute(
                android.R.attr.selectableItemBackgroundBorderless,
                tv,
                true
            )
        ) {
            androidx.core.content.ContextCompat.getDrawable(context, tv.resourceId)
        } else null
    }

    fun selectable(context: Context): android.graphics.drawable.Drawable? {
        val tv = TypedValue()
        return if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) {
            androidx.core.content.ContextCompat.getDrawable(context, tv.resourceId)
        } else null
    }

    fun matchWrap(gravity: Int = android.view.Gravity.CENTER): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { this.gravity = gravity }

    fun wrapWrap(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

    fun centeredContent(context: Context, content: View, maxWidthDp: Int = 720): FrameLayoutWrapper =
        FrameLayoutWrapper(context, content, maxWidthDp)
}

/** Material 3 style segmented control used for Songs/Albums/Artists and sources. */
class AmpSegmentedControl(context: Context) : LinearLayout(context) {

    private val buttons = mutableListOf<MaterialButton>()
    private var selectedIndex = 0
    private var onSelected: ((Int) -> Unit)? = null

    init {
        orientation = HORIZONTAL
        setPadding(context.dp(4), context.dp(4), context.dp(4), context.dp(4))
        val shape = com.google.android.material.shape.MaterialShapeDrawable().apply {
            setFillColor(android.content.res.ColorStateList.valueOf(AmpTheme.surfaceContainer(context)))
            shapeAppearanceModel = shapeAppearanceModel.toBuilder()
                .setAllCornerSizes(context.dpF(26))
                .build()
        }
        this.background = shape
    }

    fun setItems(labels: List<CharSequence>, selected: Int, onSelected: (Int) -> Unit) {
        removeAllViews()
        buttons.clear()
        this.onSelected = onSelected
        selectedIndex = selected.coerceIn(0, labels.lastIndex.coerceAtLeast(0))
        labels.forEachIndexed { index, label ->
            val button = MaterialButton(context).apply {
                text = label
                isAllCaps = false
                isCheckable = true
                isChecked = index == selectedIndex
                minHeight = context.dp(40)
                insetTop = 0
                insetBottom = 0
                cornerRadius = context.dp(22)
                TextViewCompat.setTextAppearance(this, R.style.AmpText_LabelLarge)
                setOnClickListener {
                    select(index)
                    onSelected(index)
                }
            }
            buttons += button
            addView(
                button,
                LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = if (index == 0) 0 else context.dp(2)
                    marginEnd = if (index == labels.lastIndex) 0 else context.dp(2)
                }
            )
        }
        styleButtons()
    }

    fun select(index: Int) {
        if (index !in buttons.indices) return
        selectedIndex = index
        styleButtons()
    }

    private fun styleButtons() {
        val accent = AmpTheme.accentColor(context)
        val accentContainer = AmpTheme.accentContainer(context)
        val text = AmpTheme.onSurfaceVariant(context)
        buttons.forEachIndexed { index, button ->
            val selected = index == selectedIndex
            button.isChecked = selected
            button.backgroundTintList = android.content.res.ColorStateList.valueOf(
                if (selected) accentContainer else android.graphics.Color.TRANSPARENT
            )
            button.setTextColor(if (selected) accent else text)
            button.iconTint = android.content.res.ColorStateList.valueOf(
                if (selected) accent else text
            )
        }
    }
}

/**
 * Lightweight wrapper that centres content and caps its measure width on
 * tablets without pulling in an extra layout dependency.
 */
class FrameLayoutWrapper(
    context: Context,
    content: View,
    private val maxWidthDp: Int
) : android.widget.FrameLayout(context) {
    init {
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = android.view.Gravity.CENTER_HORIZONTAL
        }
        addView(
            content,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
            }
        )
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val max = context.dp(maxWidthDp)
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val spec = if (width > max) MeasureSpec.makeMeasureSpec(max, MeasureSpec.EXACTLY) else widthMeasureSpec
        super.onMeasure(spec, heightMeasureSpec)
    }
}
