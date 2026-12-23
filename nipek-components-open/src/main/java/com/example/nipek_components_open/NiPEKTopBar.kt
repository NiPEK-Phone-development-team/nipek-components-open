package com.example.nipek_components_open

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Insets
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** A screen header with a full-width fade and optional start and end content. */
class NiPEKTopBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    /** Brightness of the screen behind the header. AUTO uses the current theme. */
    enum class BackgroundTone { AUTO, LIGHT, DARK }

    /** The fade tail begins below the title and action row. Colors are Android ARGB values. */
    data class Style(
        val minimumRowHeightDp: Float = 56f,
        val fadeTailDp: Float = 72f,
        val horizontalPaddingDp: Float = 16f,
        val actionSpacingDp: Float = 12f,
        val titleTextSizeSp: Float = 22f,
        val titleMaxLines: Int = 1,
        val backgroundTone: BackgroundTone = BackgroundTone.AUTO,
        val gradientColor: Int? = null,
        val foregroundColor: Int? = null,
    ) {
        init {
            require(minimumRowHeightDp.isFinite() && minimumRowHeightDp > 0f)
            require(fadeTailDp.isFinite() && fadeTailDp > 0f)
            require(horizontalPaddingDp.isFinite() && horizontalPaddingDp >= 0f)
            require(actionSpacingDp.isFinite() && actionSpacingDp >= 0f)
            require(titleTextSizeSp.isFinite() && titleTextSizeSp > 0f)
            require(titleMaxLines > 0)
        }
    }

    private val titleView = TextView(context).apply {
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        ellipsize = TextUtils.TruncateAt.END
        isAccessibilityHeading = true
        visibility = INVISIBLE
    }

    private val row: LinearLayout = object : LinearLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) return
            val start = startContent?.takeUnless { it.visibility == GONE }
            val end = endContent?.takeUnless { it.visibility == GONE }
            val startParams = start?.layoutParams as? LinearLayout.LayoutParams
            val endParams = end?.layoutParams as? LinearLayout.LayoutParams
            val available = (measuredWidth - paddingLeft - paddingRight -
                (startParams?.marginEnd ?: 0) - (endParams?.marginStart ?: 0)).coerceAtLeast(0)
            val startWidth = start?.measuredWidth ?: 0
            val endWidth = end?.measuredWidth ?: 0
            // Protect a short title even when both actions have very long labels.
            val reserve = if (titleView.visibility == VISIBLE) {
                minOf(dp(48f), (available - listOfNotNull(start, end).size * dp(48f)).coerceAtLeast(0))
            } else 0
            val budget = available - reserve
            if (startWidth + endWidth <= budget) return

            val first = minOf(startWidth, maxOf(budget / 2, budget - endWidth))
            startParams?.width = first
            endParams?.width = budget - first
            try {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            } finally {
                startParams?.width = LayoutParams.WRAP_CONTENT
                endParams?.width = LayoutParams.WRAP_CONTENT
            }
        }
    }.apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
        addView(titleView, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
    }

    private var startContent: View? = null
    private var endContent: View? = null
    private var systemInsets = Insets.NONE

    var title: CharSequence?
        get() = titleView.text.takeUnless { it.isEmpty() }
        set(value) {
            titleView.text = value
            updateContentSpacing()
        }

    var style: Style = Style()
        set(value) {
            if (field == value) return
            field = value
            applyStyle()
        }

    /** Off by default for screens that already keep the bar inside their safe area. */
    var avoidSystemBars: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            val currentInsets = rootWindowInsets
            if (value && currentInsets != null) {
                updateSystemInsets(currentInsets)
            } else if (!value) {
                systemInsets = Insets.NONE
                updatePadding()
            }
            if (value && isAttachedToWindow) requestApplyInsets()
        }

    /** Resolved color for the title, supplied buttons, and tinting custom content. */
    val foregroundColor: Int
        get() = style.foregroundColor ?: defaultForeground(resolvedGradientColor())

    init {
        clipToPadding = false
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        applyStyle()
    }

    /** Sets optional content before the title in reading order. */
    fun setStartContent(view: View?) {
        if (view === startContent) return
        checkCanAttach(view)
        startContent?.let(row::removeView)
        startContent = view
        if (view != null) row.addView(view, 0, contentLayoutParams())
        updateContentSpacing()
    }

    /** Sets optional content at the trailing edge. */
    fun setEndContent(view: View?) {
        if (view === endContent) return
        checkCanAttach(view)
        endContent?.let(row::removeView)
        endContent = view
        if (view != null) row.addView(view, contentLayoutParams())
        updateContentSpacing()
    }

    fun setStartAction(label: CharSequence, onClick: () -> Unit): Button =
        createAction(label, onClick).also(::setStartContent)

    fun setEndAction(label: CharSequence, onClick: () -> Unit): Button =
        createAction(label, onClick).also(::setEndContent)

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        if (avoidSystemBars) updateSystemInsets(insets)
        return insets
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (avoidSystemBars) requestApplyInsets()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyStyle()
    }

    private fun applyStyle() {
        titleView.textSize = style.titleTextSizeSp
        titleView.maxLines = style.titleMaxLines
        row.minimumHeight = dp(style.minimumRowHeightDp)
        updatePadding()
        updateContentSpacing()

        val gradient = resolvedGradientColor()
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(gradient, gradient and 0x00FFFFFF),
        )
        val foreground = style.foregroundColor ?: defaultForeground(gradient)
        titleView.setTextColor(foreground)
        (startContent as? ActionButton)?.applyColor(foreground)
        (endContent as? ActionButton)?.applyColor(foreground)
    }

    private fun updateContentSpacing() {
        val hasTitle = titleView.text.isNotEmpty()
        startContent?.let {
            val params = it.layoutParams as LinearLayout.LayoutParams
            params.marginEnd = if (hasTitle || endContent != null) dp(style.actionSpacingDp) else 0
            it.layoutParams = params
        }
        endContent?.let {
            val params = it.layoutParams as LinearLayout.LayoutParams
            params.marginStart = if (hasTitle) dp(style.actionSpacingDp) else 0
            it.layoutParams = params
        }
        // A weighted spacer also keeps trailing-only content on the trailing edge.
        titleView.visibility = if (hasTitle) VISIBLE else INVISIBLE
    }

    private fun updateSystemInsets(insets: WindowInsets) {
        val safeArea = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        if (safeArea == systemInsets) return
        systemInsets = safeArea
        updatePadding()
    }

    private fun updatePadding() {
        val margin = dp(style.horizontalPaddingDp)
        setPadding(0, systemInsets.top, 0, dp(style.fadeTailDp))
        row.setPadding(systemInsets.left + margin, 0, systemInsets.right + margin, 0)
    }

    private fun resolvedGradientColor(): Int {
        style.gradientColor?.let { return it }
        val dark = when (style.backgroundTone) {
            BackgroundTone.AUTO -> {
                val nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                nightMode == Configuration.UI_MODE_NIGHT_YES
            }
            BackgroundTone.LIGHT -> false
            BackgroundTone.DARK -> true
        }
        return if (dark) Color.BLACK else Color.WHITE
    }

    private fun defaultForeground(gradient: Int): Int =
        if (Color.luminance(gradient) > 0.179f) Color.BLACK else Color.WHITE

    private fun contentLayoutParams() =
        LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)

    private fun checkCanAttach(view: View?) {
        require(view !== this) { "A TopBar cannot contain itself." }
        require(view == null || view.parent == null) { "TopBar content must be detached before adding it." }
    }

    private fun createAction(label: CharSequence, onClick: () -> Unit) = ActionButton(context).apply {
        text = label
        isAllCaps = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        minWidth = dp(48f)
        minHeight = dp(48f)
        minimumWidth = minWidth
        minimumHeight = minHeight
        stateListAnimator = null
        setPaddingRelative(dp(12f), 0, dp(12f), 0)
        setOnClickListener { onClick() }
        applyColor(foregroundColor)
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).roundToInt()

    private class ActionButton(context: Context) : Button(context, null, android.R.attr.borderlessButtonStyle) {
        fun applyColor(color: Int) {
            val disabled = (color and 0x00FFFFFF) or ((Color.alpha(color) * 0.50f).roundToInt() shl 24)
            setTextColor(ColorStateList(
                arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                intArrayOf(disabled, color),
            ))
            val feedback = (color and 0x00FFFFFF) or 0x33000000
            background = RippleDrawable(
                ColorStateList.valueOf(feedback), null, ColorDrawable(Color.WHITE),
            )
        }
    }
}
