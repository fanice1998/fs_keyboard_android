package com.fskeyboard.ime.handwriting

import com.fskeyboard.ime.ink.InkStroke
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * What [JoinSplitGestures.decideSplit] / [JoinSplitGestures.decideJoin] found: [index] is an index
 * into the character list (for a split, the character before the new space; for a join, the space
 * to remove), or -1 with the [reason].
 */
internal class JoinSplitDecision(val index: Int, val reason: String) {
    val isGesture: Boolean get() = index >= 0
}

/**
 * Split and join for English text. Plain Kotlin, no Android.
 *  - Split: one short, nearly vertical line between two characters that have no space between them.
 *  - Join: one small ∪ (down-curved arc) over a space character, its bottom near the row's bottom.
 *
 * Only a single stroke counts, and only over characters that are already there ("l", "I", "丨", "1",
 * "u", "凵" written in empty space never match). A split must land on a seam between two
 * non-space characters; a join must straddle a space.
 *
 * Unsure means writing: the shape step ([splitShape] / [joinShape]) looks only at the stroke with
 * loose size limits (the character height may be 2-3 times off); the decide step measures against
 * the real character boxes.
 */
internal object JoinSplitGestures {
    fun splitShape(strokes: List<InkStroke>, unit: Float): Boolean = strokes.size == 1 && splitShapeOf(strokes[0], unit)

    fun joinShape(strokes: List<InkStroke>, unit: Float): Boolean = strokes.size == 1 && joinShapeOf(strokes[0], unit)

    fun splitShapeOf(stroke: InkStroke, unit: Float): Boolean = measureSplit(stroke, unit) != null

    fun joinShapeOf(stroke: InkStroke, unit: Float): Boolean = measureJoin(stroke, unit) != null

    private class Line(val box: Box, val x: Float)

    private fun measureSplit(stroke: InkStroke, unit: Float): Line? {
        val pts = stroke.points
        if (unit <= 0f || pts.size < 3) return null
        val box = InkGestures.boxOf(stroke) ?: return null
        val h = box.height
        if (h < SPLIT_SHAPE_MIN * unit || h > SPLIT_SHAPE_MAX * unit) return null
        if (box.width > MAX_TILT * h) return null // near vertical
        // One direction only: y keeps going the same way.
        val down = pts.last().y >= pts.first().y
        val sign = if (down) 1f else -1f
        var best = pts.first().y * sign
        var back = 0f
        var path = 0f
        for (i in pts.indices) {
            val v = pts[i].y * sign
            best = max(best, v)
            back = max(back, best - v)
            if (i > 0) path += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        }
        if (back > MAX_BACKTRACK * h || path > MAX_PATH * h) return null
        return Line(box, pts.map { it.x }.average().toFloat())
    }

    private class Arc(val box: Box)

    private fun measureJoin(stroke: InkStroke, unit: Float): Arc? {
        val pts = stroke.points
        if (unit <= 0f || pts.size < 5) return null
        val box = InkGestures.boxOf(stroke) ?: return null
        val w = box.width
        val h = box.height
        if (w < JOIN_SHAPE_MIN_W * unit || w > JOIN_SHAPE_MAX_W * unit) return null
        if (h < MIN_DEPTH * w || h > MAX_DEPTH * w) return null // a real bowl, not a flat line or a tall "u"
        val s = pts.first()
        val e = pts.last()
        var low = 0
        for (i in pts.indices) if (pts[i].y > pts[low].y) low = i
        if (low < 2 || low > pts.size - 3) return null
        // Both ends high and level (a "u" with its right stem ends low), the bottom in the middle.
        if (s.y > box.top + END_HIGH * h || e.y > box.top + END_HIGH * h) return null
        if (abs(s.y - e.y) > MAX_END_DIFF * h) return null
        if (!(s.x < pts[low].x && pts[low].x < e.x)) return null
        val lowFrac = (pts[low].x - s.x) / (e.x - s.x)
        if (lowFrac < 0.3f || lowFrac > 0.7f) return null
        // First half goes down, second half goes up, no wobbling.
        if (backtrack(stroke, 0, low, down = true) > MAX_BACKTRACK * h) return null
        if (backtrack(stroke, low, pts.size - 1, down = false) > MAX_BACKTRACK * h) return null
        // Round, not a V and not a box: a quarter of the way across the stroke is 60-93% of the way down.
        val left = depthAt(stroke, 0, low, box.left + 0.25f * w, box)
        val right = depthAt(stroke, low, pts.size - 1, box.right - 0.25f * w, box)
        if (left == null || right == null) return null
        if (left < MIN_ROUND || left > MAX_ROUND || right < MIN_ROUND || right > MAX_ROUND) return null
        return Arc(box)
    }

    /** How far y goes against the way (up when [down], else down) in points [from]..[to]. */
    private fun backtrack(stroke: InkStroke, from: Int, to: Int, down: Boolean): Float {
        val p = stroke.points
        val sign = if (down) 1f else -1f
        var best = p[from].y * sign
        var worst = 0f
        for (i in from..to) {
            val v = p[i].y * sign
            best = max(best, v)
            worst = max(worst, best - v)
        }
        return worst
    }

    /** Depth (0 = box top, 1 = box bottom) where points [from]..[to] first cross [x]; null when they never do. */
    private fun depthAt(stroke: InkStroke, from: Int, to: Int, x: Float, box: Box): Float? {
        val p = stroke.points
        for (i in from until to) {
            val a = p[i]
            val b = p[i + 1]
            if ((a.x <= x && x <= b.x) || (b.x <= x && x <= a.x)) {
                val t = if (b.x == a.x) 0f else (x - a.x) / (b.x - a.x)
                val y = a.y + t * (b.y - a.y)
                return (y - box.top) / box.height
            }
        }
        return null
    }

    /**
     * Split: [spaces] says which of [chars] (boxes in reading order, same coordinates as the stroke)
     * is a space. Returns the index of the character before the new space.
     */
    fun decideSplit(
        stroke: InkStroke,
        unit: Float,
        chars: List<Box>,
        spaces: List<Boolean>,
        latin: List<Boolean> = List(chars.size) { true },
    ): JoinSplitDecision {
        val line = measureSplit(stroke, unit) ?: return JoinSplitDecision(-1, "形狀不是短直線")
        if (chars.size < 2 || spaces.size != chars.size) return JoinSplitDecision(-1, "字框不到兩個")
        val box = line.box
        val mid = (box.top + box.bottom) / 2f
        val rowChars = chars.indices.filter { chars[it].top <= mid && mid <= chars[it].bottom }
        if (rowChars.isEmpty()) return JoinSplitDecision(-1, "線不在任何一排字的高度內")
        val ref = chars[rowChars.minByOrNull { abs(centerX(chars[it]) - line.x) }!!]
        val rowHeight = ref.height
        if (rowHeight <= 0f) return JoinSplitDecision(-1, "字高為 0")
        val lenUnits = box.height / rowHeight
        if (lenUnits < MIN_LEN || lenUnits > MAX_LEN) return JoinSplitDecision(-1, "線長 %.2f 字高不在範圍".format(lenUnits))
        // The line lies within the row's height range (a little slack at the ends).
        if (box.top < ref.top - ROW_SLACK * rowHeight || box.bottom > ref.bottom + ROW_SLACK * rowHeight) {
            return JoinSplitDecision(-1, "線超出這排字的高度")
        }
        val row = rowChars.filter { abs(chars[it].bottom - ref.bottom) <= SAME_ROW * rowHeight }.sortedBy { chars[it].left }
        val charWidth = InkGestures.medianUnit(row.map { chars[it].width }).takeIf { it > 0f } ?: rowHeight
        var best = -1
        var bestDist = Float.MAX_VALUE
        for (k in 0 until row.size - 1) {
            val a = row[k]
            val b = row[k + 1]
            if (b != a + 1) continue // not neighbours in the text
            val seam = (chars[a].right + chars[b].left) / 2f
            val dist = abs(line.x - seam)
            if (dist < bestDist) { bestDist = dist; best = a }
        }
        if (best < 0) return JoinSplitDecision(-1, "這排沒有相鄰的兩個字")
        if (bestDist > SEAM_REACH * charWidth) return JoinSplitDecision(-1, "線離字縫太遠")
        if (spaces[best] || spaces[best + 1]) return JoinSplitDecision(-1, "字縫旁已經是空白")
        if (latin.size != chars.size || !latin[best] || !latin[best + 1]) {
            return JoinSplitDecision(-1, "字縫兩邊不都是英文字母或數字")
        }
        return JoinSplitDecision(best, "線在第 $best 與 ${best + 1} 字之間，分開（線長 %.2f 字高）".format(lenUnits))
    }

    /** Join: returns the index (into [chars]) of the space the arc straddles. */
    fun decideJoin(stroke: InkStroke, unit: Float, chars: List<Box>, spaces: List<Boolean>): JoinSplitDecision {
        val arc = measureJoin(stroke, unit) ?: return JoinSplitDecision(-1, "形狀不是 ∪ 弧")
        if (chars.isEmpty() || spaces.size != chars.size) return JoinSplitDecision(-1, "沒有字框")
        val box = arc.box
        val cx = (box.left + box.right) / 2f
        // Spaces whose row the arc's bottom sits near.
        val candidates = chars.indices.filter {
            val c = chars[it]
            spaces[it] && c.height > 0f && box.bottom >= c.top + BOTTOM_FROM * c.height && box.bottom <= c.bottom + BOTTOM_BELOW * c.height
        }
        if (candidates.isEmpty()) return JoinSplitDecision(-1, "弧下緣附近沒有空白字")
        val space = candidates.minByOrNull { abs(centerX(chars[it]) - cx) }!!
        val ref = chars[space]
        val rowHeight = ref.height
        val neighbours = chars.indices.filter { !spaces[it] && abs(chars[it].bottom - ref.bottom) <= SAME_ROW * rowHeight }
        val charWidth = InkGestures.medianUnit(neighbours.map { chars[it].width }).takeIf { it > 0f } ?: rowHeight
        val widthUnits = box.width / charWidth
        if (widthUnits < MIN_JOIN_WIDTH || widthUnits > MAX_JOIN_WIDTH) {
            return JoinSplitDecision(-1, "弧寬 %.2f 字寬不在範圍".format(widthUnits))
        }
        val depth = box.height / rowHeight
        if (depth < MIN_JOIN_DEPTH || depth > MAX_JOIN_DEPTH) return JoinSplitDecision(-1, "弧深 %.2f 字高不在範圍".format(depth))
        // Straddles the space: the space's box lies between the arc's ends and the arc's middle is over it.
        val reach = max(ref.width, SPACE_REACH * charWidth)
        if (abs(centerX(ref) - cx) > reach / 2f) return JoinSplitDecision(-1, "弧的中間不在空白上")
        if (box.left > ref.left || box.right < ref.right) return JoinSplitDecision(-1, "弧沒有橫跨整個空白")
        return JoinSplitDecision(space, "弧橫跨第 $space 字（空白），合併（寬 %.2f 字寬）".format(widthUnits))
    }

    /** One line for the gesture log: the measured split line or join arc. */
    fun describe(stroke: InkStroke, unit: Float): String {
        val box = InkGestures.boxOf(stroke) ?: return "分開/合併 量測：不成形"
        val kind = when {
            measureSplit(stroke, unit) != null -> "短直線"
            measureJoin(stroke, unit) != null -> "∪ 弧"
            else -> "不成形"
        }
        return "分開/合併 量測：$kind %.2fx%.2f 字高".format(box.width / unit, box.height / unit)
    }

    /** English letter or digit (Basic Latin / Latin-1 letters); CJK and unknown (null) are not. */
    fun isLatinLetterOrDigit(ch: Char?): Boolean =
        ch != null && ch.code <= 0x24F && Character.isLetterOrDigit(ch)

    private fun centerX(b: Box) = (b.left + b.right) / 2f

    const val SPLIT_SHAPE_MIN = 0.2f
    const val SPLIT_SHAPE_MAX = 3.5f
    const val MAX_TILT = 0.35f
    const val MAX_BACKTRACK = 0.12f
    const val MAX_PATH = 1.25f
    const val MIN_LEN = 0.6f
    const val MAX_LEN = 1.5f
    const val ROW_SLACK = 0.35f
    const val SAME_ROW = 0.5f
    const val SEAM_REACH = 0.35f

    const val JOIN_SHAPE_MIN_W = 0.15f
    const val JOIN_SHAPE_MAX_W = 4f
    const val MIN_DEPTH = 0.25f
    const val MAX_DEPTH = 0.9f
    const val END_HIGH = 0.45f
    const val MAX_END_DIFF = 0.3f
    const val MIN_ROUND = 0.6f
    const val MAX_ROUND = 0.93f
    const val MIN_JOIN_WIDTH = 0.5f
    const val MAX_JOIN_WIDTH = 2f
    const val MIN_JOIN_DEPTH = 0.1f
    const val MAX_JOIN_DEPTH = 0.8f
    const val BOTTOM_FROM = 0.5f
    const val BOTTOM_BELOW = 0.5f
    const val SPACE_REACH = 0.5f
}
