package com.fskeyboard.ime.settings

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.haloColor
import com.fskeyboard.ime.ui.parseHexColor
import kotlin.math.roundToInt

/** "RRGGBB" with a leading #, for the text field and the spoken name of a swatch. */
internal fun hexOf(color: Int): String = String.format("#%06X", color and 0xFFFFFF)

/** The color dialog: hue, saturation and value sliders, a hex field, and swatches to tap. */
internal object ThemeColorPicker {
    private const val COLUMNS = 5

    /** A small set that works for most themes. */
    val COMMON: List<Int> = listOf(
        0xFFFFFFFF, 0xFFF2F2F7, 0xFFC7C7CC, 0xFF8E8E93, 0xFF3A3A3C, 0xFF000000,
        0xFFB42318, 0xFFF59E0B, 0xFFFACC15, 0xFF15803D, 0xFF0F766E, 0xFF1D4ED8,
        0xFF6D28D9, 0xFFDB2777, 0xFF92400E, 0xFFDBE7F3, 0xFFFFE58A, 0xFFBCD9F3,
    ).map { it.toInt() }

    fun show(
        activity: Activity,
        title: String,
        current: Int,
        themeColors: List<Int>,
        onPicked: (Int) -> Unit,
    ) {
        val hsv = FloatArray(3)
        Color.colorToHSV(current, hsv)
        var color = current or 0xFF000000.toInt()
        var updating = false

        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dp(16), activity.dp(8), activity.dp(16), activity.dp(8))
        }
        val scroll = ScrollView(activity).apply { addView(column) }

        val sample = TextView(activity).apply {
            gravity = android.view.Gravity.CENTER
            minHeight = activity.dp(48)
            textSize = 16f
        }
        column.addView(sample, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, activity.dp(56)))

        val hex = EditText(activity).apply {
            ThemeViews.dressBox(this)
            hint = activity.getString(R.string.appearance_hex_hint)
            inputType = InputType.TYPE_CLASS_TEXT
            minHeight = activity.dp(48)
            contentDescription = activity.getString(R.string.theme_color_hex)
            setSingleLine()
        }

        fun seek(label: String, max: Int): SeekBar {
            val name = TextView(activity).apply {
                text = label
                setPadding(0, activity.dp(8), 0, 0)
            }
            column.addView(name)
            val bar = SettingsSeekBar(activity, null).apply {
                this.max = max
                minimumHeight = activity.dp(48)
                contentDescription = label
            }
            column.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            return bar
        }

        val hueBar = seek(activity.getString(R.string.theme_color_hue), 360)
        val saturationBar = seek(activity.getString(R.string.theme_color_saturation), 100)
        val valueBar = seek(activity.getString(R.string.theme_color_value), 100)
        column.addView(hex, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        fun paint() {
            sample.background = swatchBackground(activity, color, selected = false)
            sample.setTextColor(haloColor(color))
            sample.text = hexOf(color)
            sample.contentDescription = activity.getString(R.string.theme_color_current, hexOf(color))
        }

        fun spoken(bar: SeekBar, text: String) {
            if (Build.VERSION.SDK_INT >= 30) bar.stateDescription = text
        }

        fun showAll(fromHex: Boolean) {
            updating = true
            hueBar.progress = hsv[0].roundToInt().coerceIn(0, 360)
            saturationBar.progress = (hsv[1] * 100f).roundToInt().coerceIn(0, 100)
            valueBar.progress = (hsv[2] * 100f).roundToInt().coerceIn(0, 100)
            spoken(hueBar, "${hueBar.progress}")
            spoken(saturationBar, activity.getString(R.string.percent, saturationBar.progress))
            spoken(valueBar, activity.getString(R.string.percent, valueBar.progress))
            if (!fromHex) hex.setText(hexOf(color))
            paint()
            updating = false
        }

        fun setColor(next: Int, fromHex: Boolean = false) {
            color = next or 0xFF000000.toInt()
            Color.colorToHSV(color, hsv)
            showAll(fromHex)
        }

        val fromSliders = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (updating || !fromUser) return
                hsv[0] = hueBar.progress.toFloat().coerceIn(0f, 359.9f)
                hsv[1] = saturationBar.progress / 100f
                hsv[2] = valueBar.progress / 100f
                color = Color.HSVToColor(hsv)
                showAll(false)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
        }
        hueBar.setOnSeekBarChangeListener(fromSliders)
        saturationBar.setOnSeekBarChangeListener(fromSliders)
        valueBar.setOnSeekBarChangeListener(fromSliders)
        hex.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

            override fun afterTextChanged(s: Editable?) {
                if (updating) return
                val parsed = parseHexColor(s?.toString().orEmpty()) ?: return
                setColor(parsed, fromHex = true)
            }
        })

        fun addSwatches(heading: Int, colors: List<Int>) {
            if (colors.isEmpty()) return
            column.addView(
                TextView(activity).apply {
                    setText(heading)
                    setPadding(0, activity.dp(16), 0, activity.dp(4))
                },
            )
            val grid = GridLayout(activity).apply { columnCount = COLUMNS }
            colors.forEachIndexed { index, swatchColor ->
                val swatch = View(activity).apply {
                    background = swatchBackground(activity, swatchColor, selected = false)
                    isClickable = true
                    isFocusable = true
                    contentDescription = activity.getString(R.string.theme_color_swatch, hexOf(swatchColor))
                    setOnClickListener { setColor(swatchColor) }
                }
                val params = GridLayout.LayoutParams(GridLayout.spec(index / COLUMNS), GridLayout.spec(index % COLUMNS, 1f))
                params.width = 0
                params.height = activity.dp(48)
                params.setMargins(activity.dp(3), activity.dp(3), activity.dp(3), activity.dp(3))
                grid.addView(swatch, params)
            }
            column.addView(grid)
        }
        addSwatches(R.string.theme_color_used, themeColors.distinct())
        addSwatches(R.string.theme_color_common, COMMON)

        showAll(false)
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(scroll)
            .setPositiveButton(android.R.string.ok) { _, _ -> onPicked(color) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** A color square with an outline that shows on both a light and a dark page. */
    fun swatchBackground(activity: Activity, color: Int, selected: Boolean): GradientDrawable {
        val night = ThemeViews.pageIsDark(activity)
        val line = if (night) 0xFFC7C7CC.toInt() else 0xFF3A3A3C.toInt()
        return GradientDrawable().apply {
            setColor(color or 0xFF000000.toInt())
            cornerRadius = activity.dp(11).toFloat()
            setStroke(activity.dp(if (selected) 3 else 1), line)
        }
    }
}
