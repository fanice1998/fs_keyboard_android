package com.fskeyboard.ime.settings

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.haloColor
import com.fskeyboard.ime.ui.isNightMode

/** Small view builders for the theme editor. Every tap target is at least 48 dp. */
internal object ThemeViews {
    private const val MIN_TARGET_DP = 48

    fun heading(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        textSize = 16f
        setPadding(0, context.dp(16), 0, context.dp(4))
        accessibilityHeading(this)
    }

    private fun accessibilityHeading(view: View) {
        if (Build.VERSION.SDK_INT >= 28) view.isAccessibilityHeading = true
    }

    fun note(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        textSize = 14f
        setPadding(0, context.dp(4), 0, context.dp(4))
    }

    fun selectedFill(context: Context, selected: Boolean, radiusDp: Int = 24): GradientDrawable {
        val night = context.isNightMode()
        return GradientDrawable().apply {
            cornerRadius = context.dp(radiusDp).toFloat()
            if (selected) {
                setColor(if (night) 0xFF2E4A7D.toInt() else 0xFFD6E6FA.toInt())
                setStroke(context.dp(2), if (night) 0xFF8AB4F8.toInt() else 0xFF1A73E8.toInt())
            } else {
                setColor(0x00000000)
                setStroke(context.dp(1), if (night) 0xFF8E8E93.toInt() else 0xFF8E8E93.toInt())
            }
        }
    }

    /** A pill that can be selected. The selected state is real state, so a screen reader says it. */
    fun chip(context: Context, text: String, selected: Boolean, onClick: () -> Unit): TextView =
        TextView(context).apply {
            this.text = text
            textSize = 15f
            gravity = Gravity.CENTER
            minHeight = context.dp(MIN_TARGET_DP)
            minWidth = context.dp(MIN_TARGET_DP)
            setPadding(context.dp(14), context.dp(6), context.dp(14), context.dp(6))
            background = selectedFill(context, selected)
            isSelected = selected
            isClickable = true
            isFocusable = true
            contentDescription = text
            if (Build.VERSION.SDK_INT >= 30) {
                stateDescription = if (selected) context.getString(R.string.theme_selected) else null
            }
            setOnClickListener { onClick() }
        }

    /** A row of chips that scrolls sideways when it does not fit. */
    fun chipRow(context: Context, labels: List<String>, selected: Int, onSelect: (Int) -> Unit): View {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        labels.forEachIndexed { index, label ->
            val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            params.setMargins(0, 0, context.dp(8), 0)
            row.addView(chip(context, label, index == selected) { onSelect(index) }, params)
        }
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    /** Tabs that share one row equally, so all of them fit on a narrow screen. */
    fun tabBar(context: Context, labels: List<String>, selected: Int, onSelect: (Int) -> Unit): View {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        labels.forEachIndexed { index, label ->
            val tab = chip(context, label, index == selected) { onSelect(index) }.apply {
                textSize = 14f
                setPadding(context.dp(2), context.dp(6), context.dp(2), context.dp(6))
                minWidth = 0
                maxLines = 1
            }
            val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            params.setMargins(0, 0, if (index == labels.lastIndex) 0 else context.dp(4), 0)
            row.addView(tab, params)
        }
        return row
    }

    /** A labelled on/off row. The switch is real state, so a screen reader says it. */
    fun switchRow(context: Context, label: String, checked: Boolean, onChange: (Boolean) -> Unit): View =
        android.widget.Switch(context).apply {
            text = label
            textSize = 16f
            isChecked = checked
            minimumHeight = context.dp(MIN_TARGET_DP)
            setOnCheckedChangeListener { _, on -> onChange(on) }
        }

    /** A labelled color square. Shows the opaque color of the theme side. */
    fun colorRow(context: Context, label: String, color: Int, onClick: () -> Unit): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.dp(MIN_TARGET_DP)
            isClickable = true
            isFocusable = true
            contentDescription = context.getString(R.string.theme_color_row, label, hexOf(color))
            setOnClickListener { onClick() }
        }
        row.addView(
            TextView(context).apply {
                text = label
                textSize = 16f
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        val swatch = TextView(context).apply {
            text = hexOf(color)
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(haloColor(color))
            background = ThemeSwatch.drawable(context, color)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        row.addView(swatch, LinearLayout.LayoutParams(context.dp(88), context.dp(36)))
        return row
    }

    /**
     * A labelled slider. [begin] runs when the finger lands, [change] on every move by the user,
     * and [end] when it lifts, so a whole drag can be one undo step.
     */
    fun slider(
        context: Context,
        label: String,
        min: Int,
        max: Int,
        value: Int,
        describe: (Int) -> String,
        begin: () -> Unit,
        change: (Int) -> Unit,
        end: () -> Unit,
    ): View {
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val caption = TextView(context).apply {
            text = context.getString(R.string.theme_slider_caption, label, describe(value))
            textSize = 16f
            setPadding(0, context.dp(8), 0, 0)
        }
        column.addView(caption)
        val seek = SeekBar(context).apply {
            this.min = min
            this.max = max
            progress = value.coerceIn(min, max)
            minimumHeight = context.dp(MIN_TARGET_DP)
            contentDescription = label
            if (Build.VERSION.SDK_INT >= 30) stateDescription = describe(value)
        }
        // A key press or a screen reader moves the slider without a touch, so that move is its own step.
        var tracking = false
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                caption.text = context.getString(R.string.theme_slider_caption, label, describe(progress))
                if (Build.VERSION.SDK_INT >= 30) seekBar.stateDescription = describe(progress)
                if (!fromUser) return
                if (!tracking) begin()
                change(progress)
                if (!tracking) end()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) {
                tracking = true
                begin()
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                tracking = false
                end()
            }
        })
        column.addView(seek, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return column
    }

    fun button(context: Context, text: String, onClick: () -> Unit): TextView = chip(context, text, false, onClick).apply {
        background = selectedFill(context, false, radiusDp = 8)
    }
}

internal object ThemeSwatch {
    fun drawable(context: Context, color: Int): GradientDrawable {
        val night = context.isNightMode()
        return GradientDrawable().apply {
            setColor(color or 0xFF000000.toInt())
            cornerRadius = context.dp(6).toFloat()
            setStroke(context.dp(1), if (night) 0xFFC7C7CC.toInt() else 0xFF3A3A3C.toInt())
        }
    }
}
