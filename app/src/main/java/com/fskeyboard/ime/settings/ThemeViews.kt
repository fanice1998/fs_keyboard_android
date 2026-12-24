package com.fskeyboard.ime.settings

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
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
import com.fskeyboard.ime.ui.contrastRatio
import com.fskeyboard.ime.ui.KeyLayout
import com.fskeyboard.ime.ui.ThemeSide
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.haloColor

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

    /** The page's main text color. */
    fun pageText(context: Context): Int {
        val found = context.obtainStyledAttributes(intArrayOf(android.R.attr.textColorPrimary))
        return try {
            found.getColor(0, 0xFFFFFFFF.toInt())
        } finally {
            found.recycle()
        }
    }

    /**
     * True when the page is drawn light on dark. The settings theme is dark whatever the phone is
     * set to, so the phone's own light or dark mode does not answer this.
     */
    fun pageIsDark(context: Context): Boolean = contrastRatio(pageText(context), 0xFF000000.toInt()) >
        contrastRatio(pageText(context), 0xFFFFFFFF.toInt())

    fun selectedFill(context: Context, selected: Boolean, radiusDp: Int = 24): GradientDrawable {
        val night = pageIsDark(context)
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
            setTextColor(pageText(context))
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

    /**
     * The five key styles as small pictures: 2 rows of 3 keys in the colors of [side]. Each one
     * is a real button with a name and a selected state.
     */
    fun layoutPicker(
        context: Context,
        layouts: List<KeyLayout>,
        names: List<String>,
        selected: Int,
        side: ThemeSide,
        onSelect: (Int) -> Unit,
    ): View {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        layouts.forEachIndexed { index, layout ->
            val on = index == selected
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                minimumHeight = context.dp(MIN_TARGET_DP)
                setPadding(context.dp(4), context.dp(4), context.dp(4), context.dp(4))
                background = selectedFill(context, on, 12)
                isSelected = on
                isClickable = true
                isFocusable = true
                contentDescription = names[index]
                if (Build.VERSION.SDK_INT >= 30) {
                    stateDescription = if (on) context.getString(R.string.theme_selected) else null
                }
                setOnClickListener { onSelect(index) }
            }
            cell.addView(KeyLayoutThumb(context, layout, side), LinearLayout.LayoutParams(context.dp(64), context.dp(44)))
            cell.addView(
                TextView(context).apply {
                    text = names[index]
                    textSize = 12f
                    setTextColor(pageText(context))
                    gravity = Gravity.CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
            )
            val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            params.setMargins(0, 0, context.dp(8), 0)
            row.addView(cell, params)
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

    /**
     * One cell for each font, each written in its own typeface. A real button with a name and a
     * selected state. [faces] has a typeface for each cell, null for the system font.
     */
    fun fontRow(
        context: Context,
        names: List<String>,
        sample: String,
        faces: List<android.graphics.Typeface?>,
        selected: Int,
        onSelect: (Int) -> Unit,
    ): View {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        names.forEachIndexed { index, name ->
            val on = index == selected
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                minimumHeight = context.dp(MIN_TARGET_DP)
                minimumWidth = context.dp(MIN_TARGET_DP)
                setPadding(context.dp(6), context.dp(6), context.dp(6), context.dp(6))
                background = selectedFill(context, on, 12)
                isSelected = on
                isClickable = true
                isFocusable = true
                contentDescription = name
                if (Build.VERSION.SDK_INT >= 30) {
                    stateDescription = if (on) context.getString(R.string.theme_selected) else null
                }
                setOnClickListener { onSelect(index) }
            }
            cell.addView(
                TextView(context).apply {
                    text = sample
                    textSize = 20f
                    setTextColor(pageText(context))
                    typeface = faces[index]
                    // One line in a fixed height, so the cards are the same whatever room a font asks for.
                    setSingleLine(true)
                    includeFontPadding = false
                    height = context.dp(32)
                    gravity = Gravity.CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
            )
            cell.addView(
                TextView(context).apply {
                    text = name
                    textSize = 12f
                    setTextColor(pageText(context))
                    gravity = Gravity.CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
            )
            val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            params.setMargins(0, 0, if (index == names.lastIndex) 0 else context.dp(6), 0)
            row.addView(cell, params)
        }
        return row
    }

    /**
     * A line of text to edit, with a button that goes back to the default. [onCommit] runs when
     * the user finishes (the keyboard's done key, or leaving the box). [maxChars] counts characters.
     */
    fun textRow(
        context: Context,
        label: String,
        value: String,
        maxChars: Int,
        resetLabel: String,
        onCommit: (String) -> Unit,
        onReset: () -> Unit,
    ): View {
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        column.addView(
            TextView(context).apply {
                text = label
                textSize = 16f
                setPadding(0, context.dp(8), 0, 0)
            },
        )
        val edit = android.widget.EditText(context).apply {
            setText(value)
            setSingleLine(true)
            minimumHeight = context.dp(MIN_TARGET_DP)
            contentDescription = label
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            filters = arrayOf(
                android.text.InputFilter { source, start, end, dest, dstart, dend ->
                    // Counts characters, not UTF-16 units, so one emoji is one.
                    val keep = maxChars - (dest.toString().codePointCount(0, dest.length) -
                        dest.toString().codePointCount(dstart, dend))
                    if (keep <= 0) {
                        ""
                    } else {
                        val piece = source.subSequence(start, end).toString()
                        if (piece.codePointCount(0, piece.length) <= keep) {
                            null
                        } else {
                            piece.substring(0, piece.offsetByCodePoints(0, keep))
                        }
                    }
                },
            )
        }
        var shown = value
        fun commit() {
            val now = edit.text.toString()
            if (now == shown) return
            shown = now
            onCommit(now)
        }
        edit.setOnEditorActionListener { _, _, _ ->
            commit()
            true
        }
        edit.setOnFocusChangeListener { _, focused -> if (!focused) commit() }
        column.addView(edit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(
            button(context, resetLabel) {
                // The box is about to be rebuilt. What was typed must not be saved over the reset.
                shown = edit.text.toString()
                onReset()
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { setMargins(0, context.dp(8), 0, 0) },
        )
        return column
    }

    fun button(context: Context, text: String, onClick: () -> Unit): TextView = chip(context, text, false, onClick).apply {
        background = selectedFill(context, false, radiusDp = 8)
    }
}

internal object ThemeSwatch {
    fun drawable(context: Context, color: Int): GradientDrawable {
        val night = ThemeViews.pageIsDark(context)
        return GradientDrawable().apply {
            setColor(color or 0xFF000000.toInt())
            cornerRadius = context.dp(6).toFloat()
            setStroke(context.dp(1), if (night) 0xFFC7C7CC.toInt() else 0xFF3A3A3C.toInt())
        }
    }
}

/** One style picture: 2×3 keys drawn with the theme's own colors. Drawn only here, never on the keyboard. */
internal class KeyLayoutThumb(
    context: Context,
    private val layout: KeyLayout,
    private val side: ThemeSide,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val unit = context.dp(1).toFloat()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        paint.style = Paint.Style.FILL
        paint.color = side.background
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, unit * 6f, unit * 6f, paint)
        val pad = unit * 5f
        val cellW = (w - 2f * pad) / COLS
        val cellH = (h - 2f * pad) / ROWS
        val gap = unit * 3f
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = unit * 11f
        for (r in 0 until ROWS) {
            for (c in 0 until COLS) {
                val left = pad + c * cellW
                val top = pad + r * cellH
                val right = left + cellW
                val bottom = top + cellH
                paint.style = Paint.Style.FILL
                when (layout) {
                    KeyLayout.SPLIT -> {
                        rect.set(left + gap / 2f, top + gap / 2f, right - gap / 2f, bottom - gap / 2f)
                        paint.color = side.key
                        canvas.drawRoundRect(rect, unit * 3f, unit * 3f, paint)
                    }
                    KeyLayout.JOINED -> {
                        rect.set(left, top + gap / 2f, right, bottom - gap / 2f)
                        paint.color = side.key
                        canvas.drawRect(rect, paint)
                        if (c < COLS - 1) {
                            paint.color = (side.label and 0x00FFFFFF) or (0x38 shl 24)
                            canvas.drawRect(right - unit, rect.top, right, rect.bottom, paint)
                        }
                    }
                    KeyLayout.GRID -> {
                        rect.set(left, top, right, bottom)
                        paint.color = side.key
                        canvas.drawRect(rect, paint)
                        paint.color = side.keyBorder
                        canvas.drawRect(left, top, right, top + unit, paint)
                        canvas.drawRect(left, bottom - unit, right, bottom, paint)
                        canvas.drawRect(left, top, left + unit, bottom, paint)
                        canvas.drawRect(right - unit, top, right, bottom, paint)
                    }
                    KeyLayout.CAP -> {
                        val depth = unit * 2.5f
                        rect.set(left + gap / 2f, top + gap / 2f, right - gap / 2f, bottom - gap / 2f)
                        paint.color = com.fskeyboard.ime.ui.mix(side.key, 0xFF000000.toInt(), 0.35f)
                        canvas.drawRoundRect(rect.left, rect.bottom - depth * 2f, rect.right, rect.bottom, unit * 3f, unit * 3f, paint)
                        paint.color = side.key
                        canvas.drawRoundRect(rect.left, rect.top, rect.right, rect.bottom - depth, unit * 3f, unit * 3f, paint)
                    }
                    KeyLayout.BARE -> rect.set(left, top, right, bottom)
                }
                paint.color = side.label
                val baseline = (top + bottom) / 2f - (paint.ascent() + paint.descent()) / 2f
                canvas.drawText("ㄅ", (left + right) / 2f, baseline, paint)
            }
        }
    }

    private companion object {
        const val COLS = 3
        const val ROWS = 2
    }
}
