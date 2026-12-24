package com.fskeyboard.ime.candidate

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import com.fskeyboard.ime.ui.CandidateChrome
import com.fskeyboard.ime.ui.CandidateRules
import com.fskeyboard.ime.ui.dp

/**
 * Every candidate, in equal cells, scrolled inside the keyboard.
 * The stage gives this view the keyboard's exact height, so the list scrolls
 * instead of making the window taller.
 */
internal class CandidatePanelView(context: Context) : ScrollView(context) {
    var onCandidate: (Candidate) -> Unit = {}
    var onCandidateHold: (View, Candidate) -> Unit = { _, _ -> }

    private val grid = CandidateGrid(context)
    private val chips = ArrayList<TextView>()
    private var shown: List<Candidate> = emptyList()
    private var shownSyllables = 0
    private var shownChrome: CandidateChrome? = null

    init {
        isClickable = true
        isVerticalScrollBarEnabled = true
        isFillViewport = false
        grid.setPadding(dp(8), dp(8), dp(8), dp(8))
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun render(candidates: List<Candidate>, syllables: Int = 0, chrome: CandidateChrome) {
        // Same fill as the collapsed bar, so the two read as one. 0 lets the background show.
        setBackgroundColor(chrome.barFill)
        val listChanged = shown != candidates || shownSyllables != syllables
        if (!listChanged && shownChrome == chrome) return
        shown = candidates
        shownSyllables = syllables
        shownChrome = chrome
        grid.setCellHeightDp(CandidateRules.cellDp(chrome.look))
        val accent = accentIndex(candidates, syllables)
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
            view.visibility = VISIBLE
        }
        for (index in candidates.size until chips.size) {
            chips[index].visibility = GONE
        }
        if (listChanged) scrollTo(0, 0)
    }
}

/**
 * Equal cells, six across. A word wider than one cell takes the width
 * it needs and the row holds fewer of them. The glyph size stays put.
 */
internal class CandidateGrid(
    context: Context,
    private val columns: Int = candidateColumns(),
    gapDp: Int = 8,
    cellHeightDp: Int = 44,
    /** A word wider than one cell takes the whole row instead of just the width it needs. */
    private val wideTakesRow: Boolean = false,
) : ViewGroup(context) {
    private val gap = dp(gapDp)
    private var cellHeight = dp(cellHeightDp)

    /** A larger text asks for taller cells. The layout is asked again only when the height changed. */
    fun setCellHeightDp(value: Int) {
        val px = dp(value)
        if (px == cellHeight) return
        cellHeight = px
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val inner = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        val widths = measureCells(inner)
        val rows = rowCount(widths, inner)
        val content = if (rows == 0) 0 else rows * cellHeight + (rows - 1) * gap
        val height = content + paddingTop + paddingBottom
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val inner = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        val widths = measureCells(inner)
        var x = 0
        var y = 0
        var open = false
        var index = 0
        for (childIndex in 0 until childCount) {
            val child = getChildAt(childIndex)
            if (child.visibility == GONE) continue
            val wanted = widths[index]
            index += 1
            if (open && x + wanted > inner) {
                x = 0
                y += cellHeight + gap
                open = false
            }
            val left = paddingLeft + x
            val top = paddingTop + y
            child.layout(left, top, left + wanted, top + cellHeight)
            x += wanted + gap
            open = true
        }
    }

    private fun measureCells(inner: Int): List<Int> {
        if (inner <= 0) return emptyList()
        val cols = columns
        val cell = ((inner - gap * (cols - 1)) / cols).coerceAtLeast(1)
        val widths = ArrayList<Int>()
        val heightSpec = MeasureSpec.makeMeasureSpec(cellHeight, MeasureSpec.EXACTLY)
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child.visibility == GONE) continue
            child.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), heightSpec)
            val wanted = if (wideTakesRow && child.measuredWidth > cell) {
                inner
            } else {
                maxOf(cell, child.measuredWidth).coerceAtMost(inner)
            }
            child.measure(MeasureSpec.makeMeasureSpec(wanted, MeasureSpec.EXACTLY), heightSpec)
            widths += wanted
        }
        return widths
    }

    private fun rowCount(widths: List<Int>, inner: Int): Int {
        if (widths.isEmpty() || inner <= 0) return 0
        var rows = 0
        var x = 0
        var open = false
        for (wanted in widths) {
            if (open && x + wanted > inner) {
                x = 0
                open = false
            }
            if (!open) rows += 1
            x += wanted + gap
            open = true
        }
        return rows
    }
}
