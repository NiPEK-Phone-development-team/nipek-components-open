package com.example.nipek_components_open

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.SystemClock
import android.util.AttributeSet
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.roundToInt

/** A group of choices whose rows each perform one action. Place it in the screen's scroll area. */
class NiPEKList @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    /** Use an explicit stable ID when labels can change or repeat within the list. */
    data class Item(
        val label: CharSequence,
        val id: String = label.toString(),
        val enabled: Boolean = true,
        val onClick: () -> Unit,
    )

    data class Colors(
        val container: Int,
        val row: Int,
        val label: Int,
        val disabledLabel: Int,
        val highlight: Int,
        val ripple: Int,
    ) {
        companion object {
            val Light = Colors(
                container = 0xFFD8D8DA.toInt(),
                row = Color.WHITE,
                label = 0xFF19191B.toInt(),
                disabledLabel = 0xFF6E6E73.toInt(),
                highlight = 0xFF254C91.toInt(),
                ripple = 0x1F000000,
            )
            val Dark = Colors(
                container = 0xFF202024.toInt(),
                row = 0xFF36363C.toInt(),
                label = 0xFFF5F5F7.toInt(),
                disabledLabel = 0xFFAAAAB0.toInt(),
                highlight = 0xFFACCAFF.toInt(),
                ripple = 0x28FFFFFF,
            )
        }
    }

    /** Dimensions are layout defaults. Rows grow to fit wrapped and scaled labels. */
    data class Style(
        val minimumRowHeightDp: Float = 56f,
        val groupPaddingDp: Float = 8f,
        val rowSpacingDp: Float = 8f,
        val rowCornerRadiusDp: Float = 24f,
        val horizontalRowPaddingDp: Float = 20f,
        val verticalRowPaddingDp: Float = 12f,
        val labelTextSizeSp: Float = 16f,
        val lightColors: Colors = Colors.Light,
        val darkColors: Colors = Colors.Dark,
    ) {
        init {
            require(minimumRowHeightDp.isFinite() && minimumRowHeightDp >= MIN_TOUCH_HEIGHT_DP)
            require(labelTextSizeSp.isFinite() && labelTextSizeSp > 0f)
            val spacing = listOf(
                groupPaddingDp, rowSpacingDp, rowCornerRadiusDp,
                horizontalRowPaddingDp, verticalRowPaddingDp,
            )
            require(spacing.all { it.isFinite() && it >= 0f })
        }
    }

    private val group = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var items: List<Item> = emptyList()
    private var lastActivationAt: Long? = null
    private var dispatchingAction = false

    var style: Style = Style()
        set(value) {
            if (field == value) return
            field = value
            applyStyle()
        }

    /** When enabled, tapping a row keeps it visibly selected until another row is selected. */
    var retainSelection: Boolean = false

    /** Use null to clear the selection. Changing this property never runs an action. */
    var selectedItemId: String? = null
        set(value) {
            require(value == null || items.any { it.id == value }) { "Unknown List item ID: $value" }
            if (field == value) return
            field = value
            items.forEachIndexed { index, item -> group.getChildAt(index).isSelected = item.id == value }
        }

    /** Minimum interval between accepted activations anywhere in this List. Set zero to opt out. */
    var actionIntervalMillis: Long = 350L
        set(value) {
            require(value >= 0)
            field = value
        }

    init {
        addView(group, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    /** Replaces the choices, preserving a selection only if its ID is still present. */
    fun setItems(items: List<Item>) {
        val snapshot = items.toList()
        require(snapshot.map { it.id }.toSet().size == snapshot.size) { "List item IDs must be unique." }

        val focusedIndex = group.indexOfChild(group.focusedChild)
        val previousFocus = this.items.getOrNull(focusedIndex)?.id
        val selection = selectedItemId
        selectedItemId = null
        // A posted click from an old row must not run against the new data.
        for (index in 0 until group.childCount) {
            group.getChildAt(index).apply {
                cancelPendingInputEvents()
                setOnClickListener(null)
                isClickable = false
            }
        }
        group.removeAllViews()
        this.items = snapshot
        snapshot.forEach { item ->
            val row = Button(context, null, 0).apply {
                text = item.label
                isAllCaps = false
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
                setOnClickListener { activate(item) }
            }
            group.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        selectedItemId = selection?.takeIf { id -> snapshot.any { it.id == id } }
        updateRowEnabledStates()
        applyStyle()
        val focusIndex = snapshot.indexOfFirst { it.id == previousFocus }
        if (focusIndex >= 0 && isEnabled && snapshot[focusIndex].enabled) group.getChildAt(focusIndex).requestFocus()
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        updateRowEnabledStates()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyStyle()
    }

    private fun activate(item: Item) {
        if (!isEnabled || !item.enabled || dispatchingAction) return
        val now = SystemClock.uptimeMillis()
        if (lastActivationAt?.let { now - it < actionIntervalMillis } == true) return

        lastActivationAt = now
        dispatchingAction = true
        try {
            if (retainSelection) selectedItemId = item.id
            item.onClick()
        } finally {
            dispatchingAction = false
        }
    }

    private fun updateRowEnabledStates() {
        items.forEachIndexed { index, item ->
            val row = group.getChildAt(index)
            val enabled = isEnabled && item.enabled
            row.isEnabled = enabled
            row.isClickable = enabled
            row.isFocusable = enabled
        }
    }

    private fun applyStyle() {
        val nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val colors = if (nightMode == Configuration.UI_MODE_NIGHT_YES) style.darkColors else style.lightColors
        val hasRows = items.isNotEmpty()
        val inset = if (hasRows) dp(style.groupPaddingDp) else 0
        group.background = if (hasRows) {
            surface(colors.container, style.rowCornerRadiusDp + style.groupPaddingDp)
        } else null
        group.setPadding(inset, inset, inset, inset)

        items.indices.forEach { index ->
            val row = group.getChildAt(index) as Button
            val radius = style.rowCornerRadiusDp
            val states = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_selected), surface(colors.row, radius, colors.highlight))
                addState(intArrayOf(), surface(colors.row, radius))
            }
            row.background = RippleDrawable(
                ColorStateList.valueOf(colors.ripple), states, surface(Color.WHITE, radius),
            )
            row.setTextColor(ColorStateList(
                arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                intArrayOf(colors.disabledLabel, colors.label),
            ))
            row.textSize = style.labelTextSizeSp
            row.minimumHeight = dp(style.minimumRowHeightDp)
            row.minimumWidth = 0
            val horizontal = dp(style.horizontalRowPaddingDp)
            val vertical = dp(style.verticalRowPaddingDp)
            row.setPaddingRelative(horizontal, vertical, horizontal, vertical)
            val params = row.layoutParams as LinearLayout.LayoutParams
            params.topMargin = if (index == 0) 0 else dp(style.rowSpacingDp)
            row.layoutParams = params
        }
    }

    private fun surface(color: Int, radiusDp: Float, strokeColor: Int? = null) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radiusDp * resources.displayMetrics.density
            strokeColor?.let { setStroke(dp(2f), it) }
        }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).roundToInt()

    private companion object {
        const val MIN_TOUCH_HEIGHT_DP = 48f
    }
}
