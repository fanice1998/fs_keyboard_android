package com.fskeyboard.ime.settings

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.format.DateUtils
import android.text.style.CharacterStyle
import android.text.style.RelativeSizeSpan
import android.text.style.TypefaceSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.ui.dp
import java.time.LocalDate
import java.time.ZoneId

/**
 * The parts every settings page is built from, so all pages share one spacing, one type scale and
 * one set of controls. Sizes in dp: 14 beside a card, 12 between cards, 20 above a section, 64 for
 * the lowest row, 48 for the smallest target.
 */
internal object SettingsKit {
    const val EDGE_DP = 14
    const val CARD_GAP_DP = 12
    const val SECTION_GAP_DP = 20
    const val ROW_DP = 64
    const val ROW_PAD_DP = 16
    const val TARGET_DP = 48
    const val CARD_RADIUS_DP = 22

    const val NAME_SP = 17f
    const val NOTE_SP = 14f
    private const val SLIDE_DP = 48
    private const val SLIDE_MS = 220L
    private const val MEDIUM = "sans-serif-medium"

    fun isLandscape(context: Context): Boolean =
        context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    fun fullWidth() = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)

    fun column(context: Context) = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun line(context: Context) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun markHeading(view: View) {
        if (Build.VERSION.SDK_INT >= 28) view.isAccessibilityHeading = true
    }

    fun title(context: Context, text: String, sp: Float): TextView = WordFitTextView(context).apply {
        this.text = text
        textSize = sp
        typeface = Typeface.DEFAULT_BOLD
        toned(TonePart.TEXT) { setTextColor(it.text) }
        markHeading(this)
    }

    /** The name of a setting. */
    fun name(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        textSize = NAME_SP
        typeface = Typeface.create(MEDIUM, Typeface.NORMAL)
        toned(TonePart.TEXT) { setTextColor(it.text) }
    }

    /** What a setting does, or where it stands now. */
    fun note(context: Context, text: String = ""): TextView = TextView(context).apply {
        this.text = text
        textSize = NOTE_SP
        setLineSpacing(0f, 1.12f)
        toned(TonePart.TEXT) { setTextColor(it.soft) }
    }

    /** The name above and the note under it, in one text, so a screen reader says both at once. */
    fun nameAndNote(context: Context, name: String, note: String): CharSequence {
        val text = SpannableStringBuilder(name)
        text.setSpan(TypefaceSpan(MEDIUM), 0, name.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (note.isEmpty()) return text
        text.append('\n').append(note)
        val from = name.length + 1
        text.setSpan(RelativeSizeSpan(NOTE_SP / NAME_SP), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(SoftSpan(context), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return text
    }

    /** "12 月 26 日", in the language of the app. */
    fun day(context: Context, date: LocalDate): String = DateUtils.formatDateTime(
        context,
        date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_YEAR,
    )

    /** The switch is the whole row, so a tap anywhere on it counts. One that cannot be used now is pale, and its note says why. */
    fun switchRow(
        context: Context,
        id: Int,
        name: String,
        note: String,
        checked: Boolean,
        onChange: (Boolean) -> Unit,
    ): Switch = Switch(context).apply {
        this.id = id
        text = nameAndNote(context, name, note)
        textSize = NAME_SP
        setLineSpacing(0f, 1.1f)
        toned(TonePart.TEXT) { setTextColor(context.shapes(it).words(it.text)) }
        gravity = Gravity.CENTER_VERTICAL
        minHeight = context.dp(ROW_DP)
        setPadding(context.dp(ROW_PAD_DP), context.dp(12), context.dp(ROW_PAD_DP), context.dp(12))
        dressSwitch(this)
        rowBack(this)
        // What it shows comes from the preferences, never from a saved screen.
        isSaveEnabled = false
        isChecked = checked
        setOnCheckedChangeListener { _, on -> onChange(on) }
    }

    fun dressSwitch(switch: Switch) {
        switch.showText = false
        switch.switchMinWidth = 0
        switch.switchPadding = switch.context.dp(16)
        switch.thumbTintList = null
        switch.trackTintList = null
        switch.toned(TonePart.EXTRA) {
            val shapes = context.shapes(it)
            thumbDrawable = shapes.switchThumb()
            trackDrawable = shapes.switchTrack()
            // A Switch does not tell new drawables that it is on, so they would show it as off.
            refreshDrawableState()
        }
    }

    fun textButton(context: Context, id: Int, text: String, danger: Boolean = false): Button =
        button(context, id, text) { it.textButton() }.apply {
            toned(TonePart.TEXT) { setTextColor(context.shapes(it).words(if (danger) it.danger else it.accent)) }
        }

    fun tonalButton(context: Context, id: Int, text: String): Button =
        button(context, id, text) { it.tonalButton() }.apply {
            toned(TonePart.TEXT) { setTextColor(context.shapes(it).words(it.onTonal)) }
            setPadding(context.dp(18), 0, context.dp(18), 0)
        }

    private fun button(context: Context, id: Int, text: String, look: (SettingsShapes) -> Drawable) = Button(context).apply {
        this.id = id
        this.text = text
        textSize = 15f
        typeface = Typeface.DEFAULT_BOLD
        isAllCaps = false
        stateListAnimator = null
        minHeight = context.dp(TARGET_DP)
        minimumHeight = context.dp(TARGET_DP)
        minWidth = context.dp(56)
        minimumWidth = context.dp(56)
        toned(TonePart.BACK) { background = look(context.shapes(it)) }
        setPadding(context.dp(12), 0, context.dp(12), 0)
    }

    /** The press mark of a row, and its fill while it is the chosen one. */
    fun rowBack(view: View) {
        view.toned(TonePart.BACK) { background = context.shapes(it).row() }
    }

    fun iconButton(context: Context, id: Int, icon: Int, label: String): ImageButton = ImageButton(context).apply {
        this.id = id
        setImageResource(icon)
        contentDescription = label
        toned(TonePart.TEXT) { imageTintList = ColorStateList.valueOf(it.text) }
        toned(TonePart.BACK) { background = context.shapes(it).textButton() }
        minimumWidth = context.dp(TARGET_DP)
        minimumHeight = context.dp(TARGET_DP)
    }

    /** A small tile of tinted glass with a picture on it. Only the categories have one. */
    fun iconCap(context: Context, icon: Int): ImageView = ImageView(context).apply {
        setImageResource(icon)
        toned(TonePart.TEXT) { imageTintList = ColorStateList.valueOf(it.onTonal) }
        toned(TonePart.BACK) { background = context.shapes(it).iconCap() }
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(context.dp(9), context.dp(9), context.dp(9), context.dp(9))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun iconCapSize(context: Context) = LinearLayout.LayoutParams(context.dp(42), context.dp(42)).apply {
        marginEnd = context.dp(14)
    }

    /** A page comes from the right, and going back from the left. With animations off in the phone it is just there. */
    fun slideIn(view: View, entering: Boolean) {
        val from = view.context.dp(SLIDE_DP).toFloat() * if (view.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1f else 1f
        view.animate().cancel()
        view.translationX = if (entering) from else -from
        view.alpha = 0f
        view.animate().translationX(0f).alpha(1f).setDuration(SLIDE_MS).withEndAction {
            view.translationX = 0f
            view.alpha = 1f
        }
    }

    fun chevron(context: Context): ImageView = ImageView(context).apply {
        setImageResource(R.drawable.settings_ic_chevron)
        toned(TonePart.TEXT) { imageTintList = ColorStateList.valueOf(it.soft) }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
}

/** Text in the softer color of the theme in use, also after the theme changes. */
private class SoftSpan(private val context: Context) : CharacterStyle() {
    override fun updateDrawState(paint: TextPaint) {
        paint.color = SettingsTone.of(context).soft
    }
}

/**
 * Children side by side, and on the next line when there is no more room. With [columns] they all
 * have the same width. Nothing is hidden off the side of the screen.
 */
internal class FlowRow(context: Context, private val columns: Int = 0, gapDp: Int = 8) : ViewGroup(context) {
    private val gap = context.dp(gapDp)

    private fun shown(): List<View> = (0 until childCount).map { getChildAt(it) }.filter { it.visibility != GONE }

    /** Puts the children on lines and answers how tall that is. [place] gets each child with its left and top. */
    private fun arrange(width: Int, place: (View, Int, Int) -> Unit): Int {
        var x = 0
        var y = 0
        var tallest = 0
        var count = 0
        for (child in shown()) {
            if (count > 0 && (x + child.measuredWidth > width || count == columns)) {
                y += tallest + gap
                x = 0
                tallest = 0
                count = 0
            }
            place(child, x, y)
            x += child.measuredWidth + gap
            tallest = maxOf(tallest, child.measuredHeight)
            count++
        }
        return y + tallest
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val spec = if (columns > 0) {
            MeasureSpec.makeMeasureSpec((width - gap * (columns - 1)) / columns, MeasureSpec.EXACTLY)
        } else {
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST)
        }
        for (child in shown()) child.measure(spec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        setMeasuredDimension(width, arrange(width) { _, _, _ -> })
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        arrange(width) { child, x, y ->
            val left = if (rtl) width - x - child.measuredWidth else x
            child.layout(left, y, left + child.measuredWidth, y + child.measuredHeight)
        }
    }
}

/** A pane of glass with rows that belong together, and a thin line between two rows. */
internal class SettingsCard(context: Context) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        SettingsGlass.pane(this)
        clipToOutline = true
        toned(TonePart.EXTRA) { dividerDrawable = context.shapes(it).divider() }
        showDividers = SHOW_DIVIDER_MIDDLE
    }

    private fun text(id: Int): String = context.getString(id)

    private fun row(view: View) {
        addView(view, SettingsKit.fullWidth())
    }

    fun switch(id: Int, name: Int, note: Int, checked: Boolean, onChange: (Boolean) -> Unit): Switch =
        SettingsKit.switchRow(context, id, text(name), if (note == 0) "" else text(note), checked, onChange).also { row(it) }

    fun slider(
        id: Int,
        name: Int,
        note: Int,
        range: IntRange,
        default: Int,
        value: Int,
        describe: (Int) -> String,
        onMove: (Int) -> Unit,
        onDone: (Int) -> Unit,
    ): SettingsSlider = SettingsSlider(
        context, id, text(name), if (note == 0) "" else text(note), range, default, value, describe, onMove, onDone,
    ).also { row(it) }

    /** One of a few, all in view under the name. The mark moves in place, so a screen reader keeps its spot. */
    fun choice(id: Int, name: Int, note: Int, labels: List<String>, chosen: Int, onChoose: (Int) -> Unit): ViewGroup {
        val group = SettingsKit.column(context)
        val said = SettingsKit.nameAndNote(context, text(name), text(note))
        val words = SettingsKit.name(context, "").apply {
            text = said
            typeface = Typeface.DEFAULT
            setLineSpacing(0f, 1.1f)
            setPadding(context.dp(SettingsKit.ROW_PAD_DP), context.dp(12), context.dp(SettingsKit.ROW_PAD_DP), 0)
        }
        group.addView(words, SettingsKit.fullWidth())
        lateinit var parts: ViewGroup
        parts = ThemeViews.chipRow(context, labels, chosen) { index ->
            ThemeViews.markChosen(parts, index)
            onChoose(index)
        }
        parts.id = id
        group.addView(parts)
        row(group)
        return parts
    }

    /** A row that opens another page. The note says how things stand now. */
    fun link(id: Int, icon: Int, name: Int, onClick: () -> Unit): SettingsLink =
        SettingsLink(context, id, icon, text(name), onClick).also { row(it) }

    /** A row to read: a name, and what there is to say about it. */
    fun text(name: Int, note: Int) {
        val pad = context.dp(SettingsKit.ROW_PAD_DP)
        row(
            SettingsKit.name(context, "").apply {
                text = SettingsKit.nameAndNote(context, text(name), text(note))
                typeface = Typeface.DEFAULT
                setLineSpacing(0f, 1.15f)
                setPadding(pad, context.dp(14), pad, context.dp(14))
            },
        )
    }

    /** One of a list where a single row is chosen. */
    fun pick(id: Int, name: String, note: String, onClick: () -> Unit): SettingsPick =
        SettingsPick(context, id, name, note, onClick).also { row(it) }

    /** A row with a name, a line on how things stand, and buttons beside it. */
    fun action(name: Int, noteId: Int, vararg buttons: Button): TextView = action(text(name), noteId, *buttons)

    fun action(name: String, noteId: Int, vararg buttons: Button): TextView {
        val line = SettingsKit.line(context).apply {
            minimumHeight = context.dp(SettingsKit.ROW_DP)
            setPadding(context.dp(SettingsKit.ROW_PAD_DP), context.dp(8), context.dp(if (buttons.isEmpty()) 16 else 6), context.dp(8))
        }
        val words = SettingsKit.column(context)
        words.addView(SettingsKit.name(context, name))
        val note = SettingsKit.note(context).apply { id = noteId }
        words.addView(note)
        line.addView(words, LayoutParams(0, WRAP_CONTENT, 1f))
        for (button in buttons) line.addView(button, LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        row(line)
        return note
    }

    /** One record: its switch, and under it how much there is and what can be done with it. */
    fun record(
        switch: Switch,
        countId: Int,
        vararg buttons: Button,
    ): TextView {
        val group = SettingsKit.column(context)
        group.addView(switch, SettingsKit.fullWidth())
        val foot = SettingsKit.line(context).apply {
            setPadding(context.dp(SettingsKit.ROW_PAD_DP), 0, context.dp(6), context.dp(6))
        }
        val count = SettingsKit.note(context).apply { id = countId }
        foot.addView(count, LayoutParams(0, WRAP_CONTENT, 1f))
        for (button in buttons) foot.addView(button, LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        group.addView(foot, SettingsKit.fullWidth())
        row(group)
        return count
    }
}

/** A row that leads to another page. */
internal class SettingsLink(context: Context, id: Int, icon: Int, val name: String, onClick: () -> Unit) : LinearLayout(context) {
    private val note = SettingsKit.note(context)
    private val now = SettingsKit.note(context).apply { toned(TonePart.TEXT) { setTextColor(it.accent) } }

    init {
        this.id = id
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = context.dp(SettingsKit.ROW_DP)
        setPadding(context.dp(SettingsKit.ROW_PAD_DP), context.dp(12), context.dp(12), context.dp(12))
        SettingsKit.rowBack(this)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
        if (icon != 0) addView(SettingsKit.iconCap(context, icon), SettingsKit.iconCapSize(context))
        val words = SettingsKit.column(context)
        words.addView(NameAndValue(context, SettingsKit.name(context, name), now), SettingsKit.fullWidth())
        words.addView(note)
        note.visibility = GONE
        now.visibility = GONE
        addView(words, LayoutParams(0, WRAP_CONTENT, 1f))
        addView(SettingsKit.chevron(context), LayoutParams(context.dp(20), context.dp(20)).apply { marginStart = context.dp(8) })
    }

    var summary: String
        get() = note.text.toString()
        set(value) {
            note.text = value
            note.visibility = if (value.isEmpty()) GONE else VISIBLE
        }

    /** How it stands now, at the end of the line with the name. */
    var value: String
        get() = now.text.toString()
        set(value) {
            now.text = value
            now.visibility = if (value.isEmpty()) GONE else VISIBLE
        }
}

/** [name], and [value] at the end of the same line. When there is no room for both, the value goes under the name. */
internal class NameAndValue(context: Context, private val name: TextView, private val value: TextView) : ViewGroup(context) {
    private val gap = context.dp(12)

    init {
        addView(name)
        addView(value)
    }

    private fun beside(width: Int): Boolean = name.measuredWidth + gap + value.measuredWidth <= width

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val across = MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST)
        val down = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        name.measure(across, down)
        if (value.visibility == GONE) return setMeasuredDimension(width, name.measuredHeight)
        value.measure(across, down)
        val height = if (beside(width)) maxOf(name.measuredHeight, valueTop() + value.measuredHeight) else name.measuredHeight + value.measuredHeight
        setMeasuredDimension(width, height)
    }

    /** The two stand on one line of writing, though the value is smaller. */
    private fun valueTop(): Int = (name.baseline - value.baseline).coerceAtLeast(0)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        fun put(view: View, atEnd: Boolean, top: Int) {
            val left = if (atEnd != rtl) width - view.measuredWidth else 0
            view.layout(left, top, left + view.measuredWidth, top + view.measuredHeight)
        }
        put(name, atEnd = false, top = 0)
        if (value.visibility == GONE) return
        if (beside(width)) put(value, atEnd = true, top = valueTop()) else put(value, atEnd = false, top = name.measuredHeight)
    }
}

/** A row with a check mark while it is the chosen one. A screen reader says it as a radio button. */
internal class SettingsPick(context: Context, id: Int, name: String, note: String, onClick: () -> Unit) : LinearLayout(context) {
    private val under = SettingsKit.note(context, note)
    private val check = ImageView(context).apply {
        setImageResource(R.drawable.settings_ic_check)
        toned(TonePart.TEXT) { imageTintList = ColorStateList.valueOf(it.accent) }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    init {
        this.id = id
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = context.dp(SettingsKit.ROW_DP)
        setPadding(context.dp(SettingsKit.ROW_PAD_DP), context.dp(12), context.dp(SettingsKit.ROW_PAD_DP), context.dp(12))
        SettingsKit.rowBack(this)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
        val words = SettingsKit.column(context)
        words.addView(SettingsKit.name(context, name))
        words.addView(under)
        addView(words, LayoutParams(0, WRAP_CONTENT, 1f))
        addView(check, LayoutParams(context.dp(24), context.dp(24)).apply { marginStart = context.dp(8) })
        showNote(true)
    }

    var chosen: Boolean = false
        set(value) {
            field = value
            check.visibility = if (value) VISIBLE else INVISIBLE
        }

    /** Hidden when there is nothing to say. */
    fun showNote(on: Boolean) {
        under.visibility = if (on && under.text.isNotEmpty()) VISIBLE else GONE
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.RadioButton"
        info.isCheckable = true
        @Suppress("DEPRECATION")
        info.isChecked = chosen
    }
}

/** A name, its value on the right, and the slider under both. */
internal class SettingsSlider(
    context: Context,
    id: Int,
    name: String,
    note: String,
    range: IntRange,
    default: Int?,
    value: Int,
    private val describe: (Int) -> String,
    onMove: (Int) -> Unit,
    onDone: (Int) -> Unit,
    onStart: () -> Unit = {},
) : LinearLayout(context) {
    private val shown = SettingsKit.name(context, "").apply {
        textSize = 16f
        typeface = Typeface.DEFAULT_BOLD
        toned(TonePart.TEXT) { setTextColor(it.accent) }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    val seek = SettingsSeekBar(context, default)

    var value: Int
        get() = seek.progress
        set(value) {
            seek.progress = value
            tell(value)
        }

    init {
        orientation = VERTICAL
        setPadding(0, context.dp(14), 0, context.dp(if (note.isEmpty()) 4 else 12))
        val top = SettingsKit.line(context).apply {
            setPadding(context.dp(SettingsKit.ROW_PAD_DP), 0, context.dp(SettingsKit.ROW_PAD_DP), 0)
        }
        top.addView(
            SettingsKit.name(context, name).apply { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO },
            LayoutParams(0, WRAP_CONTENT, 1f),
        )
        top.addView(shown)
        addView(top, SettingsKit.fullWidth())
        seek.id = id
        seek.contentDescription = name
        seek.min = range.first
        seek.max = range.last
        addView(seek, SettingsKit.fullWidth())
        if (note.isNotEmpty()) {
            addView(
                SettingsKit.note(context, note).apply {
                    setPadding(context.dp(SettingsKit.ROW_PAD_DP), 0, context.dp(SettingsKit.ROW_PAD_DP), 0)
                },
                SettingsKit.fullWidth(),
            )
        }
        this.value = value
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            private var touching = false

            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                tell(progress)
                if (!fromUser) return
                // A key press or a screen reader moves it without a touch, so that move is a whole step.
                if (!touching) onStart()
                onMove(progress)
                if (!touching) onDone(progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) {
                touching = true
                onStart()
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                touching = false
                onDone(seekBar.progress)
            }
        })
    }

    private fun tell(value: Int) {
        shown.text = describe(value)
        if (Build.VERSION.SDK_INT >= 30) seek.stateDescription = describe(value)
    }
}

/** A thick track with a round handle. A small mark under the track shows the [default]. */
internal class SettingsSeekBar(context: Context, private val default: Int?) : SeekBar(context) {
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    init {
        progressTintList = null
        thumbTintList = null
        toned(TonePart.EXTRA) {
            val at = progress
            val shapes = context.shapes(it)
            progressDrawable = shapes.seekTrack()
            thumb = shapes.seekThumb()
            mark.color = it.soft
            // A new track starts empty until the value moves.
            progressDrawable.level = if (max > min) 10000 * (at - min) / (max - min) else 0
        }
        splitTrack = false
        minimumHeight = context.dp(SettingsKit.TARGET_DP)
        setPadding(context.dp(SettingsKit.ROW_PAD_DP), 0, context.dp(SettingsKit.ROW_PAD_DP), 0)
        background = null
        isSaveEnabled = false
    }

    override fun onDraw(canvas: Canvas) {
        val at = default
        if (at != null && max > min) {
            val span = (width - paddingLeft - paddingRight).toFloat()
            var share = (at - min).toFloat() / (max - min)
            if (layoutDirection == LAYOUT_DIRECTION_RTL) share = 1f - share
            val x = paddingLeft + span * share
            val unit = context.dp(1).toFloat()
            val top = height / 2f + unit * 9f
            box.set(x - unit * 1.5f, top, x + unit * 1.5f, top + unit * 8f)
            canvas.drawRoundRect(box, unit * 1.5f, unit * 1.5f, mark)
        }
        super.onDraw(canvas)
    }
}

/**
 * One page: a header that stays, and rows that scroll under it. In landscape the page is two
 * columns, with [aside] on the left.
 */
internal class SettingsPageView(context: Context, id: Int, title: String?, onBack: (() -> Unit)?) : LinearLayout(context) {
    val scroll = ScrollView(context)
    val list: LinearLayout = SettingsKit.column(context)
    val header: LinearLayout = SettingsKit.line(context)
    private val body = LinearLayout(context)
    private val landscape = SettingsKit.isLandscape(context)
    private var titleView: TextView? = null
    private val askView = SettingsKit.note(context).apply { visibility = GONE }

    /** The question this page answers, under the title. */
    var asks: String
        get() = askView.text.toString()
        set(value) {
            askView.text = value
            askView.visibility = if (value.isEmpty()) GONE else VISIBLE
        }

    var title: String
        get() = titleView?.text?.toString().orEmpty()
        set(value) {
            titleView?.text = value
        }

    init {
        this.id = id
        orientation = VERTICAL
        if (title != null) {
            header.minimumHeight = context.dp(if (landscape) 52 else 60)
            header.setPadding(context.dp(if (onBack == null) 22 else 8), context.dp(4), context.dp(SettingsKit.EDGE_DP), context.dp(4))
            if (onBack != null) {
                val back = SettingsKit.iconButton(context, R.id.page_back, R.drawable.settings_ic_back, context.getString(R.string.settings_back))
                back.setOnClickListener { onBack() }
                header.addView(back, LayoutParams(context.dp(SettingsKit.TARGET_DP), context.dp(SettingsKit.TARGET_DP)))
            }
            val name = SettingsKit.title(context, title, 20f)
            name.setPadding(context.dp(if (onBack == null) 0 else 6), 0, 0, 0)
            askView.setPadding(name.paddingLeft, 0, 0, 0)
            titleView = name
            val words = SettingsKit.column(context)
            words.addView(name, SettingsKit.fullWidth())
            words.addView(askView, SettingsKit.fullWidth())
            header.addView(words, LayoutParams(0, WRAP_CONTENT, 1f))
            addView(header, SettingsKit.fullWidth())
        }
        val edge = context.dp(SettingsKit.EDGE_DP)
        list.setPadding(edge, context.dp(4), edge, context.dp(32))
        scroll.addView(list, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        scroll.clipToPadding = false
        body.orientation = if (landscape) HORIZONTAL else VERTICAL
        body.addView(scroll, if (landscape) LayoutParams(0, MATCH_PARENT, 1f) else LayoutParams(MATCH_PARENT, 0, 1f))
        addView(body, LayoutParams(MATCH_PARENT, 0, 1f))
    }

    /** Stays above the rows in portrait, and is the left column in landscape. */
    fun aside(view: View, scrolls: Boolean = false) {
        val edge = context.dp(SettingsKit.EDGE_DP)
        if (!landscape) {
            body.addView(view, 0, SettingsKit.fullWidth().apply { setMargins(edge, 0, edge, context.dp(10)) })
            return
        }
        if (!scrolls) {
            body.addView(view, 0, LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(edge, context.dp(4), 0, 0) })
            return
        }
        val left = ScrollView(context)
        val holder = FrameLayout(context).apply {
            setPadding(edge, context.dp(4), 0, context.dp(32))
            addView(view, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        left.addView(holder, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        body.addView(left, 0, LayoutParams(0, MATCH_PARENT, 1f))
    }

    /** [view] takes the whole page under the header and does its own scrolling. */
    fun fill(view: View) {
        body.removeAllViews()
        body.addView(view, LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    /** A group of cards under a small heading. No [name] leaves the heading out. */
    fun section(name: Int, build: SettingsSection.() -> Unit) {
        val first = list.childCount == 0
        val section = SettingsSection(context, name)
        section.build()
        list.addView(section, SettingsKit.fullWidth().apply { topMargin = context.dp(if (first) 2 else SettingsKit.SECTION_GAP_DP) })
    }

    /** Puts a screen reader on the title, for a page whose content changed under it. */
    fun readTitle() {
        titleView?.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
    }

    /** At once, with no scrolling to watch. Again after the layout, which can put an old place back. */
    fun startAtTop() {
        scroll.scrollTo(0, 0)
        scroll.post { scroll.scrollTo(0, 0) }
    }
}

internal class SettingsSection(context: Context, name: String) : LinearLayout(context) {
    /** Without a name for 0. */
    constructor(context: Context, name: Int) : this(context, if (name == 0) "" else context.getString(name))

    init {
        orientation = VERTICAL
        if (name.isNotEmpty()) {
            addView(
                SettingsKit.note(context, name).apply {
                    typeface = Typeface.DEFAULT_BOLD
                    SettingsKit.markHeading(this)
                    setPadding(context.dp(SettingsKit.ROW_PAD_DP), 0, context.dp(SettingsKit.ROW_PAD_DP), context.dp(8))
                },
                SettingsKit.fullWidth(),
            )
        }
    }

    private var cards = 0

    fun card(build: SettingsCard.() -> Unit): SettingsCard {
        val card = SettingsCard(context)
        card.build()
        addView(card, SettingsKit.fullWidth().apply { topMargin = if (cards == 0) 0 else context.dp(SettingsKit.CARD_GAP_DP) })
        cards++
        return card
    }

    fun note(text: Int): TextView = SettingsKit.note(context, context.getString(text)).also {
        it.setPadding(context.dp(SettingsKit.ROW_PAD_DP), context.dp(8), context.dp(SettingsKit.ROW_PAD_DP), 0)
        addView(it, SettingsKit.fullWidth())
    }
}
