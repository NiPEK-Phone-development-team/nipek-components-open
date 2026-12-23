package com.example.nipek_components_open

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Insets
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.SystemClock
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Underlay navigation sidebar whose host page slides horizontally to the right to reveal it.
 *
 * Add the screen's foreground page as a child of this view (or via [setContentView]). The sidebar
 * itself stays stationary beneath the page while open.
 */
class NiPEKSidebar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    /** Observable state of the sidebar gesture and drawer position. */
    enum class State { CLOSED, DRAGGING, OPEN }

    /** A navigation destination in the sidebar. Order should match the Navigation bar. */
    data class Item(
        val id: String,
        val label: CharSequence,
        val icon: Drawable? = null,
        val contentDescription: CharSequence? = null,
    )

    data class Colors(
        val sidebarBackground: Int,
        val headerText: Int,
        val itemText: Int,
        val selectedItemText: Int,
        val selectedItemBackground: Int,
        val ripple: Int,
        val pageDimColor: Int,
    ) {
        companion object {
            val Light = Colors(
                sidebarBackground = Color.WHITE,
                headerText = 0xFF19191B.toInt(),
                itemText = 0xFF19191B.toInt(),
                selectedItemText = 0xFF111113.toInt(),
                selectedItemBackground = 0xFFE5E5EA.toInt(),
                ripple = 0x1F000000,
                pageDimColor = 0x14000000,
            )
            val Dark = Colors(
                sidebarBackground = 0xFF1C1C1E.toInt(),
                headerText = 0xFFF5F5F7.toInt(),
                itemText = 0xFFE5E5EA.toInt(),
                selectedItemText = Color.WHITE,
                selectedItemBackground = 0xFF3A3A3C.toInt(),
                ripple = 0x28FFFFFF,
                pageDimColor = 0x33000000,
            )
        }
    }

    /** Layout tokens for the sidebar column. */
    data class Style(
        val sidebarWidthDp: Float = 264f,
        val maxWidthFraction: Float = 0.80f,
        val edgeSwipeWidthDp: Float = 28f,
        val horizontalPaddingDp: Float = 16f,
        val verticalPaddingDp: Float = 16f,
        val headerBottomSpacingDp: Float = 16f,
        val itemMinHeightDp: Float = 48f,
        val itemSpacingDp: Float = 4f,
        val itemCornerRadiusDp: Float = 12f,
        val itemHorizontalPaddingDp: Float = 16f,
        val itemVerticalPaddingDp: Float = 12f,
        val itemIconPaddingDp: Float = 12f,
        val headerTextSizeSp: Float = 20f,
        val itemTextSizeSp: Float = 16f,
        val openPageElevationDp: Float = 8f,
        val lightColors: Colors = Colors.Light,
        val darkColors: Colors = Colors.Dark,
    ) {
        init {
            require(sidebarWidthDp.isFinite() && sidebarWidthDp > 0f)
            require(maxWidthFraction.isFinite() && maxWidthFraction in 0.25f..0.95f)
            require(edgeSwipeWidthDp.isFinite() && edgeSwipeWidthDp > 0f)
            require(horizontalPaddingDp.isFinite() && horizontalPaddingDp >= 0f)
            require(verticalPaddingDp.isFinite() && verticalPaddingDp >= 0f)
            require(headerBottomSpacingDp.isFinite() && headerBottomSpacingDp >= 0f)
            require(itemMinHeightDp.isFinite() && itemMinHeightDp >= MIN_TOUCH_HEIGHT_DP)
            require(itemSpacingDp.isFinite() && itemSpacingDp >= 0f)
            require(itemCornerRadiusDp.isFinite() && itemCornerRadiusDp >= 0f)
            require(itemHorizontalPaddingDp.isFinite() && itemHorizontalPaddingDp >= 0f)
            require(itemVerticalPaddingDp.isFinite() && itemVerticalPaddingDp >= 0f)
            require(itemIconPaddingDp.isFinite() && itemIconPaddingDp >= 0f)
            require(headerTextSizeSp.isFinite() && headerTextSizeSp > 0f)
            require(itemTextSizeSp.isFinite() && itemTextSizeSp > 0f)
            require(openPageElevationDp.isFinite() && openPageElevationDp >= 0f)
        }
    }

    private val headerView = TextView(context).apply {
        isAccessibilityHeading = true
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        visibility = GONE
    }

    private val itemsContainer = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }

    private val sidebarScroll = ScrollView(context).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        addView(itemsContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private val sidebarContainer = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(headerView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(sidebarScroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    // Subtle veil rendered on top of the sliding foreground page only while open/dragging.
    private val pageScrim = View(context).apply {
        alpha = 0f
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private val contentContainer = FrameLayout(context).apply {
        clipChildren = true
        clipToPadding = true
    }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maxFlingVelocity = ViewConfiguration.get(context).scaledMaximumFlingVelocity
    private var velocityTracker: VelocityTracker? = null

    private var items: List<Item> = emptyList()
    private var resolvedSidebarWidthPx = 0
    private var systemInsets = Insets.NONE
    private var settleAnimator: ValueAnimator? = null
    private var currentState: State = State.CLOSED
    private var targetOpen = false
    private var openFraction = 0f
    private var dispatchingSelection = false
    private var previousPageFocus: View? = null

    private var dragging = false
    private var stateAtDown = State.CLOSED
    private var activePointer = INVALID_POINTER
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var tapToCloseCandidate = false

    /** Current state of the sidebar ([State.CLOSED], [State.DRAGGING], or [State.OPEN]). */
    val state: State get() = currentState

    val isOpen: Boolean get() = currentState == State.OPEN

    /** Called whenever [state] transitions between CLOSED, DRAGGING, and OPEN. */
    var onStateChanged: ((State) -> Unit)? = null

    /**
     * Called when the user confirms a different sidebar item.
     * Return `true` when navigation succeeds to update selection and close the sidebar;
     * return `false` to keep the currently displayed screen's item selected.
     */
    var onItemSelected: ((Item) -> Boolean)? = null

    /** Enable one subtle haptic tick when switching to a different item succeeds. */
    var selectionHapticsEnabled: Boolean = true

    /** Suppress horizontal slide animations when enabled. */
    var reduceMotion: Boolean = false
        set(value) {
            field = value
            if (value && settleAnimator != null) {
                settleAnimator?.cancel()
                settleAnimator = null
                applyOpenFraction(if (targetOpen) 1f else 0f)
                setState(if (targetOpen) State.OPEN else State.CLOSED)
            }
        }

    /** Optional heading or brand name shown above the sidebar destinations. */
    var header: CharSequence?
        get() = headerView.text.takeUnless { it.isEmpty() }
        set(value) {
            headerView.text = value
            headerView.visibility = if (value.isNullOrEmpty()) GONE else VISIBLE
            applyStyle()
        }

    /**
     * ID of the destination matching the currently displayed screen.
     * Updating this never triggers [onItemSelected] or haptic feedback.
     */
    var selectedItemId: String? = null
        set(value) {
            require(value == null || items.any { it.id == value }) { "Unknown Sidebar item ID: $value" }
            if (field == value) return
            field = value
            updateItemSelectionStates()
        }

    /** Keep sidebar content clear of system bars and display cutouts when laid out edge-to-edge. */
    var avoidSystemBars: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            val currentInsets = rootWindowInsets
            if (value && currentInsets != null) {
                updateSystemInsets(currentInsets)
            } else if (!value) {
                systemInsets = Insets.NONE
                updateSidebarPadding()
            }
            if (value && isAttachedToWindow) requestApplyInsets()
        }

    var style: Style = Style()
        set(value) {
            if (field == value) return
            field = value
            applyStyle()
            requestLayout()
        }

    init {
        clipChildren = true
        clipToPadding = true
        isFocusableInTouchMode = false
        super.addView(sidebarContainer, LayoutParams(0, LayoutParams.MATCH_PARENT, Gravity.START))
        super.addView(contentContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        contentContainer.addView(pageScrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        applyStyle()
        updateAccessibilityForState(State.CLOSED)
    }

    /** Sets the screen's foreground page view that slides right to reveal the sidebar. */
    fun setContentView(view: View) {
        require(view !== this) { "A Sidebar cannot contain itself." }
        for (i in contentContainer.childCount - 1 downTo 0) {
            val child = contentContainer.getChildAt(i)
            if (child !== pageScrim) contentContainer.removeViewAt(i)
        }
        contentContainer.addView(view, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun addView(child: View, index: Int, params: ViewGroup.LayoutParams) {
        if (child === sidebarContainer || child === contentContainer) {
            super.addView(child, index, params)
        } else {
            // Insert user page children beneath the scrim so the veil stays on top when open.
            val insertIndex = if (index < 0) (contentContainer.childCount - 1).coerceAtLeast(0) else index
            contentContainer.addView(child, insertIndex, params)
        }
    }

    /** Replaces the navigation destinations, preserving selection if its ID still exists. */
    fun setItems(items: List<Item>, selectedItemId: String? = this.selectedItemId) {
        val snapshot = items.toList()
        require(snapshot.map { it.id }.toSet().size == snapshot.size) { "Sidebar item IDs must be unique." }
        require(selectedItemId == null || snapshot.any { it.id == selectedItemId }) {
            "Unknown Sidebar item ID: $selectedItemId"
        }
        for (i in 0 until itemsContainer.childCount) {
            itemsContainer.getChildAt(i).apply {
                cancelPendingInputEvents()
                setOnClickListener(null)
                isClickable = false
            }
        }
        itemsContainer.removeAllViews()
        this.items = snapshot
        this.selectedItemId = null
        snapshot.forEach { item ->
            val row = Button(context, null, 0).apply {
                text = item.label
                contentDescription = item.contentDescription
                isAllCaps = false
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setOnClickListener { handleItemClicked(item) }
            }
            itemsContainer.addView(
                row,
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT),
            )
        }
        this.selectedItemId = selectedItemId
        applyStyle()
    }

    /** Opens the sidebar, revealing the underlay behind the foreground page. */
    fun open(animated: Boolean = true) {
        if (currentState == State.OPEN && openFraction == 1f) return
        capturePageFocus()
        settleTo(open = true, initialVelocityPxPerSec = 0.0, animated = animated)
    }

    /** Closes the sidebar and restores focus to the page element that had it before opening. */
    fun close(animated: Boolean = true) {
        if (currentState == State.CLOSED && openFraction == 0f) return
        settleTo(open = false, initialVelocityPxPerSec = 0.0, animated = animated)
    }

    fun toggle(animated: Boolean = true) {
        if (targetOpen || currentState == State.OPEN) close(animated) else open(animated)
    }

    /**
     * Call from the host Activity/Fragment back handler.
     * Closes the sidebar first when open and returns `true` if the back action was consumed.
     */
    fun handleBackPressed(): Boolean {
        if (currentState == State.OPEN || (currentState == State.DRAGGING && targetOpen) ||
            (settleAnimator != null && targetOpen)
        ) {
            close()
            return true
        }
        return false
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val totalWidth = measuredWidth
        val desiredPx = dp(style.sidebarWidthDp)
        val maxPx = (totalWidth * style.maxWidthFraction).roundToInt()
        val resolved = minOf(desiredPx, maxPx).coerceAtLeast(0)
        if (resolved != resolvedSidebarWidthPx) {
            resolvedSidebarWidthPx = resolved
            val sidebarParams = sidebarContainer.layoutParams as LayoutParams
            sidebarParams.width = resolved
            sidebarContainer.measure(
                MeasureSpec.makeMeasureSpec(resolved, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(measuredHeight, MeasureSpec.EXACTLY),
            )
            applyOpenFraction(openFraction)
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || resolvedSidebarWidthPx <= 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val x = event.x
                val y = event.y
                val isAnimating = settleAnimator != null
                val inEdgeZone = currentState == State.CLOSED && x <= dp(style.edgeSwipeWidthDp)
                val onOpenPage = (currentState == State.OPEN || isAnimating) &&
                    x >= contentContainer.translationX
                if (!inEdgeZone && !onOpenPage) {
                    activePointer = INVALID_POINTER
                    return false
                }
                if (isAnimating) {
                    settleAnimator?.cancel()
                    settleAnimator = null
                }
                stateAtDown = if (currentState == State.OPEN || (isAnimating && targetOpen)) {
                    State.OPEN
                } else {
                    State.CLOSED
                }
                activePointer = event.getPointerId(0)
                downX = x
                downY = y
                lastX = x
                dragging = false
                tapToCloseCandidate = onOpenPage && stateAtDown == State.OPEN
                velocityTracker?.clear() ?: run { velocityTracker = VelocityTracker.obtain() }
                velocityTracker?.addMovement(event)
                // Re-touching while moving takes ownership directly from the current position.
                if (isAnimating) {
                    dragging = true
                    setState(State.DRAGGING)
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                // Intercept taps/drags on the visible edge of the foreground page when open.
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (activePointer == INVALID_POINTER) return false
                val idx = event.findPointerIndex(activePointer)
                if (idx < 0) return false
                velocityTracker?.addMovement(event)
                val dx = event.getX(idx) - downX
                val dy = event.getY(idx) - downY
                if (abs(dy) > touchSlop && abs(dy) > abs(dx)) {
                    // Let vertical scrolling win before committing to a sidebar drag.
                    releaseGesture()
                    return false
                }
                val validDirection = if (stateAtDown == State.CLOSED) dx > touchSlop else abs(dx) > touchSlop
                if (validDirection && abs(dx) > abs(dy)) {
                    dragging = true
                    tapToCloseCandidate = false
                    lastX = event.getX(idx)
                    setState(State.DRAGGING)
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
            MotionEvent.ACTION_UP -> {
                if (tapToCloseCandidate && activePointer != INVALID_POINTER) {
                    releaseGesture()
                    close()
                    return true
                }
                releaseGesture()
            }
            MotionEvent.ACTION_CANCEL -> releaseGesture()
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || resolvedSidebarWidthPx <= 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> return activePointer != INVALID_POINTER
            MotionEvent.ACTION_MOVE -> {
                val idx = event.findPointerIndex(activePointer)
                if (idx < 0) return true
                velocityTracker?.addMovement(event)
                val x = event.getX(idx)
                val dx = x - lastX
                lastX = x
                if (dragging) {
                    val nextPx = (contentContainer.translationX + dx)
                        .coerceIn(0f, resolvedSidebarWidthPx.toFloat())
                    applyOpenFraction(nextPx / resolvedSidebarWidthPx.toFloat())
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == activePointer) {
                    val next = if (event.actionIndex == 0) 1 else 0
                    activePointer = event.getPointerId(next)
                    lastX = event.getX(next)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (activePointer == INVALID_POINTER) return false
                velocityTracker?.addMovement(event)
                var velocityX = 0f
                if (dragging) {
                    velocityTracker?.computeCurrentVelocity(1000, maxFlingVelocity.toFloat())
                    velocityX = velocityTracker?.getXVelocity(activePointer) ?: 0f
                }
                val wasDragging = dragging
                val shouldCloseTap = tapToCloseCandidate
                releaseGesture()
                if (wasDragging) {
                    val shouldOpen = when {
                        velocityX >= minFlingVelocity -> true
                        velocityX <= -minFlingVelocity -> false
                        else -> openFraction >= 0.5f
                    }
                    settleTo(open = shouldOpen, initialVelocityPxPerSec = velocityX.toDouble(), animated = true)
                } else if (shouldCloseTap) {
                    close()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (activePointer == INVALID_POINTER) return false
                val restoreOpen = stateAtDown == State.OPEN
                releaseGesture()
                settleTo(open = restoreOpen, initialVelocityPxPerSec = 0.0, animated = true)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP &&
            (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) &&
            handleBackPressed()
        ) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        if (avoidSystemBars) updateSystemInsets(insets)
        return super.onApplyWindowInsets(insets)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (avoidSystemBars) requestApplyInsets()
    }

    override fun onDetachedFromWindow() {
        settleAnimator?.cancel()
        settleAnimator = null
        releaseGesture()
        super.onDetachedFromWindow()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyStyle()
    }

    private fun handleItemClicked(item: Item) {
        if (dispatchingSelection || currentState == State.CLOSED || !targetOpen) return
        if (item.id == selectedItemId) {
            close()
            return
        }
        dispatchingSelection = true
        try {
            val accepted = onItemSelected?.invoke(item) ?: true
            if (accepted) {
                selectedItemId = item.id
                if (selectionHapticsEnabled) {
                    performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)
                }
                close()
            }
        } finally {
            dispatchingSelection = false
        }
    }

    private fun settleTo(open: Boolean, initialVelocityPxPerSec: Double, animated: Boolean) {
        targetOpen = open
        settleAnimator?.cancel()
        settleAnimator = null
        val targetFraction = if (open) 1f else 0f
        if (!animated || !motionEnabled() || resolvedSidebarWidthPx <= 0 || openFraction == targetFraction) {
            applyOpenFraction(targetFraction)
            setState(if (open) State.OPEN else State.CLOSED)
            updateFocusAfterSettle(open)
            return
        }

        val width = resolvedSidebarWidthPx.toDouble()
        var position = openFraction * width
        val target = targetFraction * width
        var velocity = initialVelocityPxPerSec
        var lastTimeMs = SystemClock.uptimeMillis()
        var cancelled = false
        setState(State.DRAGGING)
        settleAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = SETTLE_MAX_DURATION_MS
            addUpdateListener { animator ->
                val now = SystemClock.uptimeMillis()
                val dt = ((now - lastTimeMs) / 1000.0).coerceIn(0.0, MAX_FRAME_DELTA_SECONDS)
                lastTimeMs = now
                val displacement = position - target
                val acceleration = -SPRING_OMEGA * SPRING_OMEGA * displacement -
                    2.0 * SPRING_DAMPING_RATIO * SPRING_OMEGA * velocity
                velocity += acceleration * dt
                position = (position + velocity * dt).coerceIn(0.0, width)
                applyOpenFraction((position / width).toFloat())
                if (abs(position - target) < SETTLE_POSITION_EPSILON_PX &&
                    abs(velocity) < SETTLE_VELOCITY_EPSILON_PX
                ) {
                    cancelled = true
                    animator.cancel()
                    applyOpenFraction(targetFraction)
                    setState(if (open) State.OPEN else State.CLOSED)
                    updateFocusAfterSettle(open)
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) {
                        applyOpenFraction(targetFraction)
                        setState(if (open) State.OPEN else State.CLOSED)
                        updateFocusAfterSettle(open)
                    }
                }
            })
            start()
        }
    }

    private fun applyOpenFraction(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        openFraction = clamped
        contentContainer.translationX = resolvedSidebarWidthPx * clamped
        contentContainer.elevation = if (clamped > 0f) dp(style.openPageElevationDp) * clamped else 0f
        pageScrim.alpha = clamped
        pageScrim.isClickable = clamped > 0f
    }

    private fun setState(next: State) {
        if (currentState == next) return
        currentState = next
        updateAccessibilityForState(next)
        onStateChanged?.invoke(next)
    }

    private fun updateAccessibilityForState(state: State) {
        when (state) {
            State.CLOSED -> {
                sidebarContainer.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                sidebarContainer.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                contentContainer.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_AUTO
                contentContainer.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            }
            State.OPEN -> {
                sidebarContainer.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_AUTO
                sidebarContainer.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
                contentContainer.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                contentContainer.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
            State.DRAGGING -> {
                sidebarContainer.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_AUTO
                sidebarContainer.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
                contentContainer.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_AUTO
                contentContainer.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            }
        }
    }

    private fun capturePageFocus() {
        val focused = contentContainer.findFocus()
        if (focused != null && focused !== pageScrim) {
            previousPageFocus = focused
        }
    }

    private fun updateFocusAfterSettle(open: Boolean) {
        if (open) {
            val selectedIndex = items.indexOfFirst { it.id == selectedItemId }.coerceAtLeast(0)
            itemsContainer.getChildAt(selectedIndex)?.requestFocus()
        } else {
            previousPageFocus?.takeIf { it.isAttachedToWindow && it.isEnabled }?.requestFocus()
            previousPageFocus = null
        }
    }

    private fun releaseGesture() {
        if (activePointer != INVALID_POINTER) parent?.requestDisallowInterceptTouchEvent(false)
        activePointer = INVALID_POINTER
        dragging = false
        tapToCloseCandidate = false
        velocityTracker?.recycle()
        velocityTracker = null
    }

    private fun updateSystemInsets(insets: WindowInsets) {
        val safeArea = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        if (safeArea == systemInsets) return
        systemInsets = safeArea
        updateSidebarPadding()
    }

    private fun updateSidebarPadding() {
        val horizontal = dp(style.horizontalPaddingDp)
        val vertical = dp(style.verticalPaddingDp)
        sidebarContainer.setPadding(
            systemInsets.left + horizontal,
            systemInsets.top + vertical,
            horizontal,
            systemInsets.bottom + vertical,
        )
    }

    private fun updateItemSelectionStates() {
        val colors = resolvedColors()
        items.forEachIndexed { index, item ->
            val row = itemsContainer.getChildAt(index) as? Button ?: return@forEachIndexed
            val selected = item.id == selectedItemId
            row.isSelected = selected
            row.setTextColor(if (selected) colors.selectedItemText else colors.itemText)
            row.typeface = if (selected) {
                Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            } else {
                Typeface.DEFAULT
            }
        }
    }

    private fun applyStyle() {
        val colors = resolvedColors()
        sidebarContainer.setBackgroundColor(colors.sidebarBackground)
        pageScrim.setBackgroundColor(colors.pageDimColor)
        updateSidebarPadding()

        headerView.textSize = style.headerTextSizeSp
        headerView.setTextColor(colors.headerText)
        (headerView.layoutParams as LinearLayout.LayoutParams).apply {
            bottomMargin = if (headerView.visibility == VISIBLE) dp(style.headerBottomSpacingDp) else 0
            headerView.layoutParams = this
        }

        val radiusPx = style.itemCornerRadiusDp * resources.displayMetrics.density
        val padH = dp(style.itemHorizontalPaddingDp)
        val padV = dp(style.itemVerticalPaddingDp)
        val iconPad = dp(style.itemIconPaddingDp)
        val minHeight = dp(style.itemMinHeightDp)
        val spacing = dp(style.itemSpacingDp)

        items.forEachIndexed { index, item ->
            val row = itemsContainer.getChildAt(index) as? Button ?: return@forEachIndexed
            val states = StateListDrawable().apply {
                addState(
                    intArrayOf(android.R.attr.state_selected),
                    GradientDrawable().apply {
                        setColor(colors.selectedItemBackground)
                        cornerRadius = radiusPx
                    },
                )
                addState(intArrayOf(), GradientDrawable().apply { setColor(Color.TRANSPARENT) })
            }
            val mask = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = radiusPx
            }
            row.background = RippleDrawable(ColorStateList.valueOf(colors.ripple), states, mask)
            row.textSize = style.itemTextSizeSp
            row.minimumHeight = minHeight
            row.minHeight = minHeight
            row.minimumWidth = 0
            row.setPaddingRelative(padH, padV, padH, padV)
            row.compoundDrawablePadding = iconPad
            row.setCompoundDrawablesRelativeWithIntrinsicBounds(item.icon, null, null, null)
            (row.layoutParams as LinearLayout.LayoutParams).apply {
                topMargin = if (index == 0) 0 else spacing
                row.layoutParams = this
            }
        }
        updateItemSelectionStates()
    }

    private fun resolvedColors(): Colors {
        val nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return if (nightMode == Configuration.UI_MODE_NIGHT_YES) style.darkColors else style.lightColors
    }

    private fun motionEnabled(): Boolean = !reduceMotion && ValueAnimator.areAnimatorsEnabled()

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).roundToInt()

    private companion object {
        const val MIN_TOUCH_HEIGHT_DP = 48f
        const val INVALID_POINTER = -1
        const val SPRING_OMEGA = 16.0
        const val SPRING_DAMPING_RATIO = 0.95
        const val SETTLE_MAX_DURATION_MS = 500L
        const val MAX_FRAME_DELTA_SECONDS = 0.05
        const val SETTLE_POSITION_EPSILON_PX = 0.5
        const val SETTLE_VELOCITY_EPSILON_PX = 4.0
    }
}
