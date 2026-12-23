package com.fskeyboard.ime.handwriting

import com.fskeyboard.ime.ink.InkStroke
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

internal enum class SelectKind(val label: String) { CIRCLE("圈選"), UNDERLINE("底線") }

/** The result of [SelectGestures.decide]: the chosen indices into the character list, or none with the [reason]. */
internal class SelectDecision(val kind: SelectKind?, val indices: List<Int>, val reason: String) {
    val isSelect: Boolean get() = kind != null && indices.isNotEmpty()
}

/**
 * Circle-to-select and underline-to-select. Plain Kotlin, no Android. Both only apply to a single
 * stroke that sits on text that is already there; the shape step ([shapeOf]) needs no character
 * boxes so it can run first, and [decide] then checks the stroke against the boxes.
 *
 * Anything that is not clearly one of the two is writing: a circle must enclose the centre of a
 * character and be about as big as it (a small "o" or "口" written over text does not count), an
 * underline must lie just below a row of characters and not cross them.
 */
internal object SelectGestures {
    /** The select shape of a group of strokes: only a single stroke can be one. */
    fun shape(strokes: List<InkStroke>, unit: Float): SelectKind? =
        if (strokes.size == 1) shapeOf(strokes[0], unit) else null

    /** Which select shape a stroke has, ignoring text; null for neither. Coordinates in px, [unit] is one character height. */
    fun shapeOf(stroke: InkStroke, unit: Float): SelectKind? {
        if (unit <= 0f || stroke.points.size < 3) return null
        val box = InkGestures.boxOf(stroke) ?: return null
        if (isLineShape(box, unit)) return SelectKind.UNDERLINE
        return if (isLoopShape(stroke, box, unit)) SelectKind.CIRCLE else null
    }

    private fun isLineShape(box: Box, unit: Float): Boolean =
        box.height <= LINE_MAX_HEIGHT * unit && box.height <= LINE_MAX_SLOPE * box.width && box.width >= MIN_LINE_LENGTH * unit

    private fun isLoopShape(stroke: InkStroke, box: Box, unit: Float): Boolean {
        val diag = hypot(box.width, box.height)
        if (diag <= 0f || max(box.width, box.height) < MIN_LOOP_SIZE * unit || max(box.width, box.height) > MAX_LOOP_SIZE * unit) return false
        val first = stroke.points.first()
        val last = stroke.points.last()
        if (hypot(first.x - last.x, first.y - last.y) > CLOSED_FRACTION * diag) return false
        val m = InkGestures.metrics(stroke, unit) ?: return false
        return m.turn >= MIN_LOOP_TURN && m.turn <= MAX_LOOP_TURN && m.curl >= MIN_LOOP_CURL && m.asp <= MAX_LOOP_ASPECT
    }

    /**
     * Decides which of [chars] (boxes in reading order, same coordinates as the stroke) the stroke
     * selects. [unit] is one character height in px.
     */
    fun decide(stroke: InkStroke, kind: SelectKind, unit: Float, chars: List<Box>, cursor: Box? = null): SelectDecision {
        if (chars.isEmpty()) return SelectDecision(null, emptyList(), "沒有字框")
        return when (kind) {
            SelectKind.CIRCLE -> circle(stroke, unit, chars)
            SelectKind.UNDERLINE -> underline(stroke, unit, chars, cursor)
        }
    }

    private fun circle(stroke: InkStroke, unit: Float, chars: List<Box>): SelectDecision {
        val box = InkGestures.boxOf(stroke) ?: return SelectDecision(null, emptyList(), "沒有外框")
        val inside = chars.indices.filter { contains(stroke, centerX(chars[it]), centerY(chars[it])) }
        if (inside.isEmpty()) return SelectDecision(null, emptyList(), "圈沒有圈住任何字的中心")
        // As big as the characters it surrounds: a small "o" over a character is a letter.
        val big = inside.filter { box.width >= MIN_LOOP_COVER * chars[it].width && box.height >= MIN_LOOP_COVER * chars[it].height }
        if (big.isEmpty()) return SelectDecision(null, emptyList(), "圈比字小")
        return SelectDecision(SelectKind.CIRCLE, big, "圈住 ${big.size} 字")
    }

    private fun underline(stroke: InkStroke, unit: Float, chars: List<Box>, cursor: Box?): SelectDecision {
        val box = InkGestures.boxOf(stroke) ?: return SelectDecision(null, emptyList(), "沒有外框")
        val widths = chars.map { it.width }.sorted()
        val charWidth = widths[widths.size / 2].takeIf { it > 0f } ?: unit
        if (box.width < charWidth) return SelectDecision(null, emptyList(), "線比一個字寬短")
        val cy = (box.top + box.bottom) / 2f
        // The row the line belongs to: a character with the stroke's span over it and the line just below it.
        val anchor = chars.indices.filter {
            val c = chars[it]
            val below = cy - c.bottom
            min(box.right, c.right) > max(box.left, c.left) && below >= -UNDER_TOLERANCE * c.height && below <= UNDER_REACH * c.height
        }
        if (anchor.isEmpty()) {
            val crossing = chars.any {
                min(box.right, it.right) > max(box.left, it.left) && cy > it.top && cy < it.bottom
            }
            return SelectDecision(null, emptyList(), if (crossing) "線穿過字中間" else "線不在字的下方")
        }
        val ref = chars[anchor.first()]
        // The cursor already sits on a line below this row and the stroke is at that line's height:
        // the user has moved on to the next line and is about to write, not underlining.
        if (cursor != null && centerY(cursor) > ref.bottom && cy >= cursor.top && cy <= cursor.bottom) {
            return SelectDecision(null, emptyList(), "游標在下一行，線在那一行的高度")
        }
        val row = chars.indices.filter { abs(chars[it].bottom - ref.bottom) <= SAME_ROW * ref.height }
        val picked = row.filter { centerX(chars[it]) >= box.left && centerX(chars[it]) <= box.right }
        if (picked.isEmpty()) return SelectDecision(null, emptyList(), "線下沒有字的中心")
        return SelectDecision(SelectKind.UNDERLINE, picked, "底線選 ${picked.size} 字")
    }

    private fun centerX(b: Box) = (b.left + b.right) / 2f
    private fun centerY(b: Box) = (b.top + b.bottom) / 2f

    /** Even-odd test of the point against the stroke closed up into a polygon. */
    private fun contains(stroke: InkStroke, x: Float, y: Float): Boolean {
        val pts = stroke.points
        var inside = false
        var j = pts.size - 1
        for (i in pts.indices) {
            val a = pts[i]
            val b = pts[j]
            if ((a.y > y) != (b.y > y) && x < (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x) inside = !inside
            j = i
        }
        return inside
    }

    const val LINE_MAX_HEIGHT = 0.3f
    const val LINE_MAX_SLOPE = 0.2f
    const val MIN_LINE_LENGTH = 0.7f
    const val UNDER_TOLERANCE = 0.15f
    const val UNDER_REACH = 0.4f
    const val SAME_ROW = 0.5f
    const val MIN_LOOP_SIZE = 0.5f
    const val MAX_LOOP_SIZE = 8f
    const val CLOSED_FRACTION = 0.25f
    const val MIN_LOOP_TURN = 1.5f
    const val MAX_LOOP_TURN = 3.4f
    const val MIN_LOOP_CURL = 0.6f
    const val MAX_LOOP_ASPECT = 4f
    const val MIN_LOOP_COVER = 0.6f
}
