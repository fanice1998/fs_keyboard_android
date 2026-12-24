package com.fskeyboard.ime.emoji

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.fskeyboard.ime.ui.dp

/** What the emoji search found, in one row as high as the candidates it takes turns with. */
internal class EmojiRowView(context: Context) : HorizontalScrollView(context) {
    var onPick: (String) -> Unit = {}

    private val row = LinearLayout(context)
    private val cells = ArrayList<TextView>()
    private var shown: List<String> = emptyList()

    init {
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        // The same space at both ends as the candidates have.
        setPadding(dp(4), 0, dp(4), 0)
        clipToPadding = false
        row.gravity = Gravity.CENTER_VERTICAL
        addView(row, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
    }

    fun show(emoji: List<String>, fill: Int) {
        setBackgroundColor(fill)
        if (emoji == shown) return
        shown = emoji
        emoji.forEachIndexed { index, item ->
            val cell = cells.getOrNull(index) ?: newCell()
            cell.text = item
            cell.visibility = VISIBLE
        }
        for (index in emoji.size until cells.size) cells[index].visibility = GONE
        scrollTo(0, 0)
    }

    private fun newCell(): TextView = TextView(context).apply {
        gravity = Gravity.CENTER
        includeFontPadding = false
        maxLines = 1
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, EMOJI_DP)
        // The theme decides what is heard.
        isSoundEffectsEnabled = false
        val index = cells.size
        setOnClickListener { shown.getOrNull(index)?.let(onPick) }
        cells += this
        row.addView(this, LinearLayout.LayoutParams(cellWidth(width = this@EmojiRowView.width), LayoutParams.MATCH_PARENT))
    }

    /** Eight fill the row. */
    private fun cellWidth(width: Int): Int = ((width - paddingLeft - paddingRight) / VISIBLE_CELLS).coerceAtLeast(dp(MIN_CELL_DP))

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == oldw) return
        val cell = cellWidth(w)
        cells.forEach { it.layoutParams.width = cell }
        post { row.requestLayout() }
    }

    private companion object {
        const val VISIBLE_CELLS = 8
        const val MIN_CELL_DP = 40
        const val EMOJI_DP = 27f
    }
}
