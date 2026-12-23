package com.fskeyboard.ime.handwriting

import com.fskeyboard.ime.ink.InkStroke
import kotlin.math.max
import kotlin.math.min

/** What [StrikeGestures.decide] found: the indices (into the list) of the characters to delete, or none with the [reason]. */
internal class StrikeDecision(val indices: List<Int>, val reason: String) {
    val isStrike: Boolean get() = indices.isNotEmpty()
}

/**
 * Strike-through: one nearly horizontal stroke drawn through the middle of already committed
 * characters deletes them. Plain Kotlin, no Android.
 *
 * It must not be confused with: "一" written in empty space (no character under it, so [decide]
 * says writing), an underline (below the characters, not through the middle) and a scribble
 * (goes back and forth; the scribble check runs first and this one needs a single direction).
 * A "一" written right over the middle of a character is unavoidably a strike.
 *
 * Unsure means writing: [shapeOf] only looks at the stroke with loose limits (the character height
 * may be 2-3 times off); [decide] measures against the real character boxes.
 */
internal object StrikeGestures {
    fun shape(strokes: List<InkStroke>, unit: Float): Boolean = strokes.size == 1 && shapeOf(strokes[0], unit)

    fun shapeOf(stroke: InkStroke, unit: Float): Boolean = measure(stroke, unit) != null

    private class Line(val box: Box, val centerY: Float, val pathOverWidth: Float)

    private fun measure(stroke: InkStroke, unit: Float): Line? {
        val pts = stroke.points
        if (unit <= 0f || pts.size < 3) return null
        val box = InkGestures.boxOf(stroke) ?: return null
        val w = box.width
        val h = box.height
        if (w < SHAPE_MIN_WIDTH * unit || w > SHAPE_MAX_WIDTH * unit) return null
        // Near horizontal, judged against the stroke's own length as well as the character height.
        if (h > SHAPE_MAX_HEIGHT * unit || h > MAX_SLOPE * w) return null
        // One direction only: x keeps going the same way (no coming back like a scribble).
        val rising = pts.last().x >= pts.first().x
        var best = pts.first().x * (if (rising) 1f else -1f)
        var back = 0f
        var path = 0f
        for (i in pts.indices) {
            val v = pts[i].x * (if (rising) 1f else -1f)
            best = max(best, v)
            back = max(back, best - v)
            if (i > 0) path += kotlin.math.hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        }
        if (back > MAX_BACKTRACK * w) return null
        if (path > MAX_PATH * w) return null
        val cy = pts.map { it.y }.average().toFloat()
        return Line(box, cy, path / w)
    }

    /**
     * Decides which of [chars] (boxes in reading order, same coordinates as the stroke) the stroke
     * strikes out. [unit] is one character height in px, only used for the shape.
     */
    fun decide(stroke: InkStroke, unit: Float, chars: List<Box>): StrikeDecision {
        val line = measure(stroke, unit) ?: return StrikeDecision(emptyList(), "形狀不是橫線")
        if (chars.isEmpty()) return StrikeDecision(emptyList(), "沒有字框")
        val box = line.box
        val overlapped = chars.indices.filter {
            val c = chars[it]
            c.width > 0f && c.height > 0f && min(box.right, c.right) > max(box.left, c.left)
        }
        if (overlapped.isEmpty()) return StrikeDecision(emptyList(), "線下沒有字")
        // Through the middle of the box, and over at least half of the character's width.
        val hit = overlapped.filter {
            val c = chars[it]
            val share = (min(box.right, c.right) - max(box.left, c.left)) / c.width
            val at = (line.centerY - c.top) / c.height
            share >= MIN_COVER && at >= MID_FROM && at <= MID_TO
        }
        if (hit.isEmpty()) {
            val c = chars[overlapped.first()]
            val at = (line.centerY - c.top) / c.height
            return StrikeDecision(
                emptyList(),
                if (at < MID_FROM || at > MID_TO) "線在字高 %.0f%%，不在中間".format(at * 100f) else "蓋到的寬度不到字寬一半",
            )
        }
        val rowHeight = InkGestures.medianUnit(hit.map { chars[it].height })
        val charWidth = InkGestures.medianUnit(hit.map { chars[it].width })
        if (box.height >= MAX_HEIGHT * rowHeight) {
            return StrikeDecision(emptyList(), "線高 %.2f 字高 >= $MAX_HEIGHT".format(box.height / rowHeight))
        }
        if (box.width < MIN_LENGTH * charWidth) {
            return StrikeDecision(emptyList(), "線長 %.2f 字寬 < $MIN_LENGTH".format(box.width / charWidth))
        }
        // One connected run of characters: the one the stroke covers most.
        val runs = ArrayList<MutableList<Int>>()
        for (i in hit) {
            if (runs.isNotEmpty() && runs.last().last() == i - 1) runs.last().add(i) else runs.add(mutableListOf(i))
        }
        fun covered(i: Int) = min(box.right, chars[i].right) - max(box.left, chars[i].left)
        val run = runs.maxByOrNull { r -> r.sumOf { covered(it).toDouble() } }!!
        return StrikeDecision(run, "橫線劃過 ${run.size} 字（線長 %.2f 字寬）".format(box.width / charWidth))
    }

    /** One line for the gesture log: the measured line. */
    fun describe(stroke: InkStroke, unit: Float): String {
        val m = measure(stroke, unit) ?: return "橫線 量測：不成形"
        return "橫線 %.2fx%.2f 字高 | 路徑/寬 %.2f".format(m.box.width / unit, m.box.height / unit, m.pathOverWidth)
    }

    const val SHAPE_MIN_WIDTH = 0.2f
    const val SHAPE_MAX_WIDTH = 8f
    const val SHAPE_MAX_HEIGHT = 0.9f
    const val MAX_SLOPE = 0.25f
    const val MAX_BACKTRACK = 0.1f
    const val MAX_PATH = 1.3f
    const val MAX_HEIGHT = 0.3f
    const val MIN_LENGTH = 0.6f
    const val MIN_COVER = 0.5f
    const val MID_FROM = 0.25f
    const val MID_TO = 0.75f
}
