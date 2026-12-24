package com.fskeyboard.ime.settings

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.ui.dp

/**
 * Holds a keyboard inside a page that scrolls. The keyboard claims every touch, which it must do
 * while typing, but here that would leave the page stuck under the finger. A tap still reaches the
 * keyboard; a drag scrolls the page.
 */
internal class ScrollThroughLayout(context: Context) : LinearLayout(context) {
    init {
        orientation = VERTICAL
    }

    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) = Unit
}

/**
 * A row that scrolls sideways. The theme editor builds its rows again after every change, so a row
 * starts where the one before it was ([startX]), or else where its chosen chip can be seen.
 */
internal class ChipScroller(context: Context, val key: String) : HorizontalScrollView(context) {
    var startX: Int? = null
    private var placed = false

    init {
        isHorizontalScrollBarEnabled = false
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (placed || width == 0) return
        placed = true
        scrollTo(startX ?: chosenX(), 0)
    }

    private fun chosenX(): Int {
        val row = getChildAt(0) as? ViewGroup ?: return 0
        for (i in 0 until row.childCount) {
            val chip = row.getChildAt(i)
            // A little of the next one shows, so it is clear that the row goes on.
            if (chip.isSelected) return (chip.right + context.dp(NEXT_DP) - width).coerceAtLeast(0)
        }
        return 0
    }

    companion object {
        private const val NEXT_DP = 32

        /** Where each row in [parent] is scrolled to, by its key. */
        fun places(parent: ViewGroup): Map<String, Int> {
            val found = HashMap<String, Int>()
            each(parent) { found[it.key] = it.scrollX }
            return found
        }

        fun restore(parent: ViewGroup, places: Map<String, Int>) {
            each(parent) { row -> places[row.key]?.let { row.startX = it } }
        }

        private fun each(parent: ViewGroup, action: (ChipScroller) -> Unit) {
            for (i in 0 until parent.childCount) (parent.getChildAt(i) as? ChipScroller)?.let(action)
        }
    }
}

/** The line under a record: how much there is, and its buttons. Nothing to clear means they are off. */
internal class SettingsLogRow(private val shown: TextView, private val clear: Button, private val export: View?) {
    fun show(lines: Int) {
        shown.text = if (lines == 0) {
            shown.context.getString(R.string.log_none)
        } else {
            shown.resources.getQuantityString(R.plurals.log_count, lines, lines)
        }
        clear.isEnabled = lines > 0
        export?.isEnabled = lines > 0
    }
}
