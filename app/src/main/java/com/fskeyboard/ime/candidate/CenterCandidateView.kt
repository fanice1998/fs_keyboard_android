package com.fskeyboard.ime.candidate

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.fskeyboard.ime.ui.CandidateChrome
import com.fskeyboard.ime.ui.PanelColors
import com.fskeyboard.ime.ui.PanelLook
import com.fskeyboard.ime.ui.ThemedPanel
import com.fskeyboard.ime.ui.CandidateRules
import com.fskeyboard.ime.ui.dp

/**
 * Landscape: the composition and the candidates in the blank between the two key
 * groups. A 28 dp line on top shows the reading, or the status message when there
 * is one. Below it the candidates sit two to a row in a scrolling grid. The
 * background is transparent, so an empty view shows the keyboard behind it.
 */
internal class CenterCandidateView(context: Context) : LinearLayout(context), ThemedPanel {
    var onCandidate: (Candidate) -> Unit = {}
    var onCandidateHold: (View, Candidate) -> Unit = { _, _ -> }

    /** Long-press on the clipboard candidate. The service clears the clipboard after the prompt. */
    var onClearClipboard: () -> Unit = {}

    private val line = ReadingLine(context)
    private val scroll = ScrollView(context)
    private val grid = CandidateGrid(
        context,
        columns = COLUMNS,
        gapDp = GAP_DP,
        cellHeightDp = CELL_HEIGHT_DP,
        wideTakesRow = true,
    )
    private val chips = ArrayList<TextView>()
    private val clipboardPrompt = ClipboardPrompt(this) { onClearClipboard() }
    private var shown: List<Candidate> = emptyList()
    private var shownSyllables = 0
    private var shownChrome: CandidateChrome? = null

    /** The reading's card has the colors of the bubble that shows it in portrait. */
    override fun applyLook(look: PanelLook) {
        line.colors = look.colors
    }

    init {
        orientation = VERTICAL
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(line, LayoutParams(LayoutParams.MATCH_PARENT, dp(LINE_HEIGHT_DP)))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    /** Candidates currently bound to a visible cell, for tests and accessibility. */
    internal val visibleChips: List<TextView>
        get() = chips.filter { it.visibility == VISIBLE }

    fun render(
        state: CandidateUiState,
        reading: String,
        hint: String,
        chrome: CandidateChrome,
    ) {
        line.set(reading, hint, state.message, chrome)
        val candidates = state.candidates
        val listChanged = shown != candidates || shownSyllables != state.openSyllables
        if (!listChanged && shownChrome == chrome) return
        shown = candidates
        shownSyllables = state.openSyllables
        shownChrome = chrome
        grid.setCellHeightDp(CandidateRules.cellDp(chrome.look))
        val accent = accentIndex(candidates, state.openSyllables)
        candidates.forEachIndexed { index, candidate ->
            val view = chips.getOrNull(index) ?: CandidateChips.create(this).also {
                chips += it
                grid.addView(it)
            }
            CandidateChips.bind(
                view,
                candidate,
                emphasized = index == accent,
                chrome,
                onCandidate,
                onLongClick = { chosen -> onCandidateHold(view, chosen) },
            )
            if (candidate.source == CandidateSource.CLIPBOARD) {
                view.isLongClickable = true
                view.setOnLongClickListener {
                    clipboardPrompt.show()
                    true
                }
            }
            view.visibility = VISIBLE
        }
        for (index in candidates.size until chips.size) {
            chips[index].visibility = GONE
        }
        if (candidates.none { it.source == CandidateSource.CLIPBOARD }) clipboardPrompt.dismiss()
        if (listChanged) scroll.scrollTo(0, 0)
    }

    override fun onDetachedFromWindow() {
        clipboardPrompt.dismiss()
        super.onDetachedFromWindow()
    }

    /** The reading in the same card as the bubble above the bar, or a plain status message. */
    private class ReadingLine(context: Context) : View(context) {
        private var reading = ""
        private var hint = ""
        private var message = ""
        private var messageColor = 0
        var colors: PanelColors = PanelColors.stock(false)
            set(value) {
                if (field == value) return
                field = value
                invalidate()
            }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        private val card = RectF()

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        fun set(reading: String, hint: String, message: String, chrome: CandidateChrome) {
            if (this.reading == reading && this.hint == hint &&
                this.message == message && messageColor == chrome.hint
            ) {
                return
            }
            this.reading = reading
            this.hint = hint
            this.message = message
            messageColor = chrome.hint
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            if (width == 0 || height == 0) return
            val size = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, 16f, resources.displayMetrics,
            )
            paint.textSize = size
            val baseline = height / 2f - (paint.ascent() + paint.descent()) / 2f
            if (message.isNotEmpty()) {
                paint.color = messageColor
                val shown = TextUtils.ellipsize(message, paint, width.toFloat(), TextUtils.TruncateAt.END)
                canvas.drawText(shown, 0, shown.length, (width - paint.measureText(shown, 0, shown.length)) / 2f, baseline, paint)
                return
            }
            if (reading.isEmpty()) return
            val padX = dp(10).toFloat()
            val label = CompositionPreview.measuredLabel(reading, hint)
            val cardWidth = (paint.measureText(label) + padX * 2).coerceAtMost(width.toFloat())
            val left = (width - cardWidth) / 2f
            card.set(left, dp(2).toFloat(), left + cardWidth, height - dp(2).toFloat())
            fill.color = colors.bubbleFill
            val corner = dp(8).toFloat()
            canvas.drawRoundRect(card, corner, corner, fill)
            val available = (cardWidth - padX * 2).coerceAtLeast(0f)
            paint.color = colors.bubbleText
            val head = TextUtils.ellipsize(reading, paint, available, TextUtils.TruncateAt.END)
            canvas.drawText(head, 0, head.length, left + padX, baseline, paint)
            if (hint.isNotEmpty() && head.length == reading.length) {
                val used = paint.measureText(reading)
                paint.color = colors.bubbleHint
                val tail = TextUtils.ellipsize(
                    hint, paint, (available - used).coerceAtLeast(0f), TextUtils.TruncateAt.END,
                )
                canvas.drawText(tail, 0, tail.length, left + padX + used, baseline, paint)
            }
        }
    }

    companion object {
        const val COLUMNS = 2
        const val LINE_HEIGHT_DP = 28
        const val CELL_HEIGHT_DP = 42
        const val GAP_DP = 6
    }
}
