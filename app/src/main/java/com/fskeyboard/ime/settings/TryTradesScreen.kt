package com.fskeyboard.ime.settings

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.feixue.Feixue
import com.fskeyboard.ime.trade.Trade
import com.fskeyboard.ime.trade.TradeHints
import com.fskeyboard.ime.trade.TradesInUse
import com.fskeyboard.ime.trade.TryOut
import com.fskeyboard.ime.ui.dp

/** Whether the keyboard that opens now is this one. */
internal fun feixueIsOn(context: Context): Boolean = try {
    Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith(context.packageName + "/") == true
} catch (_: SecurityException) {
    false
}

/**
 * Lets the user feel what the trades change instead of reading about it: a field with the keyboard under it, a few
 * words to try, and a button for each trade. Turning one on moves the words on the keyboard at once.
 */
internal class TryTradesScreen(activity: Activity, prefs: KeyboardPreferences, onBack: () -> Unit) : SettingsScreen(activity, prefs) {
    override val view = SettingsPageView(activity, R.id.page_try_trades, s(R.string.trades_try_title), onBack)

    private var hints: TradeHints? = null
    private val toggles = LinkedHashMap<Trade, TradeToggle>()
    private var reading: List<SyllableReading> = emptyList()
    private var first: String? = null

    /** Settled with the button on top. The page then says what is on. */
    private var done = false

    private val field: EditText = EditText(activity).apply {
        id = R.id.trades_try_field
        ThemeViews.dressBox(this)
        textSize = 20f
        hint = s(R.string.trades_try_hint)
        toned(TonePart.TEXT) {
            setTextColor(it.text)
            setHintTextColor(it.soft)
        }
        minimumHeight = activity.dp(60)
        setPadding(paddingLeft, paddingTop, activity.dp(SettingsKit.TARGET_DP), paddingBottom)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        maxLines = 2
        isSaveEnabled = false
        onChange { clear.visibility = if (it.isEmpty()) View.INVISIBLE else View.VISIBLE }
    }
    private val clear: ImageButton = SettingsKit.iconButton(activity, R.id.trades_try_clear, R.drawable.settings_ic_close, s(R.string.trades_try_clear)).apply {
        visibility = View.INVISIBLE
        setOnClickListener { field.setText("") }
    }
    private val said = SettingsKit.name(activity, "").apply {
        id = R.id.trades_try_said
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        if (SettingsKit.isLandscape(activity)) setPadding(activity.dp(8), activity.dp(8), 0, activity.dp(6)) else setPadding(activity.dp(4), 0, activity.dp(4), activity.dp(10))
    }
    private val settle = SettingsKit.tonalButton(activity, R.id.trades_try_done, "").apply { setOnClickListener { finish() } }
    private val trying: View
    private val finished: View
    private val finishedName = SettingsKit.title(activity, "", 22f).apply { gravity = Gravity.CENTER }

    init {
        view.asks = s(R.string.trades_try_asks)
        view.header.addView(settle, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = activity.dp(8) })
        trying = trying()
        finished = finished()
        view.fill(FrameLayout(activity).apply {
            addView(trying, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(finished, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
        })
        show()
    }

    private fun trying(): View {
        val column = SettingsKit.column(activity)
        val box = FrameLayout(activity)
        box.addView(field, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        box.addView(clear, FrameLayout.LayoutParams(activity.dp(SettingsKit.TARGET_DP), activity.dp(SettingsKit.TARGET_DP), Gravity.END or Gravity.CENTER_VERTICAL))
        column.addView(box, SettingsKit.fullWidth())
        val examples = FlowRow(activity)
        for (example in s(R.string.trades_try_examples).split(' ')) {
            examples.addView(ThemeViews.chip(activity, example.substringBefore('='), selected = false) { play(example.substringAfter('=')) })
        }
        column.addView(examples, SettingsKit.fullWidth().apply { topMargin = activity.dp(12) })
        val landscape = SettingsKit.isLandscape(activity)
        val card = SettingsCard(activity).apply {
            showDividers = LinearLayout.SHOW_DIVIDER_NONE
            val pad = activity.dp(if (landscape) 6 else 12)
            setPadding(pad, pad, pad, pad)
        }
        card.addView(said, SettingsKit.fullWidth())
        val rows = SettingsKit.column(activity)
        val gap = activity.dp(6)
        // On its side the phone shows only one row above the keyboard.
        val oneRow = landscape && activity.resources.configuration.screenWidthDp >= WIDE_DP
        val inARow = if (oneRow) Trade.entries.size else IN_A_ROW
        for (trades in Trade.entries.chunked(inARow)) {
            val row = LinearLayout(activity)
            for (at in 0 until inARow) {
                val trade = trades.getOrNull(at)
                val button = if (trade == null) View(activity) else TradeToggle(activity, trade, low = landscape).apply { setOnClickListener { turn(trade) } }
                if (trade != null) toggles[trade] = button as TradeToggle
                row.addView(button, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { setMargins(gap / 2, gap / 2, gap / 2, gap / 2) })
            }
            rows.addView(row, SettingsKit.fullWidth())
        }
        // Next to the keyboard in portrait. In landscape only the top of the card is sure to be in view.
        card.addView(rows, if (landscape) 0 else 1, SettingsKit.fullWidth())
        val edge = activity.dp(SettingsKit.EDGE_DP)
        val all: LinearLayout
        if (landscape) {
            // The keyboard leaves little height there, so the buttons stand beside the field.
            all = LinearLayout(activity)
            all.addView(column, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            all.addView(card, LinearLayout.LayoutParams(0, WRAP_CONTENT, if (oneRow) 1.8f else 1f).apply { marginStart = edge })
        } else {
            all = column
            // What is left of the page stays empty, so the buttons are next to the words they move.
            all.addView(View(activity), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = activity.dp(12) })
            all.addView(card, SettingsKit.fullWidth())
        }
        all.setPadding(edge, activity.dp(6), edge, activity.dp(10))
        return ScrollView(activity).apply {
            isFillViewport = true
            addView(all, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    private fun finished(): View = SettingsKit.column(activity).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        val edge = activity.dp(32)
        setPadding(edge, edge, edge, edge)
        val mark = SettingsKit.iconCap(activity, R.drawable.settings_ic_check).apply { setPadding(activity.dp(18), activity.dp(18), activity.dp(18), activity.dp(18)) }
        addView(mark, LinearLayout.LayoutParams(activity.dp(76), activity.dp(76)))
        addView(finishedName, SettingsKit.fullWidth().apply { topMargin = activity.dp(16) })
        addView(SettingsKit.note(activity, s(R.string.trades_done_note)).apply { gravity = Gravity.CENTER }, SettingsKit.fullWidth().apply { topMargin = activity.dp(6) })
        addView(
            SettingsKit.textButton(activity, R.id.trades_try_again, s(R.string.trades_try_again)).apply {
                setOnClickListener {
                    done = false
                    field.setText("")
                    show()
                    startTyping()
                }
            },
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = activity.dp(12) },
        )
    }

    override fun onShown() {
        done = false
        TryOut.page = TryOut.Page { open, word ->
            val moved = open != reading
            reading = open
            first = word
            say()
            // A row that comes later for the same reading, or after a trade was turned on, asks nothing new.
            if (moved) hint()
        }
        reading = emptyList()
        show()
        startTyping()
    }

    override fun onResumed() = show()

    override fun onHidden() {
        TryOut.page = null
        dropHints()
        hideKeyboard(field)
        field.clearFocus()
    }

    override fun release() {
        TryOut.page = null
        dropHints()
    }

    /** It holds a decoder of its own, so it is there only while the page is. */
    private fun dropHints() {
        hints?.close()
        hints = null
        toggles.values.forEach { it.moves = false }
    }

    private fun hints(): TradeHints = hints ?: run {
        val app = activity.applicationContext
        val main = Handler(Looper.getMainLooper())
        TradeHints(Feixue.data(app), { TradesInUse(app).list(it) }, { TradesInUse(app).own() }, { main.post(it) }).also { hints = it }
    }

    private fun startTyping() {
        field.requestFocus()
        field.post {
            (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showSoftInput(field, 0)
        }
    }

    private fun play(glyphs: String) {
        field.setText("")
        val keyboard = TryOut.keyboard
        if (keyboard == null) startTyping() else keyboard.play(glyphs)
    }

    private fun turn(trade: Trade) {
        prefs.setTrade(trade, trade !in prefs.trades())
        // The keyboard hears of it by itself and shows its row again.
        show()
        hint()
    }

    private fun finish() {
        done = true
        hideKeyboard(field)
        show()
    }

    private fun show() {
        val on = prefs.trades()
        for ((trade, toggle) in toggles) toggle.on = trade in on
        settle.text = if (on.isEmpty()) s(R.string.trades_try_none) else activity.resources.getQuantityString(R.plurals.trades_try_use, on.size, on.size)
        settle.visibility = if (done) View.GONE else View.VISIBLE
        trying.visibility = if (done) View.GONE else View.VISIBLE
        finished.visibility = if (done) View.VISIBLE else View.GONE
        view.asks = if (done) "" else s(R.string.trades_try_asks)
        finishedName.text = if (on.isEmpty()) s(R.string.trades_done_none) else s(R.string.trades_done, tradeNames(activity, on))
        say()
    }

    /** What the row on the keyboard starts with, or else what is on. */
    private fun say() {
        val on = prefs.trades()
        val word = first
        said.text = when {
            !feixueIsOn(activity) -> s(R.string.trades_try_other_keyboard)
            reading.isNotEmpty() && word != null -> s(R.string.trades_try_first, word)
            on.isEmpty() -> s(R.string.trades_none_on)
            else -> s(R.string.trades_on, tradeNames(activity, on))
        }
    }

    /** A dot on each trade that would put another word first. */
    private fun hint() {
        toggles.values.forEach { it.moves = false }
        if (reading.isEmpty()) {
            hints?.forget()
            return
        }
        hints().ask(reading, prefs.trades()) { trade -> toggles.getValue(trade).moves = true }
    }
}

/** Two characters fit a fifth of a phone's width, and two rows leave room for the field above the keyboard. */
private const val IN_A_ROW = 5
private const val WIDE_DP = 740

/** A trade to turn on and off. While it is off, a dot can say that it would change the first word. A [low] one has no picture. */
internal class TradeToggle(context: Context, trade: Trade, low: Boolean = false) : LinearLayout(context) {
    private val name = context.getString(trade.title)
    private val picture = ImageView(context).apply { setImageResource(trade.icon) }
    private val words = WordFitTextView(context).apply {
        setText(trade.short)
        textSize = 15f
        gravity = Gravity.CENTER
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private var size = 1f
    private val pulse = ValueAnimator.ofFloat(1f, 1.45f).apply {
        duration = 700
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener {
            size = it.animatedValue as Float
            invalidate()
        }
    }

    var on = false
        set(value) {
            field = value
            isSelected = value
            dress()
            describe()
            pulse()
        }

    /** Turning it on would change the first word. */
    var moves = false
        set(value) {
            if (field == value) return
            field = value
            describe()
            pulse()
        }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        minimumHeight = context.dp(if (low) SettingsKit.TARGET_DP else 64)
        setPadding(context.dp(4), context.dp(if (low) 4 else 8), context.dp(4), context.dp(if (low) 4 else 8))
        isClickable = true
        isFocusable = true
        setWillNotDraw(false)
        if (!low) addView(picture, LayoutParams(context.dp(24), context.dp(24)))
        addView(words, SettingsKit.fullWidth().apply { topMargin = if (low) 0 else context.dp(4) })
        toned(TonePart.EXTRA) { dot.color = it.accent }
        on = false
    }

    private fun dress() {
        toned(TonePart.BACK) {
            val shapes = context.shapes(it)
            background = if (on) shapes.round(it.accent, 16) else shapes.round(it.fill, 16)
        }
        words.toned(TonePart.TEXT) { setTextColor(if (on) it.onAccent else it.text) }
        words.typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        picture.toned(TonePart.TEXT) { imageTintList = android.content.res.ColorStateList.valueOf(if (on) it.onAccent else it.soft) }
    }

    private fun describe() {
        contentDescription = if (moves && !on) context.getString(R.string.trades_try_moves, name) else name
    }

    private fun pulse() {
        val wanted = moves && !on && isAttachedToWindow && ValueAnimator.areAnimatorsEnabled()
        if (wanted && !pulse.isStarted) pulse.start()
        if (!wanted) {
            pulse.cancel()
            size = 1f
        }
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        pulse()
    }

    override fun onDetachedFromWindow() {
        pulse.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!moves || on) return
        val inset = context.dp(12).toFloat()
        canvas.drawCircle(if (layoutDirection == LAYOUT_DIRECTION_RTL) inset else width - inset, inset, context.dp(4) * size, dot)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.ToggleButton"
        info.isCheckable = true
        @Suppress("DEPRECATION")
        info.isChecked = on
    }
}
