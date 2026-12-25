package com.fskeyboard.ime.settings

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.ui.contrastRatio
import com.fskeyboard.ime.ui.KeyLayout
import com.fskeyboard.ime.ui.ThemeSide
import com.fskeyboard.ime.ui.dp

/** Small view builders for the theme editor. Every tap target is at least 48 dp. */
internal object ThemeViews {
    private const val MIN_TARGET_DP = 48
    private const val PAD_DP = SettingsKit.ROW_PAD_DP

    /** Choices this short fit side by side in one bar. Longer ones become pills that wrap. */
    private const val SEGMENT_CHARS = 14
    private const val SEGMENT_MAX = 5

    /** The name of a choice. The choice itself comes under it. Both line up with the other rows of a card. */
    fun heading(context: Context, text: String): TextView = SettingsKit.name(context, text).apply {
        setPadding(context.dp(PAD_DP), context.dp(14), context.dp(PAD_DP), 0)
        SettingsKit.markHeading(this)
    }

    fun note(context: Context, text: String): TextView = SettingsKit.note(context, text).apply {
        setPadding(context.dp(PAD_DP), context.dp(8), context.dp(PAD_DP), context.dp(8))
    }

    /** Where a control sits in a card: [top] under what is above it, and in line with the text. */
    fun inset(context: Context, width: Int = ViewGroup.LayoutParams.WRAP_CONTENT, top: Int = 10, bottom: Int = 14) =
        LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(context.dp(PAD_DP), context.dp(top), context.dp(PAD_DP), context.dp(bottom))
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

    /** True when the page is drawn light on dark. */
    fun pageIsDark(context: Context): Boolean = contrastRatio(pageText(context), 0xFF000000.toInt()) >
        contrastRatio(pageText(context), 0xFFFFFFFF.toInt())

    /** The frame of a picture that can be chosen. */
    fun selectedFill(context: Context, selected: Boolean, radiusDp: Int = 14): GradientDrawable = GradientDrawable().apply {
        cornerRadius = context.dp(radiusDp).toFloat()
        setColor(context.getColor(if (selected) R.color.settings_tonal else R.color.settings_fill))
        if (selected) setStroke(context.dp(3), context.getColor(R.color.settings_accent))
    }

    /** The frame alone, to lie over a picture that fills its tile. */
    fun ring(context: Context): GradientDrawable = GradientDrawable().apply {
        cornerRadius = context.dp(14).toFloat()
        setStroke(context.dp(3), context.getColor(R.color.settings_accent))
    }

    private fun plainFill(context: Context, color: Int, radiusDp: Int = 14) = GradientDrawable().apply {
        cornerRadius = context.dp(radiusDp).toFloat()
        setColor(context.getColor(color))
    }

    /** Shows [chip] as chosen or not, in its look and for a screen reader. */
    fun markChip(chip: TextView, selected: Boolean, idle: Int = R.color.settings_fill) {
        val context = chip.context
        chip.background = plainFill(context, if (selected) R.color.settings_accent else idle)
        chip.setTextColor(context.getColor(if (selected) R.color.settings_on_accent else R.color.settings_text))
        chip.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        markSelected(chip, selected)
    }

    fun markSelected(view: View, selected: Boolean) {
        view.isSelected = selected
        if (Build.VERSION.SDK_INT >= 30) {
            view.stateDescription = if (selected) view.context.getString(R.string.theme_selected) else null
        }
    }

    /** A pill that can be selected. The selected state is real state, so a screen reader says it. */
    fun chip(context: Context, text: String, selected: Boolean, idle: Int = R.color.settings_fill, onClick: () -> Unit): TextView =
        WordFitTextView(context).apply {
            this.text = text
            textSize = 15f
            gravity = Gravity.CENTER
            minHeight = context.dp(MIN_TARGET_DP)
            minWidth = context.dp(MIN_TARGET_DP)
            setPadding(context.dp(14), context.dp(6), context.dp(14), context.dp(6))
            markChip(this, selected, idle)
            isClickable = true
            isFocusable = true
            contentDescription = text
            setOnClickListener { onClick() }
        }

    /** One of a few. All choices show at once: side by side when they are short, else on as many lines as they need. */
    fun chipRow(context: Context, labels: List<String>, selected: Int, onSelect: (Int) -> Unit): ViewGroup {
        val room = (SEGMENT_CHARS / context.resources.configuration.fontScale).toInt()
        val row = if (labels.size <= SEGMENT_MAX && labels.sumOf { it.length } <= room) {
            segment(context, labels, selected, onSelect = onSelect)
        } else {
            FlowRow(context).apply {
                labels.forEachIndexed { index, label -> addView(chip(context, label, index == selected) { onSelect(index) }) }
            }
        }
        row.layoutParams = inset(context, ViewGroup.LayoutParams.MATCH_PARENT)
        return row
    }

    /** Moves the mark in a row that [chipRow] made, without building it again. */
    fun markChosen(row: ViewGroup, selected: Int) {
        for (index in 0 until row.childCount) {
            val part = row.getChildAt(index) as TextView
            if (row is FlowRow) markChip(part, index == selected) else markPart(part, index == selected)
        }
    }

    private fun markPart(part: TextView, on: Boolean) {
        val context = part.context
        // The mark is smaller than the part, so the whole height still takes a tap.
        part.background = if (on) InsetDrawable(plainFill(context, R.color.settings_tonal, 12), context.dp(4)) else null
        part.setTextColor(context.getColor(if (on) R.color.settings_on_tonal else R.color.settings_text_soft))
        part.typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        // An inset background can bring its own padding.
        part.setPadding(context.dp(4), context.dp(4), context.dp(4), context.dp(4))
        markSelected(part, on)
    }

    /** A bar with a part for each choice. [said] is what a screen reader says for each. */
    fun segment(
        context: Context,
        labels: List<String>,
        selected: Int,
        said: List<String> = labels,
        onSelect: (Int) -> Unit,
    ): LinearLayout {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = plainFill(context, R.color.settings_fill, 16)
        }
        labels.forEachIndexed { index, label ->
            val part = WordFitTextView(context).apply {
                text = label
                textSize = 15f
                gravity = Gravity.CENTER
                minHeight = context.dp(MIN_TARGET_DP)
                minWidth = context.dp(MIN_TARGET_DP)
                markPart(this, index == selected)
                isClickable = true
                isFocusable = true
                contentDescription = said[index]
                setOnClickListener { onSelect(index) }
            }
            bar.addView(part, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
        return bar
    }

    /** Pills on one line that scrolls sideways, straight on the page. */
    fun chipStrip(context: Context, labels: List<String>, selected: Int, onSelect: (Int) -> Unit): ChipScroller {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(context.dp(SettingsKit.EDGE_DP), 0, context.dp(SettingsKit.EDGE_DP - 8), 0)
        }
        labels.forEachIndexed { index, label ->
            row.addView(
                chip(context, label, index == selected, R.color.settings_card) { onSelect(index) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = context.dp(8)
                },
            )
        }
        return ChipScroller(context, labels.joinToString("|")).apply { addView(row) }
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
        val row = FlowRow(context, columns = 3)
        layouts.forEachIndexed { index, layout ->
            val on = index == selected
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                minimumHeight = context.dp(MIN_TARGET_DP)
                setPadding(context.dp(7), context.dp(7), context.dp(7), context.dp(6))
                background = selectedFill(context, on)
                markSelected(this, on)
                isClickable = true
                isFocusable = true
                contentDescription = names[index]
                setOnClickListener { onSelect(index) }
            }
            cell.addView(KeyLayoutThumb(context, layout, side), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(60)))
            cell.addView(
                WordFitTextView(context).apply {
                    text = names[index]
                    textSize = 13f
                    setTextColor(pageText(context))
                    gravity = Gravity.CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
            )
            row.addView(cell)
        }
        row.layoutParams = inset(context, ViewGroup.LayoutParams.MATCH_PARENT)
        return row
    }

    /** Tabs that share one row equally, so all of them fit on a narrow screen. */
    fun tabBar(context: Context, labels: List<String>, selected: Int, onSelect: (Int) -> Unit): View {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        labels.forEachIndexed { index, label ->
            val tab = chip(context, label, index == selected, R.color.settings_card) { onSelect(index) }.apply {
                setPadding(context.dp(2), context.dp(6), context.dp(2), context.dp(6))
                minWidth = 0
                maxLines = 2
            }
            val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            params.setMargins(0, 0, if (index == labels.lastIndex) 0 else context.dp(6), 0)
            row.addView(tab, params)
        }
        return row
    }

    /** A labelled on/off row. The switch is real state, so a screen reader says it. */
    fun switchRow(context: Context, label: String, checked: Boolean, note: String = "", onChange: (Boolean) -> Unit): View =
        SettingsKit.switchRow(context, View.NO_ID, label, note, checked, onChange)

    /** A labelled color square. Shows the opaque color of the theme side. */
    fun colorRow(context: Context, label: String, color: Int, onClick: () -> Unit): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.dp(SettingsKit.ROW_DP)
            setPadding(context.dp(PAD_DP), context.dp(8), context.dp(PAD_DP), context.dp(8))
            setBackgroundResource(R.drawable.settings_row)
            isClickable = true
            isFocusable = true
            contentDescription = context.getString(R.string.theme_color_row, label, hexOf(color))
            setOnClickListener { onClick() }
        }
        row.addView(SettingsKit.name(context, label), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(SettingsKit.note(context, hexOf(color)), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val swatch = View(context).apply { background = ThemeSwatch.drawable(context, color) }
        row.addView(swatch, LinearLayout.LayoutParams(context.dp(52), context.dp(36)).apply { marginStart = context.dp(12) })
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
    ): View = SettingsSlider(
        context, View.NO_ID, label, "", min..max, null, value.coerceIn(min, max), describe,
        onMove = change, onDone = { end() }, onStart = begin,
    )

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
                background = selectedFill(context, on)
                markSelected(this, on)
                isClickable = true
                isFocusable = true
                contentDescription = name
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
                    height = (context.dp(32) * context.resources.configuration.fontScale.coerceAtLeast(1f)).toInt()
                    gravity = Gravity.CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
            )
            cell.addView(
                WordFitTextView(context).apply {
                    text = name
                    textSize = 13f
                    setTextColor(pageText(context))
                    gravity = Gravity.CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
            )
            val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            params.setMargins(0, 0, if (index == names.lastIndex) 0 else context.dp(6), 0)
            row.addView(cell, params)
        }
        row.layoutParams = inset(context, ViewGroup.LayoutParams.MATCH_PARENT)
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
        column.addView(heading(context, label))
        val edit = android.widget.EditText(context).apply {
            dressBox(this)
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
        column.addView(edit, inset(context, ViewGroup.LayoutParams.MATCH_PARENT, bottom = 0))
        column.addView(
            button(context, resetLabel) {
                // The box is about to be rebuilt. What was typed must not be saved over the reset.
                shown = edit.text.toString()
                onReset()
            },
            inset(context),
        )
        return column
    }

    /** A box to type in, with an edge that shows on the card. */
    fun dressBox(edit: android.widget.EditText) {
        val context = edit.context
        edit.background = GradientDrawable().apply {
            cornerRadius = context.dp(14).toFloat()
            setColor(context.getColor(R.color.settings_fill))
            setStroke(context.dp(1), context.getColor(R.color.settings_switch_off))
        }
        edit.setPadding(context.dp(14), context.dp(12), context.dp(14), context.dp(12))
        edit.textSize = 16f
    }

    fun button(context: Context, text: String, onClick: () -> Unit): TextView =
        SettingsKit.tonalButton(context, View.NO_ID, text).apply { setOnClickListener { onClick() } }
}

internal object ThemeSwatch {
    fun drawable(context: Context, color: Int): GradientDrawable {
        val night = ThemeViews.pageIsDark(context)
        return GradientDrawable().apply {
            setColor(color or 0xFF000000.toInt())
            cornerRadius = context.dp(11).toFloat()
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
