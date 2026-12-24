package com.example.nipek_components_open

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Bundle
import android.os.SystemClock
import android.util.AttributeSet
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import android.widget.SeekBar
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A horizontal capsule slider for adjusting a value within a range.
 *
 * The track stays centered and keeps its horizontal span while expanding vertically during touch
 * interaction. The track base color adapts automatically to light and dark themes; customize the
 * filled portion via [accentColor].
 */
class NiPEKSlider @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /**
     * Preferred dimensions in dp. [activeHeightDp] must be greater than or equal to [heightDp].
     * The measured view always reserves at least the active height (and 48dp touch height) so
     * surrounding layout never shifts during interaction.
     */
    data class Style(
        val widthDp: Float = 240f,
        val heightDp: Float = 26f,
        val activeHeightDp: Float = 37f,
    ) {
        init {
            require(widthDp.isFinite() && widthDp > 0f)
            require(heightDp.isFinite() && heightDp > 0f)
            require(activeHeightDp.isFinite() && activeHeightDp >= heightDp)
        }
    }

    var style: Style = Style()
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
            invalidate()
        }

    /** Fill color representing the current value. The base track color follows light/dark mode. */
    var accentColor: Int = DEFAULT_ACCENT_COLOR
        set(value) {
            if (field == value) return
            field = value
            updatePaints()
            invalidate()
        }

    /** Optional unit suffix appended to the accessibility state description (e.g. "%", " dB"). */
    var unit: String? = null
        set(value) {
            if (field == value) return
            field = value
            updateStateDescription(force = true)
        }

    /**
     * Step size used for keyboard and accessibility scroll actions when [step] is 0 (continuous).
     * Defaults to 1/20 of the range when null.
     */
    var keyStep: Float? = null
        set(value) {
            require(value == null || (value.isFinite() && value > 0f)) {
                "Key step must be finite and greater than zero."
            }
            field = value
        }

    /** Enable subtle haptic ticks when changing stepped values or reaching range boundaries. */
    var selectionHapticsEnabled: Boolean = true

    /** Suppress the track thickness animation while preserving immediate value updates. */
    var reduceMotion: Boolean = false
        set(value) {
            field = value
            if (value) snapHeightFraction()
        }

    /**
     * Called when the user changes the value (including when a cancelled gesture restores the
     * starting value). Programmatic updates to [value] or [setRange] do not invoke this listener.
     */
    var onValueChanged: ((value: Float) -> Unit)? = null

    /**
     * Called when the user commits a value by lifting their finger or adjusting via keyboard or
     * accessibility actions. Not called when a gesture is cancelled.
     */
    var onValueChangeFinished: ((value: Float) -> Unit)? = null

    var minValue: Float = 0f
        private set

    var maxValue: Float = 1f
        private set

    /** Discrete step anchored at [minValue], or 0 for continuous adjustment. */
    var step: Float = 0f
        private set

    private var currentValue: Float = 0f

    /** Current value within [minValue]..[maxValue]. Setting it does not notify listeners. */
    var value: Float
        get() = currentValue
        set(newValue) {
            require(newValue.isFinite()) { "Slider value must be finite." }
            cancelTouch(restoreValue = false)
            applyValue(snapValue(newValue), fromUser = false, committed = false, haptic = false)
        }

    private var activePointer = INVALID_POINTER
    private var dragging = false
    private var valueAtDown = 0f
    private var lastHapticAtMs = 0L

    private var heightFraction = 0f
    private var targetHeightFraction = 0f
    private var heightAnimator: ValueAnimator? = null
    private val heightInterpolator = DecelerateInterpolator(1.6f)
    private val heightUpdateListener = ValueAnimator.AnimatorUpdateListener { animator ->
        heightFraction = animator.animatedValue as Float
        invalidate()
    }

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val focusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val disabledStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val trackRect = RectF()
    private val fillRect = RectF()
    private val focusRect = RectF()
    private val trackClip = Path()

    private var trackBaseColor = LIGHT_TRACK_COLOR
    private var focusColor = LIGHT_FOCUS_COLOR
    private var disabledStrokeColor = LIGHT_DISABLED_STROKE_COLOR
    private var numberFormat = NumberFormat.getNumberInstance(resources.configuration.locales[0])
    private var lastFormattedValue: String? = null

    init {
        isFocusable = true
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        updateNumberFormat()
        updateThemeColors()
        updatePaints()
        updateDensityMetrics()
        updateStateDescription(force = true)
    }

    /**
     * Defines the valid range, optional discrete [step], and current [value] atomically.
     * Does not invoke [onValueChanged] or [onValueChangeFinished].
     */
    fun setRange(min: Float, max: Float, step: Float = 0f, value: Float = currentValue) {
        require(min.isFinite() && max.isFinite() && min < max) {
            "Range must be finite with min < max."
        }
        require(step.isFinite() && step >= 0f) { "Step must be finite and non-negative." }
        require(value.isFinite()) { "Value must be finite." }
        cancelTouch(restoreValue = false)
        minValue = min
        maxValue = max
        this.step = step
        updateNumberFormat()
        val snapped = snapValue(value)
        currentValue = snapped
        updateStateDescription(force = true)
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = dp(style.widthDp).roundToInt() + paddingLeft + paddingRight
        val minTouchHeight = maxOf(dp(style.activeHeightDp), dp(MIN_TOUCH_HEIGHT_DP))
        val desiredHeight = minTouchHeight.roundToInt() + paddingTop + paddingBottom
        setMeasuredDimension(
            resolveSize(maxOf(desiredWidth, suggestedMinimumWidth), widthMeasureSpec),
            resolveSize(maxOf(desiredHeight, suggestedMinimumHeight), heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val trackWidth = (width - paddingLeft - paddingRight).toFloat()
        val availableHeight = (height - paddingTop - paddingBottom).toFloat()
        if (trackWidth <= 0f || availableHeight <= 0f) return

        val restingHeight = min(dp(style.heightDp), availableHeight)
        val activeHeight = min(dp(style.activeHeightDp), availableHeight)
        val currentHeight = restingHeight + (activeHeight - restingHeight) * heightFraction

        val trackLeft = paddingLeft.toFloat()
        val trackRight = trackLeft + trackWidth
        val centerY = paddingTop + availableHeight / 2f
        val trackTop = centerY - currentHeight / 2f
        val trackBottom = centerY + currentHeight / 2f
        val radius = min(trackWidth, currentHeight) / 2f

        trackRect.set(trackLeft, trackTop, trackRight, trackBottom)
        canvas.drawRoundRect(trackRect, radius, radius, trackPaint)

        val range = maxValue - minValue
        val fraction = if (range > 0f) ((currentValue - minValue) / range).coerceIn(0f, 1f) else 0f
        val fillWidth = trackWidth * fraction
        if (fillWidth > 0f) {
            val fillRadius = min(radius, fillWidth / 2f)
            fillRect.set(trackLeft, trackTop, trackLeft + fillWidth, trackBottom)
            if (fillRadius < radius) {
                trackClip.rewind()
                trackClip.addRoundRect(trackRect, radius, radius, Path.Direction.CW)
                val save = canvas.save()
                canvas.clipPath(trackClip)
                canvas.drawRoundRect(fillRect, fillRadius, fillRadius, fillPaint)
                canvas.restoreToCount(save)
            } else {
                canvas.drawRoundRect(fillRect, radius, radius, fillPaint)
            }
        }

        if (!isEnabled) {
            val halfStroke = disabledStrokePaint.strokeWidth / 2f
            focusRect.set(
                trackLeft + halfStroke,
                trackTop + halfStroke,
                trackRight - halfStroke,
                trackBottom - halfStroke,
            )
            val strokeRadius = (radius - halfStroke).coerceAtLeast(0f)
            canvas.drawRoundRect(focusRect, strokeRadius, strokeRadius, disabledStrokePaint)
        } else if (isFocused) {
            val strokeWidth = focusPaint.strokeWidth
            val halfStroke = strokeWidth / 2f
            val outset = dp(FOCUS_RING_OUTSET_DP)
            focusRect.set(
                (trackLeft - outset).coerceAtLeast(halfStroke),
                (trackTop - outset).coerceAtLeast(halfStroke),
                (trackRight + outset).coerceAtMost(width - halfStroke),
                (trackBottom + outset).coerceAtMost(height - halfStroke),
            )
            val focusRadius = radius + outset
            canvas.drawRoundRect(focusRect, focusRadius, focusRadius, focusPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointer = event.getPointerId(0)
                dragging = true
                valueAtDown = currentValue
                isPressed = true
                parent?.requestDisallowInterceptTouchEvent(true)
                animateHeightTo(1f)
                updateFromTouchX(event.x)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val pointerIndex = event.findPointerIndex(activePointer)
                if (pointerIndex < 0) return true
                updateFromTouchX(event.getX(pointerIndex))
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == activePointer) {
                    val next = if (event.actionIndex == 0) 1 else 0
                    activePointer = event.getPointerId(next)
                    updateFromTouchX(event.getX(next))
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (activePointer != INVALID_POINTER) {
                    val pointerIndex = event.findPointerIndex(activePointer)
                    val x = if (pointerIndex >= 0) event.getX(pointerIndex) else event.x
                    updateFromTouchX(x)
                    releaseTouch()
                    performClick()
                    onValueChangeFinished?.invoke(currentValue)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (activePointer != INVALID_POINTER) {
                    cancelTouch(restoreValue = true)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!isEnabled) return super.onKeyDown(keyCode, event)
        val handled = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_PLUS,
            KeyEvent.KEYCODE_EQUALS -> adjustByDirection(1)
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_MINUS -> adjustByDirection(-1)
            KeyEvent.KEYCODE_MOVE_HOME -> jumpToBoundary(minValue)
            KeyEvent.KEYCODE_MOVE_END -> jumpToBoundary(maxValue)
            else -> false
        }
        return handled || super.onKeyDown(keyCode, event)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        invalidate()
    }

    override fun getAccessibilityClassName(): CharSequence = SeekBar::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_FLOAT,
            minValue,
            maxValue,
            currentValue,
        )
        if (isEnabled) {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS)
            if (currentValue < maxValue) {
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
            }
            if (currentValue > minValue) {
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
            }
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (!isEnabled) return super.performAccessibilityAction(action, arguments)
        return when (action) {
            android.R.id.accessibilityActionSetProgress -> {
                if (arguments?.containsKey(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE) == true) {
                    val requested = arguments.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)
                    if (!requested.isFinite()) return false
                    applyValue(
                        snapValue(requested),
                        fromUser = true,
                        committed = true,
                        haptic = false,
                    )
                    true
                } else {
                    false
                }
            }
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> adjustByDirection(1)
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> adjustByDirection(-1)
            else -> super.performAccessibilityAction(action, arguments)
        }
    }

    override fun setEnabled(enabled: Boolean) {
        if (isEnabled == enabled) return
        super.setEnabled(enabled)
        isFocusable = enabled
        isClickable = enabled
        if (!enabled) {
            cancelTouch(restoreValue = dragging)
        }
        updatePaints()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        cancelTouch(restoreValue = dragging)
        heightAnimator?.cancel()
        heightAnimator = null
        heightFraction = targetHeightFraction
        super.onDetachedFromWindow()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateNumberFormat()
        updateThemeColors()
        updatePaints()
        updateDensityMetrics()
        updateStateDescription(force = true)
        requestLayout()
        invalidate()
    }

    private fun updateFromTouchX(x: Float) {
        val trackWidth = (width - paddingLeft - paddingRight).toFloat()
        if (trackWidth <= 0f) return
        val fraction = ((x - paddingLeft) / trackWidth).coerceIn(0f, 1f)
        val raw = minValue + (maxValue - minValue) * fraction
        applyValue(snapValue(raw), fromUser = true, committed = false, haptic = true)
    }

    private fun adjustByDirection(direction: Int): Boolean {
        val target = stepSliderValue(
            current = currentValue,
            min = minValue,
            max = maxValue,
            step = if (step > 0f) step else resolvedKeyStep(),
            direction = direction,
        )
        return applyValue(target, fromUser = true, committed = true, haptic = true)
    }

    private fun jumpToBoundary(boundary: Float): Boolean {
        return applyValue(boundary, fromUser = true, committed = true, haptic = true)
    }

    private fun applyValue(
        next: Float,
        fromUser: Boolean,
        committed: Boolean,
        haptic: Boolean,
    ): Boolean {
        val clamped = next.coerceIn(minValue, maxValue)
        val changed = currentValue != clamped
        if (changed) {
            currentValue = clamped
            updateStateDescription(force = false)
            invalidate()
            if (fromUser) {
                if (haptic && selectionHapticsEnabled && (step > 0f || clamped == minValue || clamped == maxValue)) {
                    val now = SystemClock.uptimeMillis()
                    if (now - lastHapticAtMs >= MIN_HAPTIC_INTERVAL_MS) {
                        lastHapticAtMs = now
                        performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)
                    }
                }
                onValueChanged?.invoke(clamped)
            }
        }
        if (fromUser && committed && changed) {
            onValueChangeFinished?.invoke(clamped)
        }
        return changed
    }

    private fun releaseTouch() {
        if (activePointer != INVALID_POINTER) parent?.requestDisallowInterceptTouchEvent(false)
        activePointer = INVALID_POINTER
        dragging = false
        isPressed = false
        animateHeightTo(0f)
    }

    private fun cancelTouch(restoreValue: Boolean) {
        val wasDragging = dragging
        val restoreTarget = valueAtDown
        if (activePointer != INVALID_POINTER) parent?.requestDisallowInterceptTouchEvent(false)
        activePointer = INVALID_POINTER
        dragging = false
        isPressed = false
        if (restoreValue && wasDragging) {
            applyValue(restoreTarget, fromUser = true, committed = false, haptic = false)
        }
        animateHeightTo(0f)
    }

    private fun animateHeightTo(target: Float) {
        targetHeightFraction = target
        heightAnimator?.cancel()
        heightAnimator = null
        if (!motionEnabled() || !isAttachedToWindow || !isLaidOut) {
            if (heightFraction != target) {
                heightFraction = target
                invalidate()
            }
            return
        }
        if (heightFraction == target) return
        heightAnimator = ValueAnimator.ofFloat(heightFraction, target).apply {
            duration = HEIGHT_ANIMATION_DURATION_MS
            interpolator = heightInterpolator
            addUpdateListener(heightUpdateListener)
            start()
        }
    }

    private fun snapHeightFraction() {
        heightAnimator?.cancel()
        heightAnimator = null
        if (heightFraction != targetHeightFraction) {
            heightFraction = targetHeightFraction
            invalidate()
        }
    }

    private fun snapValue(raw: Float): Float =
        snapSliderValue(raw, minValue, maxValue, step)

    private fun resolvedKeyStep(): Float = keyStep ?: ((maxValue - minValue) / DEFAULT_KEYBOARD_STEPS)

    private fun motionEnabled(): Boolean = !reduceMotion && ValueAnimator.areAnimatorsEnabled()

    private fun updateThemeColors() {
        val nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val isDark = nightMode == Configuration.UI_MODE_NIGHT_YES
        trackBaseColor = if (isDark) DARK_TRACK_COLOR else LIGHT_TRACK_COLOR
        focusColor = if (isDark) DARK_FOCUS_COLOR else LIGHT_FOCUS_COLOR
        disabledStrokeColor = if (isDark) DARK_DISABLED_STROKE_COLOR else LIGHT_DISABLED_STROKE_COLOR
    }

    private fun updatePaints() {
        val trackAlpha = if (isEnabled) 1f else DISABLED_TRACK_ALPHA
        val fillAlpha = if (isEnabled) 1f else DISABLED_FILL_ALPHA
        trackPaint.color = multiplyAlpha(trackBaseColor, trackAlpha)
        fillPaint.color = multiplyAlpha(accentColor, fillAlpha)
        focusPaint.color = focusColor
        disabledStrokePaint.color = disabledStrokeColor
    }

    private fun updateDensityMetrics() {
        focusPaint.strokeWidth = dp(FOCUS_RING_STROKE_DP)
        disabledStrokePaint.strokeWidth = dp(DISABLED_STROKE_DP)
        val dash = dp(DISABLED_DASH_DP)
        val gap = dp(DISABLED_DASH_GAP_DP)
        disabledStrokePaint.pathEffect = DashPathEffect(floatArrayOf(dash, gap), 0f)
    }

    private fun updateNumberFormat() {
        numberFormat = NumberFormat.getNumberInstance(resources.configuration.locales[0]).apply {
            isGroupingUsed = false
            minimumFractionDigits = 0
            maximumFractionDigits = if (step > 0f) decimalScale(step) else CONTINUOUS_FRACTION_DIGITS
        }
    }

    private fun updateStateDescription(force: Boolean) {
        val formatted = numberFormat.format(currentValue.toDouble())
        if (!force && formatted == lastFormattedValue) return
        lastFormattedValue = formatted
        stateDescription = unit?.takeIf { it.isNotEmpty() }?.let { "$formatted$it" } ?: formatted
    }

    private fun multiplyAlpha(color: Int, factor: Float): Int {
        val alpha = (Color.alpha(color) * factor).roundToInt().coerceIn(0, 255)
        return (color and 0x00FFFFFF) or (alpha shl 24)
    }

    private fun dp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)

    private companion object {
        const val INVALID_POINTER = -1
        const val MIN_TOUCH_HEIGHT_DP = 48f
        const val HEIGHT_ANIMATION_DURATION_MS = 140L
        const val MIN_HAPTIC_INTERVAL_MS = 40L
        const val DEFAULT_KEYBOARD_STEPS = 20f
        const val CONTINUOUS_FRACTION_DIGITS = 2
        const val FOCUS_RING_STROKE_DP = 2f
        const val FOCUS_RING_OUTSET_DP = 2.5f
        const val DISABLED_STROKE_DP = 1.5f
        const val DISABLED_DASH_DP = 4f
        const val DISABLED_DASH_GAP_DP = 3f
        const val DISABLED_TRACK_ALPHA = 0.55f
        const val DISABLED_FILL_ALPHA = 0.42f
        const val DEFAULT_ACCENT_COLOR = 0xFF4DFC19.toInt()
        const val LIGHT_TRACK_COLOR = 0xFFD9D9D9.toInt()
        const val DARK_TRACK_COLOR = 0xFF48484A.toInt()
        const val LIGHT_FOCUS_COLOR = 0xFF19191B.toInt()
        const val DARK_FOCUS_COLOR = 0xFFF5F5F7.toInt()
        const val LIGHT_DISABLED_STROKE_COLOR = 0x6619191B
        const val DARK_DISABLED_STROKE_COLOR = 0x66F5F5F7
    }
}

/**
 * Snaps [raw] to the nearest valid value anchored at [min] using decimal arithmetic so fractional
 * steps do not drift. Always allows [max] to be selected even when `(max - min)` is not divisible
 * by [step].
 */
internal fun snapSliderValue(raw: Float, min: Float, max: Float, step: Float): Float {
    val clamped = raw.coerceIn(min, max)
    if (step <= 0f) return clamped
    if (clamped == min || clamped == max) return clamped

    val minBd = BigDecimal(min.toString())
    val maxBd = BigDecimal(max.toString())
    val stepBd = BigDecimal(step.toString())
    val rawBd = BigDecimal(clamped.toString())

    val steps = rawBd.subtract(minBd).divide(stepBd, 0, RoundingMode.HALF_UP)
    var candidate = minBd.add(steps.multiply(stepBd))
    if (candidate >= maxBd) return max
    if (candidate <= minBd) return min

    val distanceToCandidate = rawBd.subtract(candidate).abs()
    val distanceToMax = maxBd.subtract(rawBd).abs()
    if (distanceToMax < distanceToCandidate) {
        candidate = maxBd
    }
    return candidate.toFloat().coerceIn(min, max)
}

/**
 * Advances [current] by one [step] in [direction] (`+1` or `-1`), keeping decimal steps exact and
 * allowing [max] to be visited cleanly.
 */
internal fun stepSliderValue(
    current: Float,
    min: Float,
    max: Float,
    step: Float,
    direction: Int,
): Float {
    if (direction == 0) return current.coerceIn(min, max)
    val minBd = BigDecimal(min.toString())
    val maxBd = BigDecimal(max.toString())
    val stepBd = BigDecimal(step.toString())
    val curBd = BigDecimal(current.coerceIn(min, max).toString())

    val offset = curBd.subtract(minBd)
    val target = if (direction > 0) {
        val nextIndex = offset.divide(stepBd, 0, RoundingMode.FLOOR).add(BigDecimal.ONE)
        minBd.add(nextIndex.multiply(stepBd)).min(maxBd)
    } else {
        val floorIndex = offset.divide(stepBd, 0, RoundingMode.FLOOR)
        val floorVal = minBd.add(floorIndex.multiply(stepBd))
        if (curBd.compareTo(floorVal) > 0) {
            floorVal
        } else {
            minBd.add(floorIndex.subtract(BigDecimal.ONE).multiply(stepBd)).max(minBd)
        }
    }
    return target.toFloat().coerceIn(min, max)
}

internal fun decimalScale(step: Float): Int =
    BigDecimal(step.toString()).stripTrailingZeros().scale().coerceAtLeast(0)
