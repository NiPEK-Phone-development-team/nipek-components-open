package com.example.nipek_components_open

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Insets
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ComponentBehaviorTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun listDispatchesOneActionAndKeepsSelectionByIdWhenItemsChange() =
        instrumentation.runOnMainSync {
            val activations = mutableListOf<String>()
            val first = NiPEKList.Item("First", id = "first") { activations.add("first") }
            val second = NiPEKList.Item("Second", id = "second") { activations.add("second") }
            val list = NiPEKList(instrumentation.targetContext).apply {
                retainSelection = true
                actionIntervalMillis = 10_000
                setItems(listOf(first, second, second.copy(id = "disabled", enabled = false)))
            }
            val rows = list.getChildAt(0) as LinearLayout
            val click = AccessibilityNodeInfo.ACTION_CLICK
            assertTrue(rows.getChildAt(0).performAccessibilityAction(click, null))
            rows.getChildAt(1).performClick()
            assertEquals(listOf("first"), activations)
            assertEquals("first", list.selectedItemId)
            assertTrue(rows.getChildAt(0).isSelected)

            list.actionIntervalMillis = 0
            val disabledRow = rows.getChildAt(2)
            assertFalse(disabledRow.isEnabled)
            assertFalse(disabledRow.performAccessibilityAction(click, null))
            disabledRow.performClick()
            list.isEnabled = false
            rows.getChildAt(1).performClick()
            assertEquals(listOf("first"), activations)
            list.isEnabled = true
            rows.getChildAt(1).performClick()
            assertEquals(listOf("first", "second"), activations)
            assertFalse(rows.getChildAt(0).isSelected)

            list.setItems(listOf(second.copy(label = "Renamed"), first))
            assertTrue(rows.getChildAt(0).isSelected)
            list.setItems(listOf(first))
            assertNull(list.selectedItemId)
            list.setItems(emptyList())
            assertEquals(0, rows.childCount)
            assertNull(rows.background)
        }

    @Test
    fun listRendersThemeColorsAndLetsScaledLabelsWrap() = instrumentation.runOnMainSync {
        val context = instrumentation.targetContext
        for (mode in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
            val config = Configuration(context.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
                fontScale = 2f
            }
            val list = NiPEKList(context.createConfigurationContext(config)).apply {
                setItems(listOf(
                    NiPEKList.Item("A short choice") {},
                    NiPEKList.Item("A longer choice whose label needs to wrap at this width") {},
                ))
            }
            val density = list.resources.displayMetrics.density
            val widthSpec = View.MeasureSpec.makeMeasureSpec((220 * density).toInt(), View.MeasureSpec.EXACTLY)
            val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            list.measure(widthSpec, heightSpec)
            list.layout(0, 0, list.measuredWidth, list.measuredHeight)

            val rows = list.getChildAt(0) as LinearLayout
            val first = rows.getChildAt(0) as TextView
            val second = rows.getChildAt(1) as TextView
            val colors = if (mode == Configuration.UI_MODE_NIGHT_YES) list.style.darkColors else list.style.lightColors
            val bitmap = Bitmap.createBitmap(list.width, list.height, Bitmap.Config.ARGB_8888)
            list.draw(Canvas(bitmap))

            assertEquals(colors.container, bitmap.getPixel(list.width / 2, rows.paddingTop / 2))
            assertEquals(colors.row, bitmap.getPixel(list.width / 2, first.top + 2))
            assertEquals(colors.label, first.currentTextColor)
            assertTrue(second.lineCount > first.lineCount)
            assertTrue(second.height > first.height)
            assertEquals(0, second.layout.getEllipsisCount(second.lineCount - 1))
        }
    }

    @Test
    fun topBarFadesAcrossTheWidthAndKeepsItsForegroundOpaque() =
        instrumentation.runOnMainSync {
            val bar = NiPEKTopBar(instrumentation.targetContext).apply {
                style = NiPEKTopBar.Style(backgroundTone = NiPEKTopBar.BackgroundTone.LIGHT)
                title = "Library"
            }
            val row = bar.getChildAt(0) as LinearLayout
            val title = row.getChildAt(0) as TextView
            val width = View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY)
            val height = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            bar.measure(width, height)
            bar.layout(0, 0, bar.measuredWidth, bar.measuredHeight)

            fun render(): Bitmap = Bitmap.createBitmap(bar.width, bar.height, Bitmap.Config.ARGB_8888)
                .also { bar.draw(Canvas(it)) }

            val light = render()
            assertTrue(Color.red(light.getPixel(0, 0)) > 250)
            assertEquals(Color.BLACK, title.currentTextColor)
            assertTrue(Color.alpha(light.getPixel(0, 0)) > 250)
            assertEquals(light.getPixel(0, 0), light.getPixel(bar.width - 1, 0))
            assertTrue(Color.alpha(light.getPixel(0, bar.height / 2)) in 120..135)
            assertTrue(Color.alpha(light.getPixel(0, bar.height - 1)) < 5)

            bar.style = bar.style.copy(backgroundTone = NiPEKTopBar.BackgroundTone.DARK)
            assertEquals(Color.WHITE, title.currentTextColor)
            assertTrue(Color.red(render().getPixel(0, 0)) < 5)
        }

    @Test
    fun topBarKeepsActionsBesideALongTitleInsideTheSafeArea() =
        instrumentation.runOnMainSync {
            var clicks = 0
            val bar = NiPEKTopBar(instrumentation.targetContext).apply {
                title = "A long title that needs to be shortened on a narrow screen"
                avoidSystemBars = true
            }
            val start = bar.setStartAction("A") {}
            val end = bar.setEndAction("B") { clicks++ }
            val safeArea = Insets.of(9, 40, 8, 0)
            val insets = WindowInsets.Builder()
                .setInsets(WindowInsets.Type.systemBars(), safeArea)
                .build()
            assertEquals(insets, bar.dispatchApplyWindowInsets(insets))
            val widthPx = (230 * bar.resources.displayMetrics.density).toInt()
            val width = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY)
            val height = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            bar.measure(width, height)
            bar.layout(0, 0, bar.measuredWidth, bar.measuredHeight)

            val row = bar.getChildAt(0) as LinearLayout
            val title = row.getChildAt(1) as TextView
            assertEquals(safeArea.top, row.top)
            assertTrue(start.left >= safeArea.left)
            assertTrue(end.right <= row.width - safeArea.right)
            assertTrue(start.right <= title.left)
            assertTrue(title.right <= end.left)
            assertTrue(title.layout.getEllipsisCount(0) > 0)
            assertTrue(title.isAccessibilityHeading)
            assertTrue(end.performClick())
            assertEquals(1, clicks)
            bar.setEndContent(null)
            assertNull(end.parent)
        }

    @Test
    fun progressUsesActualFractionForDrawingAndAccessibility() = instrumentation.runOnMainSync {
        val indicator = NiPEKProgressIndicator(instrumentation.targetContext).apply {
            style = NiPEKProgressIndicator.Style(cornerRadiusDp = 0f)
            progress = 0.5f
        }
        val widthSpec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(40, View.MeasureSpec.EXACTLY)
        indicator.measure(widthSpec, heightSpec)
        indicator.layout(0, 0, 200, 40)

        val bitmap = Bitmap.createBitmap(200, 40, Bitmap.Config.ARGB_8888)
        indicator.draw(Canvas(bitmap))
        assertTrue(Color.blue(bitmap.getPixel(10, 20)) > 240)
        assertTrue(Color.red(bitmap.getPixel(99, 20)) > 220)
        val track = bitmap.getPixel(100, 20)
        assertEquals(Color.red(track), Color.blue(track))

        val range = indicator.createAccessibilityNodeInfo().rangeInfo
        assertEquals(0f, range.min, 0f)
        assertEquals(1f, range.max, 0f)
        assertEquals(0.5f, range.current, 0f)
        indicator.progress = 2f
        assertEquals(1f, indicator.progress, 0f)
    }

    @Test
    fun wheelAccessibilityChangesSelectionsAndRespectsBoundsAndDisabledState() =
        instrumentation.runOnMainSync {
            val changes = mutableListOf<Pair<Int, String>>()
            val picker = NiPEKWheelPicker(instrumentation.targetContext).apply {
                onSelectionChanged = { index, label -> changes.add(index to label) }
                setItems(listOf("A", "B", "C"), selectedIndex = 1)
            }

            val forward = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            val backward = AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            assertEquals("B", picker.stateDescription)
            assertTrue(picker.createAccessibilityNodeInfo().actionList.any { it.id == forward })
            assertTrue(picker.performAccessibilityAction(forward, null))
            assertFalse(picker.performAccessibilityAction(forward, null))
            assertEquals(listOf(2 to "C"), changes)
            assertEquals("C", picker.stateDescription)
            assertFalse(picker.createAccessibilityNodeInfo().actionList.any { it.id == forward })

            picker.selectedIndex = 0
            assertFalse(picker.performAccessibilityAction(backward, null))
            picker.isEnabled = false
            assertFalse(picker.performAccessibilityAction(forward, null))
            assertEquals(listOf(2 to "C"), changes)

            picker.setItems(emptyList())
            assertEquals(-1, picker.selectedIndex)
            assertNull(picker.selectedValue)
        }

    @Test
    fun wheelSelectsTheNearestRowDuringDragAndSupportsKeyboardAdjustment() =
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val picker = NiPEKWheelPicker(context).apply {
                reduceMotion = true
                selectionHapticsEnabled = false
                setItems(listOf("A", "B", "C", "D", "E"), selectedIndex = 1)
            }
            val unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            picker.measure(unspecified, unspecified)
            picker.layout(0, 0, picker.measuredWidth, picker.measuredHeight)
            val centerX = picker.width / 2f
            val centerY = picker.height / 2f
            val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
            val destination = centerY - picker.height / 5f - touchSlop
            val start = SystemClock.uptimeMillis()

            fun dispatchTouch(action: Int, y: Float) {
                val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, centerX, y, 0)
                try {
                    assertTrue(picker.dispatchTouchEvent(event))
                } finally {
                    event.recycle()
                }
            }

            dispatchTouch(MotionEvent.ACTION_DOWN, centerY)
            dispatchTouch(MotionEvent.ACTION_MOVE, destination)
            assertEquals(2, picker.selectedIndex)
            dispatchTouch(MotionEvent.ACTION_UP, destination)
            assertEquals("C", picker.selectedValue)

            val up = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)
            assertTrue(picker.onKeyDown(up.keyCode, up))
            assertEquals("B", picker.selectedValue)
        }

    @Test
    fun wheelCancelRestoresInitialSelectionAndProgressNeverAnnouncesCompleteEarly() =
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val changes = mutableListOf<Pair<Int, String>>()
            val picker = NiPEKWheelPicker(context).apply {
                reduceMotion = true
                selectionHapticsEnabled = false
                onSelectionChanged = { index, label -> changes.add(index to label) }
                setItems(listOf("A", "B", "C", "D", "E"), selectedIndex = 1)
            }
            val unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            picker.measure(unspecified, unspecified)
            picker.layout(0, 0, picker.measuredWidth, picker.measuredHeight)
            val centerX = picker.width / 2f
            val centerY = picker.height / 2f
            val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
            val destination = centerY - picker.height / 5f - touchSlop
            val start = SystemClock.uptimeMillis()

            fun dispatchTouch(action: Int, y: Float) {
                val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, centerX, y, 0)
                try {
                    assertTrue(picker.dispatchTouchEvent(event))
                } finally {
                    event.recycle()
                }
            }

            dispatchTouch(MotionEvent.ACTION_DOWN, centerY)
            dispatchTouch(MotionEvent.ACTION_MOVE, destination)
            assertEquals(2, picker.selectedIndex)
            dispatchTouch(MotionEvent.ACTION_CANCEL, destination)
            assertEquals(1, picker.selectedIndex)
            assertEquals("B", picker.selectedValue)
            assertEquals(listOf(2 to "C", 1 to "B"), changes)

            val indicator = NiPEKProgressIndicator(context).apply {
                reduceMotion = true
                progress = 0.999f
            }
            assertFalse(indicator.stateDescription.toString().contains("100"))
            indicator.progress = 1f
            assertTrue(indicator.stateDescription.toString().contains("100"))
        }

    @Test
    fun sidebarSlidesForegroundPageAndRespectsNavigationConfirmation() =
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val states = mutableListOf<NiPEKSidebar.State>()
            var allowSwitch = true
            val sidebar = NiPEKSidebar(context).apply {
                reduceMotion = true
                selectionHapticsEnabled = false
                onStateChanged = { states.add(it) }
                setItems(
                    listOf(
                        NiPEKSidebar.Item("home", "Home"),
                        NiPEKSidebar.Item("settings", "Settings"),
                    ),
                    selectedItemId = "home",
                )
                onItemSelected = { allowSwitch }
            }
            val page = View(context).apply { setBackgroundColor(Color.WHITE) }
            sidebar.setContentView(page)
            val widthSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
            val heightSpec = View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
            sidebar.measure(widthSpec, heightSpec)
            sidebar.layout(0, 0, sidebar.measuredWidth, sidebar.measuredHeight)

            assertEquals(NiPEKSidebar.State.CLOSED, sidebar.state)
            val underlay = sidebar.getChildAt(0)
            val foreground = sidebar.getChildAt(1)
            assertEquals(0f, underlay.translationX, 0f)
            assertEquals(0f, foreground.translationX, 0f)

            sidebar.open(animated = false)
            assertEquals(NiPEKSidebar.State.OPEN, sidebar.state)
            assertEquals(0f, underlay.translationX, 0f)
            assertEquals(underlay.width.toFloat(), foreground.translationX, 0.5f)

            assertTrue(sidebar.handleBackPressed())
            assertEquals(NiPEKSidebar.State.CLOSED, sidebar.state)
            assertFalse(sidebar.handleBackPressed())

            allowSwitch = false
            sidebar.open(animated = false)
            val itemsScroll = (underlay as LinearLayout).getChildAt(1) as android.widget.ScrollView
            val itemsColumn = itemsScroll.getChildAt(0) as LinearLayout
            itemsColumn.getChildAt(1).performClick()
            assertEquals("home", sidebar.selectedItemId)
            assertEquals(NiPEKSidebar.State.OPEN, sidebar.state)

            allowSwitch = true
            itemsColumn.getChildAt(1).performClick()
            assertEquals("settings", sidebar.selectedItemId)
            assertEquals(NiPEKSidebar.State.CLOSED, sidebar.state)
            assertTrue(states.contains(NiPEKSidebar.State.OPEN))
            assertEquals(NiPEKSidebar.State.CLOSED, states.last())
        }

    @Test
    fun sliderUpdatesAccentColorTracksTouchAndRestoresValueOnCancel() =
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val changes = mutableListOf<Float>()
            val finished = mutableListOf<Float>()
            val slider = NiPEKSlider(context).apply {
                reduceMotion = true
                selectionHapticsEnabled = false
                setRange(min = 0f, max = 100f, step = 10f, value = 20f)
                unit = "%"
                accentColor = 0xFF007AFF.toInt()
                onValueChanged = { changes.add(it) }
                onValueChangeFinished = { finished.add(it) }
            }
            val widthSpec = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY)
            val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            slider.measure(widthSpec, heightSpec)
            slider.layout(0, 0, slider.measuredWidth, slider.measuredHeight)
            val restingHeight = slider.height

            val start = SystemClock.uptimeMillis()
            fun dispatchTouch(action: Int, x: Float) {
                val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, slider.height / 2f, 0)
                try {
                    assertTrue(slider.dispatchTouchEvent(event))
                } finally {
                    event.recycle()
                }
            }

            dispatchTouch(MotionEvent.ACTION_DOWN, 150f)
            assertEquals(50f, slider.value, 0f)
            assertEquals(restingHeight, slider.height)
            dispatchTouch(MotionEvent.ACTION_MOVE, 240f)
            assertEquals(80f, slider.value, 0f)
            dispatchTouch(MotionEvent.ACTION_CANCEL, 240f)
            assertEquals(20f, slider.value, 0f)
            assertEquals(20f, changes.last(), 0f)
            assertTrue(finished.isEmpty())

            dispatchTouch(MotionEvent.ACTION_DOWN, 210f)
            dispatchTouch(MotionEvent.ACTION_UP, 210f)
            assertEquals(70f, slider.value, 0f)
            assertEquals(listOf(70f), finished)

            val bitmap = Bitmap.createBitmap(slider.width, slider.height, Bitmap.Config.ARGB_8888)
            slider.draw(Canvas(bitmap))
            assertEquals(0xFF007AFF.toInt(), bitmap.getPixel(30, slider.height / 2))
            assertTrue(slider.stateDescription.toString().contains("70"))
            assertTrue(slider.stateDescription.toString().contains("%"))
        }

    @Test
    fun sliderSupportsKeyboardAccessibilityAndDisabledState() =
        instrumentation.runOnMainSync {
            val slider = NiPEKSlider(instrumentation.targetContext).apply {
                reduceMotion = true
                selectionHapticsEnabled = false
                setRange(min = 0f, max = 1f, step = 0.1f, value = 0.2f)
            }
            val right = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)
            assertTrue(slider.onKeyDown(right.keyCode, right))
            assertEquals(0.3f, slider.value, 0f)

            val end = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MOVE_END)
            assertTrue(slider.onKeyDown(end.keyCode, end))
            assertEquals(1f, slider.value, 0f)

            val home = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MOVE_HOME)
            assertTrue(slider.onKeyDown(home.keyCode, home))
            assertEquals(0f, slider.value, 0f)

            val args = Bundle().apply {
                putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 0.64f)
            }
            assertTrue(slider.performAccessibilityAction(android.R.id.accessibilityActionSetProgress, args))
            assertEquals(0.6f, slider.value, 0f)

            val range = slider.createAccessibilityNodeInfo().rangeInfo
            assertEquals(0f, range.min, 0f)
            assertEquals(1f, range.max, 0f)
            assertEquals(0.6f, range.current, 0f)

            slider.isEnabled = false
            assertFalse(slider.onKeyDown(right.keyCode, right))
            assertFalse(slider.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
            assertEquals(0.6f, slider.value, 0f)
        }
}
