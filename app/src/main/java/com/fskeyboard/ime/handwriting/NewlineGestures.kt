package com.fskeyboard.ime.handwriting

import com.fskeyboard.ime.ink.InkStroke
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max

/** What [NewlineGestures.decide] found: break the line after character [after] (an index into the list), or none with the [reason]. */
internal class NewlineDecision(val after: Int, val reason: String) {
    val isNewline: Boolean get() = after >= 0
}

/**
 * The line-break mark ┘ (down, then left, like the return key's ↵) between two characters.
 * Plain Kotlin, no Android. One stroke only. "乚" / "L" go down then RIGHT and never match; "J" has a
 * curved hook with no corner (checked by the corner angle and by straight legs), and its tail rises.
 *
 * Unsure means writing: [shapeOf] only looks at the stroke itself with loose size limits (the
 * character height may be off by 2-3 times); [decide] measures against the real boxes.
 */
internal object NewlineGestures {
    fun shape(strokes: List<InkStroke>, unit: Float): Boolean = strokes.size == 1 && shapeOf(strokes[0], unit)

    fun shapeOf(stroke: InkStroke, unit: Float): Boolean = measure(stroke, unit) != null

    private class Pt(val x: Float, val y: Float)

    private class Mark(val start: Pt, val corner: Pt, val end: Pt, val downLen: Float, val leftLen: Float, val angle: Float)

    private fun measure(stroke: InkStroke, unit: Float): Mark? {
        val pts = stroke.points
        if (unit <= 0f || pts.size < 4) return null
        val box = InkGestures.boxOf(stroke) ?: return null
        if (max(box.width, box.height) < SHAPE_MIN_SIDE * unit || max(box.width, box.height) > SHAPE_MAX_SIDE * unit) return null
        val s = pts.first()
        val e = pts.last()
        // The corner: the point farthest from the straight line start-end.
        val cx = e.x - s.x
        val cy = e.y - s.y
        val chord = hypot(cx, cy)
        if (chord <= 0f) return null
        var at = 0
        var far = 0f
        for (i in pts.indices) {
            val d = abs(cx * (pts[i].y - s.y) - cy * (pts[i].x - s.x)) / chord
            if (d > far) { far = d; at = i }
        }
        if (at < 2 || at > pts.size - 3) return null
        val c = pts[at]
        val down = c.y - s.y // first leg: down
        val left = c.x - e.x // second leg: left
        if (down <= 0f || left <= 0f) return null
        if (abs(c.x - s.x) > MAX_SLANT * down) return null // first leg near vertical
        if (abs(e.y - c.y) > MAX_LEG2_SLANT * left) return null // second leg near horizontal
        // A J's hook sags under, then climbs back up; the second leg here stays on its straight line.
        for (i in at until pts.size) {
            val t = (c.x - pts[i].x) / (c.x - e.x)
            val lineY = c.y + t * (e.y - c.y)
            if (abs(pts[i].y - lineY) > MAX_SAG * left) return null
        }
        // Straight legs: a hook (J) curves, so its legs are much longer than their chords.
        if (pathLength(stroke, 0, at) > MAX_BEND * hypot(c.x - s.x, c.y - s.y)) return null
        if (pathLength(stroke, at, pts.size - 1) > MAX_BEND * hypot(e.x - c.x, e.y - c.y)) return null
        // The corner angle between the legs, 70..110 degrees.
        val v1x = s.x - c.x; val v1y = s.y - c.y
        val v2x = e.x - c.x; val v2y = e.y - c.y
        val cos = ((v1x * v2x + v1y * v2y) / (hypot(v1x, v1y) * hypot(v2x, v2y))).coerceIn(-1f, 1f)
        val angle = Math.toDegrees(acos(cos).toDouble()).toFloat()
        if (angle < MIN_ANGLE || angle > MAX_ANGLE) return null
        // Each leg keeps its way: no big backtrack up in the first leg or right in the second.
        if (maxBack(stroke, 0, at, vertical = true) > MAX_BACKTRACK * down) return null
        if (maxBack(stroke, at, pts.size - 1, vertical = false) > MAX_BACKTRACK * left) return null
        // Loose size against the stroke's own scale.
        if (down < SHAPE_MIN_LEG * unit || left < SHAPE_MIN_LEG * unit) return null
        return Mark(Pt(s.x, s.y), Pt(c.x, c.y), Pt(e.x, e.y), down, left, angle)
    }

    private fun pathLength(stroke: InkStroke, from: Int, to: Int): Float {
        val p = stroke.points
        var len = 0f
        for (i in from + 1..to) len += hypot(p[i].x - p[i - 1].x, p[i].y - p[i - 1].y)
        return len
    }

    /** How far the path goes back against its way (up when [vertical], else right) in points [from]..[to]. */
    private fun maxBack(stroke: InkStroke, from: Int, to: Int, vertical: Boolean): Float {
        val p = stroke.points
        fun v(i: Int) = if (vertical) p[i].y else -p[i].x // grows along the intended way
        var best = v(from)
        var worst = 0f
        for (i in from..to) {
            best = max(best, v(i))
            worst = max(worst, best - v(i))
        }
        return worst
    }

    /**
     * Decides the gap for the stroke among [chars] (boxes in reading order, same coordinates as the
     * stroke): `after` is the index of the character before the gap. The start of the stroke must be
     * inside a row's height and near a seam between two neighbours.
     */
    fun decide(stroke: InkStroke, unit: Float, chars: List<Box>): NewlineDecision {
        val mark = measure(stroke, unit) ?: return NewlineDecision(-1, "形狀不是換行符號")
        if (chars.size < 2) return NewlineDecision(-1, "字框不到兩個")
        val y = mark.start.y
        val rowChars = chars.indices.filter { chars[it].top <= y && y <= chars[it].bottom }
        if (rowChars.isEmpty()) return NewlineDecision(-1, "起點不在任何一排字的高度內")
        val ref = chars[rowChars.minByOrNull { abs((chars[it].left + chars[it].right) / 2f - mark.start.x) }!!]
        val rowHeight = ref.height
        if (rowHeight <= 0f) return NewlineDecision(-1, "字高為 0")
        val row = rowChars.filter { abs(chars[it].bottom - ref.bottom) <= SAME_ROW * rowHeight }
        val charWidth = InkGestures.medianUnit(row.map { chars[it].width }).takeIf { it > 0f } ?: rowHeight
        if (mark.downLen < MIN_DOWN * rowHeight) return NewlineDecision(-1, "往下只有 %.2f 字高".format(mark.downLen / rowHeight))
        if (mark.leftLen < MIN_LEFT * charWidth) return NewlineDecision(-1, "往左只有 %.2f 字寬".format(mark.leftLen / charWidth))
        val ordered = row.sortedBy { chars[it].left }
        var best = -1
        var bestDist = Float.MAX_VALUE
        for (k in 0 until ordered.size - 1) {
            if (ordered[k + 1] != ordered[k] + 1) continue // not neighbours in the text
            val seam = (chars[ordered[k]].right + chars[ordered[k + 1]].left) / 2f
            val dist = abs(mark.start.x - seam)
            if (dist < bestDist) { bestDist = dist; best = ordered[k] }
        }
        if (best < 0) return NewlineDecision(-1, "這排沒有相鄰的兩個字")
        if (bestDist > SEAM_REACH * charWidth) return NewlineDecision(-1, "起點離字縫太遠")
        return NewlineDecision(best, "┘ 在第 $best 與 ${best + 1} 字之間換行（轉角 %.0f°）".format(mark.angle))
    }

    /** One line for the gesture log: the measured corner. */
    fun describe(stroke: InkStroke, unit: Float): String {
        val m = measure(stroke, unit) ?: return "┘ 量測：不成形"
        return "┘ 往下 %.2f 往左 %.2f 字高 | 轉角 %.0f°".format(m.downLen / unit, m.leftLen / unit, m.angle)
    }

    const val SHAPE_MIN_SIDE = 0.15f
    const val SHAPE_MAX_SIDE = 3.5f
    const val SHAPE_MIN_LEG = 0.12f
    const val MAX_SLANT = 0.5f
    const val MAX_LEG2_SLANT = 0.3f
    const val MAX_SAG = 0.2f
    const val MAX_BEND = 1.25f
    const val MIN_ANGLE = 70f
    const val MAX_ANGLE = 110f
    const val MAX_BACKTRACK = 0.2f
    const val MIN_DOWN = 0.5f
    const val MIN_LEFT = 0.7f
    const val SEAM_REACH = 0.35f
    const val SAME_ROW = 0.5f
}
