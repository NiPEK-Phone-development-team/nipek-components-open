package com.example.nipekcomponentsopen

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.nipek_components_open.NiPEKList
import com.example.nipek_components_open.NiPEKProgressIndicator
import com.example.nipek_components_open.NiPEKSidebar
import com.example.nipek_components_open.NiPEKSlider
import com.example.nipek_components_open.NiPEKTopBar
import com.example.nipek_components_open.NiPEKWheelPicker
import java.text.NumberFormat
import kotlin.math.roundToInt

class ComponentPreviewActivity : Activity() {
    private lateinit var wheel: NiPEKWheelPicker
    private lateinit var sidebar: NiPEKSidebar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val percentages = (0..100 step 5).map { it / 100f }
        val percentFormat = NumberFormat.getPercentInstance(resources.configuration.locales[0])
        val labels = percentages.map { percentFormat.format(it.toDouble()) }
        val defaultIndex = percentages.indexOf(0.5f)
        val initialIndex = savedInstanceState?.getInt(SELECTED_INDEX) ?: defaultIndex
        val progressLabel = TextView(this).apply { textSize = 17f }
        val indicator = NiPEKProgressIndicator(this).apply {
            style = NiPEKProgressIndicator.Style(heightDp = 10f)
            contentDescription = getString(R.string.preview_progress_sample)
        }
        val presets = listOf(0.25f, 0.5f, 0.75f).map(percentages::indexOf)
        val progressPresets = NiPEKList(this)
        val slider = NiPEKSlider(this).apply {
            contentDescription = getString(R.string.preview_slider_sample)
            setRange(min = 0f, max = 100f, step = 5f, value = percentages[initialIndex] * 100f)
            unit = "%"
        }
        val accentSlider = NiPEKSlider(this).apply {
            contentDescription = getString(R.string.preview_slider_accent_sample)
            setRange(min = 0f, max = 100f, value = 65f)
            unit = "%"
            accentColor = 0xFF007AFF.toInt()
        }
        fun showProgress(index: Int) {
            progressLabel.text = labels[index]
            indicator.progress = percentages[index]
            slider.value = percentages[index] * 100f
            progressPresets.selectedItemId = labels[index].takeIf { index in presets }
        }
        slider.onValueChanged = { value ->
            val index = (value / 5f).roundToInt().coerceIn(percentages.indices)
            wheel.selectedIndex = index
            progressLabel.text = labels[index]
            indicator.progress = percentages[index]
            progressPresets.selectedItemId = labels[index].takeIf { index in presets }
        }
        wheel = NiPEKWheelPicker(this).apply {
            contentDescription = getString(R.string.preview_wheel_sample)
            setItems(labels, initialIndex)
            onSelectionChanged = { index, _ -> showProgress(index) }
        }
        progressPresets.setItems(presets.map { index ->
            NiPEKList.Item(labels[index]) {
                wheel.selectedIndex = index
                showProgress(index)
            }
        })
        showProgress(initialIndex)

        val screenBackground = obtainStyledAttributes(intArrayOf(android.R.attr.colorBackground)).let { attrs ->
            try {
                attrs.getColor(0, Color.WHITE)
            } finally {
                attrs.recycle()
            }
        }
        val progressHeading = heading(R.string.preview_progress)
        val sliderHeading = heading(R.string.preview_slider)
        val wheelHeading = heading(R.string.preview_wheel)
        val listHeading = heading(R.string.preview_list)

        val topBar = NiPEKTopBar(this).apply {
            style = style.copy(gradientColor = screenBackground)
            title = getString(R.string.app_name)
            avoidSystemBars = true
            setStartAction(getString(R.string.preview_sidebar_menu)) {
                sidebar.toggle()
            }
            setEndAction(getString(R.string.preview_reset)) {
                wheel.selectedIndex = defaultIndex
                showProgress(defaultIndex)
            }
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(32))
            addView(progressHeading)
            addView(progressLabel, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = dp(12)
                bottomMargin = dp(8)
            })
            addView(indicator, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(sliderHeading, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = dp(36)
            })
            addView(slider, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = dp(8)
            })
            addView(accentSlider, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = dp(12)
            })
            addView(wheelHeading, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = dp(36)
            })
            addView(wheel, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                topMargin = dp(8)
                gravity = Gravity.CENTER_HORIZONTAL
            })
            addView(listHeading, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = dp(36)
            })
            addView(progressPresets, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = dp(8)
            })
        }
        val scroll = ScrollView(this).apply {
            addView(content)
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, 0, bars.right, bars.bottom)
                insets
            }
        }
        topBar.addOnLayoutChangeListener { _, _, _, _, bottom, _, _, _, _ ->
            content.setPadding(content.paddingLeft, bottom + dp(8), content.paddingRight, content.paddingBottom)
        }
        val page = FrameLayout(this).apply {
            setBackgroundColor(screenBackground)
            addView(scroll, MATCH_PARENT, MATCH_PARENT)
            addView(topBar, MATCH_PARENT, WRAP_CONTENT)
        }
        sidebar = NiPEKSidebar(this).apply {
            header = getString(R.string.app_name)
            avoidSystemBars = true
            setItems(
                listOf(
                    NiPEKSidebar.Item("home", getString(R.string.preview_sidebar_home)),
                    NiPEKSidebar.Item("progress", getString(R.string.preview_sidebar_progress)),
                    NiPEKSidebar.Item("slider", getString(R.string.preview_sidebar_slider)),
                    NiPEKSidebar.Item("wheel", getString(R.string.preview_sidebar_wheel)),
                    NiPEKSidebar.Item("list", getString(R.string.preview_sidebar_list)),
                ),
                selectedItemId = "home",
            )
            onItemSelected = { item ->
                val targetY = when (item.id) {
                    "progress" -> progressHeading.top
                    "slider" -> sliderHeading.top
                    "wheel" -> wheelHeading.top
                    "list" -> listHeading.top
                    else -> 0
                }
                scroll.smoothScrollTo(0, (targetY - topBar.height).coerceAtLeast(0))
                true
            }
            setContentView(page)
        }
        setContentView(sidebar)
        window.insetsController?.setSystemBarsAppearance(
            if (topBar.foregroundColor == Color.BLACK) APPEARANCE_LIGHT_STATUS_BARS else 0,
            APPEARANCE_LIGHT_STATUS_BARS,
        )
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (sidebar.handleBackPressed()) return
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(SELECTED_INDEX, wheel.selectedIndex)
        super.onSaveInstanceState(outState)
    }

    private fun heading(label: Int) = TextView(this).apply {
        setText(label)
        textSize = 22f
        isAccessibilityHeading = true
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private companion object {
        const val SELECTED_INDEX = "selectedIndex"
    }
}
