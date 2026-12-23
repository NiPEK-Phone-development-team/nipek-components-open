package com.example.nipek_components_open

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.NumberPicker
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** A single column of ordered choices. Compose multiple views for related columns. */
class NiPEKWheelPicker @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** Dimensions use dp, while [textSizeSp] follows Android font scaling. */
    data class Style(
        val rowHeightDp: Float = 48f,
        val textSizeSp: Float = 28f,
        val horizontalPaddingDp: Float = 12f,
        val textColor: Int? = null,
        val backgroundColor: Int = Color.TRANSPARENT,
        val typeface: Typeface = Typeface.DEFAULT,
        val adjacentTextScale: Float = 0.82f,
        val outerTextScale: Float = 0.66f,
    ) {
        init {
            require(rowHeightDp.isFinite() && rowHeightDp > 0f)
            require(textSizeSp.isFinite() && textSizeSp > 0f)
            require(horizontalPaddingDp.isFinite() && horizontalPaddingDp >= 0f)
            require(adjacentTextScale > 0f && adjacentTextScale <= 1f)
            require(outerTextScale > 0f && outerTextScale <= adjacentTextScale)
        }
    }

    var style: Style = Style()
        set(value) {
            if (field == value) return
            field = value
            updateTextMetrics()
        }

    /** Called on user selection changes, including during a drag. */
    var onSelectionChanged: ((index: Int, value: String) -> Unit)? = null

    /** Enable the system's short selection tick for touch changes. */
    var selectionHapticsEnabled: Boolean = true

    /** Suppress movement after touch release and the drag scale effect. */
    var reduceMotion: Boolean = false
        set(value) {
            field = value
            if (value) finishAnimations()
        }

    private var items: List<String> = emptyList()
    private var selection = NO_SELECTION

    /** The current index, or -1 when empty. Setting it does not notify the listener. */
    var selectedIndex: Int
        get() = selection
        set(value) {
            require(value in items.indices || (items.isEmpty() && value == NO_SELECTION))
            cancelTouch()
            finishAnimations()
            position = value.toDouble()
            updateSelection(value, fromUser = false)
            invalidate()
        }

    val selectedValue: String?
        get() = items.getOrNull(selection)

    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val surfacePaint = Paint()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maxFlingVelocity = ViewConfiguration.get(context).scaledMaximumFlingVelocity
    private var velocityTracker: VelocityTracker? = null
    private var widestLabel: Float? = null
    private var rowHeight = 1f
    private var centerTextSize = 1f
    private var textColor = Color.BLACK
    private var position = NO_SELECTION.toDouble()
    private var selectionAtDown = NO_SELECTION
    private var lastHapticAtMs = 0L
    private var activePointer = INVALID_POINTER
    private var downY = 0f
    private var downX = 0f
    private var lastY = 0f
    private var dragging = false
    private var tapCandidate = false
    private var dragScale = 1f
    private var snapAnimator: ValueAnimator? = null
    private var scaleAnimator: ValueAnimator? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        updateTextMetrics()
    }

    /** Replaces the choices and selects [selectedIndex]. An empty list clears the selection. */
    fun setItems(items: List<String>, selectedIndex: Int = 0) {
        require(items.isEmpty() || selectedIndex in items.indices)
        this.items = items.toList()
        widestLabel = null
        isFocusable = items.isNotEmpty()
        importantForAccessibility = if (items.isEmpty()) IMPORTANT_FOR_ACCESSIBILITY_NO
        else IMPORTANT_FOR_ACCESSIBILITY_YES
        this.selectedIndex = if (items.isEmpty()) NO_SELECTION else selectedIndex
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) {
            MeasureSpec.getSize(widthMeasureSpec)
        } else {
            val widest = widestLabel ?: run {
                textPaint.textSize = centerTextSize
                (items.maxOfOrNull { textPaint.measureText(it) } ?: 0f).also { widestLabel = it }
            }
            ceil(widest + 2 * dp(style.horizontalPaddingDp)).toInt() + paddingLeft + paddingRight
        }
        val desiredHeight = ceil(rowHeight * VISIBLE_ROWS).toInt() + paddingTop + paddingBottom
        val minimumWidth = maxOf(dp(48f).roundToInt(), suggestedMinimumWidth)
        setMeasuredDimension(
            resolveSize(maxOf(desiredWidth, minimumWidth), widthMeasureSpec),
            resolveSize(maxOf(desiredHeight, suggestedMinimumHeight), heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val availableWidth = width - paddingLeft - paddingRight
        val availableHeight = height - paddingTop - paddingBottom
        if (availableWidth <= 0 || availableHeight <= 0) return

        val centerX = paddingLeft + availableWidth / 2f
        val centerY = paddingTop + availableHeight / 2f
        val wheelHalfHeight = minOf(rowHeight * VISIBLE_ROWS / 2f, availableHeight / 2f)
        val save = canvas.save()
        canvas.scale(dragScale, dragScale, width / 2f, height / 2f)
        surfacePaint.color = style.backgroundColor
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), surfacePaint)
        canvas.clipRect(
            paddingLeft.toFloat(), centerY - wheelHalfHeight,
            (width - paddingRight).toFloat(), centerY + wheelHalfHeight,
        )

        val first = maxOf(0, ceil(position - VISIBLE_ROWS / 2.0).toInt())
        val last = minOf(items.lastIndex, floor(position + VISIBLE_ROWS / 2.0).toInt())
        val textWidth = (availableWidth - 2 * dp(style.horizontalPaddingDp)).coerceAtLeast(0f)
        for (index in first..last) {
            val offset = (index - position).toFloat()
            drawLabel(canvas, items[index], offset, centerX, centerY, textWidth)
        }
        canvas.restoreToCount(save)
    }

    private fun drawLabel(canvas: Canvas, label: String, offset: Float, centerX: Float, centerY: Float, textWidth: Float) {
        val distance = abs(offset)
        val scale = when {
            distance < 1f -> interpolate(1f, style.adjacentTextScale, distance)
            distance < 2f -> interpolate(style.adjacentTextScale, style.outerTextScale, distance - 1f)
            else -> style.outerTextScale
        }
        val opacity = when {
            distance < 1f -> interpolate(1f, 0.50f, distance)
            distance < 2f -> interpolate(0.50f, 0.25f, distance - 1f)
            else -> interpolate(0.25f, 0f, (distance - 2f) * 2f)
        }
        textPaint.textSize = centerTextSize * scale
        textPaint.color = textColor
        textPaint.alpha = (Color.alpha(textColor) * opacity * if (isEnabled) 1f else 0.5f).roundToInt()
        val fittingLabel = TextUtils.ellipsize(label, textPaint, textWidth, TextUtils.TruncateAt.END)
        val baseline = centerY + offset * rowHeight - (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(fittingLabel, 0, fittingLabel.length, centerX, baseline, textPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || items.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (event.x < paddingLeft || event.x >= width - paddingRight ||
                    event.y < paddingTop || event.y >= height - paddingBottom) return false
                // Re-touching while settling continues directly from the current position.
                snapAnimator?.cancel()
                snapAnimator = null
                scaleAnimator?.cancel()
                scaleAnimator = null
                velocityTracker?.clear() ?: run { velocityTracker = VelocityTracker.obtain() }
                velocityTracker?.addMovement(event)
                selectionAtDown = selection
                tapCandidate = true
                activePointer = event.getPointerId(0)
                downY = event.y
                downX = event.x
                lastY = downY
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                val pointerIndex = event.findPointerIndex(activePointer)
                if (pointerIndex < 0) return true
                val y = event.getY(pointerIndex)
                if (abs(event.getX(pointerIndex) - downX) > touchSlop) tapCandidate = false
                val movement = y - downY
                if (!dragging && abs(movement) > touchSlop) {
                    dragging = true
                    lastY = downY + if (movement > 0f) touchSlop else -touchSlop
                    animateScale(DRAG_SCALE)
                }
                if (dragging) {
                    val delta = lastY - y
                    lastY = y
                    position = (position + delta / rowHeight).coerceIn(0.0, items.lastIndex.toDouble())
                    updateSelection(position.roundToInt(), fromUser = true, haptic = true)
                    invalidate()
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> tapCandidate = false
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == activePointer) {
                    val next = if (event.actionIndex == 0) 1 else 0
                    activePointer = event.getPointerId(next)
                    downY = event.getY(next)
                    downX = event.getX(next)
                    lastY = downY
                }
            }
            MotionEvent.ACTION_UP -> {
                if (activePointer != INVALID_POINTER) {
                    velocityTracker?.addMovement(event)
                    var velocityRowsPerSec = 0.0
                    if (dragging) {
                        velocityTracker?.computeCurrentVelocity(1000, maxFlingVelocity.toFloat())
                        val velocityY = velocityTracker?.getYVelocity(activePointer) ?: 0f
                        if (abs(velocityY) >= minFlingVelocity) {
                            velocityRowsPerSec = (-velocityY / rowHeight).toDouble()
                        }
                    }
                    val centerY = paddingTop + (height - paddingTop - paddingBottom) / 2f
                    val isTap = tapCandidate && !dragging &&
                        event.y >= paddingTop && event.y < height - paddingBottom &&
                        event.x >= paddingLeft && event.x < width - paddingRight && abs(event.x - downX) <= touchSlop &&
                        abs(event.y - downY) <= touchSlop && abs(event.y - centerY) <= rowHeight * VISIBLE_ROWS / 2f
                    if (isTap) {
                        val index = (position + (event.y - centerY) / rowHeight).roundToInt()
                        if (index in items.indices) {
                            selectFromUser(index, haptic = true)
                            performClick()
                        } else {
                            finishTouch(targetOverride = selection)
                        }
                    } else {
                        finishTouch(velocityRowsPerSec)
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                if (activePointer != INVALID_POINTER) {
                    val restore = selectionAtDown.takeIf { it in items.indices } ?: selection
                    if (restore in items.indices && selection != restore) {
                        updateSelection(restore, fromUser = true, haptic = false)
                    }
                    finishTouch(targetOverride = restore, haptic = false)
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val direction = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> -1
            KeyEvent.KEYCODE_DPAD_DOWN -> 1
            else -> 0
        }
        return (direction != 0 && step(direction)) || super.onKeyDown(keyCode, event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_SCROLL) {
            val scroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            if (scroll != 0f && step(if (scroll > 0f) -1 else 1)) return true
        }
        return super.onGenericMotionEvent(event)
    }

    override fun getAccessibilityClassName(): CharSequence = NumberPicker::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isScrollable = isEnabled && items.size > 1
        if (isEnabled && selection > 0) {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        }
        if (isEnabled && selection in 0 until items.lastIndex) {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> step(-1)
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> step(1)
        else -> super.performAccessibilityAction(action, arguments)
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        if (!enabled) {
            cancelTouch()
            finishAnimations()
        }
        invalidate()
    }

    override fun onDetachedFromWindow() {
        cancelTouch()
        finishAnimations()
        super.onDetachedFromWindow()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateTextMetrics()
    }

    private fun step(direction: Int): Boolean {
        val next = selection + direction
        return isEnabled && next in items.indices && selectFromUser(next)
    }

    private fun selectFromUser(index: Int, haptic: Boolean = false): Boolean {
        cancelTouch()
        finishAnimations()
        position = index.toDouble()
        val changed = updateSelection(index, fromUser = true, haptic = haptic)
        invalidate()
        return changed
    }

    private fun updateSelection(index: Int, fromUser: Boolean, haptic: Boolean = false): Boolean {
        val changed = selection != index
        selection = index
        val value = selectedValue
        stateDescription = value
        if (changed && fromUser && value != null) {
            if (haptic && selectionHapticsEnabled) {
                val now = SystemClock.uptimeMillis()
                if (now - lastHapticAtMs >= MIN_HAPTIC_INTERVAL_MS) {
                    lastHapticAtMs = now
                    performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)
                }
            }
            onSelectionChanged?.invoke(index, value)
        }
        return changed
    }

    private fun cancelTouch() {
        if (activePointer != INVALID_POINTER) parent?.requestDisallowInterceptTouchEvent(false)
        activePointer = INVALID_POINTER
        dragging = false
        selectionAtDown = NO_SELECTION
        velocityTracker?.recycle()
        velocityTracker = null
    }

    private fun finishTouch(
        initialVelocityRowsPerSec: Double = 0.0,
        targetOverride: Int? = null,
        haptic: Boolean = true,
    ) {
        cancelTouch()
        animateScale(1f)
        val target = (targetOverride ?: (position + initialVelocityRowsPerSec * VELOCITY_PROJECTION_SECONDS)
            .roundToInt())
            .coerceIn(0, items.lastIndex)
        if (!motionEnabled() || (position == target.toDouble() && initialVelocityRowsPerSec == 0.0)) {
            updateSelection(target, fromUser = true, haptic = haptic)
            position = target.toDouble()
            invalidate()
            return
        }
        // Critically-damped spring (zeta = 0.95) carrying release velocity directly into deceleration.
        var velocity = initialVelocityRowsPerSec
        var lastTimeMs = SystemClock.uptimeMillis()
        var cancelled = false
        snapAnimator?.cancel()
        snapAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = SETTLE_MAX_DURATION_MS
            addUpdateListener { animator ->
                val now = SystemClock.uptimeMillis()
                val dt = ((now - lastTimeMs) / 1000.0).coerceIn(0.0, MAX_FRAME_DELTA_SECONDS)
                lastTimeMs = now
                val displacement = position - target
                val acceleration = -SPRING_OMEGA * SPRING_OMEGA * displacement -
                    2.0 * SPRING_DAMPING_RATIO * SPRING_OMEGA * velocity
                velocity += acceleration * dt
                val nextPosition = (position + velocity * dt).coerceIn(0.0, items.lastIndex.toDouble())
                if ((nextPosition == 0.0 && velocity < 0.0) ||
                    (nextPosition == items.lastIndex.toDouble() && velocity > 0.0)) {
                    velocity = 0.0
                }
                position = nextPosition
                if (targetOverride == null) {
                    updateSelection(position.roundToInt().coerceIn(0, items.lastIndex), fromUser = true, haptic = haptic)
                }
                invalidate()
                if (abs(position - target) < SETTLE_POSITION_EPSILON && abs(velocity) < SETTLE_VELOCITY_EPSILON) {
                    position = target.toDouble()
                    updateSelection(target, fromUser = true, haptic = haptic)
                    invalidate()
                    cancelled = true
                    animator.cancel()
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) {
                        position = target.toDouble()
                        updateSelection(target, fromUser = true, haptic = haptic)
                        invalidate()
                    }
                }
            })
            start()
        }
    }

    private fun animateScale(target: Float) {
        scaleAnimator?.cancel()
        if (!motionEnabled()) {
            dragScale = 1f
            invalidate()
            return
        }
        if (dragScale == target) return
        scaleAnimator = ValueAnimator.ofFloat(dragScale, target).apply {
            duration = 120L
            addUpdateListener {
                dragScale = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun finishAnimations() {
        snapAnimator?.cancel()
        scaleAnimator?.cancel()
        snapAnimator = null
        scaleAnimator = null
        position = selection.toDouble()
        dragScale = 1f
        invalidate()
    }

    private fun motionEnabled(): Boolean = !reduceMotion && ValueAnimator.areAnimatorsEnabled()

    private fun updateTextMetrics() {
        widestLabel = null
        centerTextSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, style.textSizeSp, resources.displayMetrics,
        )
        textPaint.typeface = style.typeface
        textPaint.textSize = centerTextSize
        textPaint.textAlign = Paint.Align.CENTER
        val metrics = textPaint.fontMetrics
        rowHeight = maxOf(dp(style.rowHeightDp), metrics.bottom - metrics.top)
        val nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        textColor = style.textColor ?: if (nightMode == Configuration.UI_MODE_NIGHT_YES) Color.WHITE else Color.BLACK
        requestLayout()
        invalidate()
    }

    private fun dp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)

    private fun interpolate(start: Float, end: Float, fraction: Float): Float =
        start + (end - start) * fraction

    private companion object {
        const val VISIBLE_ROWS = 5
        const val NO_SELECTION = -1
        const val INVALID_POINTER = -1
        const val DRAG_SCALE = 0.98f
        const val MIN_HAPTIC_INTERVAL_MS = 40L
        const val VELOCITY_PROJECTION_SECONDS = 0.16
        const val SPRING_OMEGA = 16.0
        const val SPRING_DAMPING_RATIO = 0.95
        const val SETTLE_MAX_DURATION_MS = 650L
        const val MAX_FRAME_DELTA_SECONDS = 0.05
        const val SETTLE_POSITION_EPSILON = 0.002
        const val SETTLE_VELOCITY_EPSILON = 0.02
    }
}
