package com.fskeyboard.ime.handwriting

import com.fskeyboard.ime.ink.InkStroke
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** What [InsertGestures.decide] found: the gap after character [after] (an index into the list), or none with the [reason]. */
internal class InsertDecision(val after: Int, val reason: String) {
    val isInsert: Boolean get() = after >= 0
}

/**
 * The caret mark ∧ between two characters: put the cursor there. Plain Kotlin, no Android.
 * Only a single stroke counts, so "人" "八" "入" (two strokes) never get here; an English "v" points
 * down. The shape step ([shapeOf]) needs no character boxes; [decide] then checks it against them.
 *
 * Unsure means writing: the shape step is loose about size (the character height may be off by
 * 2-3 times) and only looks at the stroke itself, and [decide] measures against the real boxes.
 */
internal object InsertGestures {
    /** True when the strokes are one stroke shaped like ∧. [unit] is one character height in px. */
    fun shape(strokes: List<InkStroke>, unit: Float): Boolean = strokes.size == 1 && shapeOf(strokes[0], unit)

    fun shapeOf(stroke: InkStroke, unit: Float): Boolean = measure(stroke, unit) != null

    private class Caret(val start: Pt, val apex: Pt, val end: Pt, val box: Box)

    private class Pt(val x: Float, val y: Float)

    private fun measure(stroke: InkStroke, unit: Float): Caret? {
        val pts = stroke.points
        if (unit <= 0f || pts.size < 3) return null
        val box = InkGestures.boxOf(stroke) ?: return null
        val w = box.width
        val h = box.height
        // Loose size gate on the stroke itself (unit may be 2-3 times off): about caret-sized.
        if (max(w, h) < SHAPE_MIN_SIDE * unit || max(w, h) > SHAPE_MAX_SIDE * unit) return null
        var apexAt = 0
        for (i in pts.indices) if (pts[i].y < pts[apexAt].y) apexAt = i
        if (apexAt == 0 || apexAt == pts.size - 1) return null
        val s = pts.first()
        val a = pts[apexAt]
        val e = pts.last()
        val rise = min(s.y, e.y) - a.y
        if (rise < MIN_RISE * h) return null // both feet clearly lower than the tip
        if (!(s.x < a.x && a.x < e.x)) return null // left foot, tip, right foot
        if (min(a.x - s.x, e.x - a.x) < MIN_LEG_SPAN * w) return null // tip roughly in the middle
        // Two straight-ish legs: path before/after the tip close to the straight chord.
        if (pathLength(stroke, 0, apexAt) > MAX_BEND * hypot(a.x - s.x, a.y - s.y)) return null
        if (pathLength(stroke, apexAt, pts.size - 1) > MAX_BEND * hypot(e.x - a.x, e.y - a.y)) return null
        // A sharp tip, not a flat arch.
        val v1x = s.x - a.x; val v1y = s.y - a.y
        val v2x = e.x - a.x; val v2y = e.y - a.y
        val cos = (v1x * v2x + v1y * v2y) / (hypot(v1x, v1y) * hypot(v2x, v2y))
        if (cos < MIN_TIP_COS) return null
        // Each leg keeps going the same way sideways.
        if (backtrack(stroke, 0, apexAt, 1) > MAX_BACKTRACK * w || backtrack(stroke, apexAt, pts.size - 1, 1) > MAX_BACKTRACK * w) return null
        return Caret(Pt(s.x, s.y), Pt(a.x, a.y), Pt(e.x, e.y), box)
    }

    private fun pathLength(stroke: InkStroke, from: Int, to: Int): Float {
        val p = stroke.points
        var len = 0f
        for (i in from + 1..to) len += hypot(p[i].x - p[i - 1].x, p[i].y - p[i - 1].y)
        return len
    }

    /** How far x moves against the direction [dir] (+1 = rightwards) in points [from]..[to]. */
    private fun backtrack(stroke: InkStroke, from: Int, to: Int, dir: Int): Float {
        val p = stroke.points
        var best = p[from].x * dir
        var worst = 0f
        for (i in from..to) {
            val x = p[i].x * dir
            if (x > best) best = x
            worst = max(worst, best - x)
        }
        return worst
    }

    /**
     * Decides the gap for the stroke among [chars] (boxes in reading order, same coordinates as the
     * stroke): the result's `after` is the index of the character before the gap. [unit] is a
     * character height in px, used only when no row can be found.
     */
    fun decide(stroke: InkStroke, unit: Float, chars: List<Box>): InsertDecision {
        val caret = measure(stroke, unit) ?: return InsertDecision(-1, "形狀不是 ∧")
        if (chars.size < 2) return InsertDecision(-1, "字框不到兩個")
        // The row the tip is in: a character whose height range holds the tip.
        val rowChars = chars.indices.filter { chars[it].top <= caret.apex.y && caret.apex.y <= chars[it].bottom }
        if (rowChars.isEmpty()) return InsertDecision(-1, "尖端不在任何一排字的高度內")
        val ref = chars[rowChars.minByOrNull { abs(centerX(chars[it]) - caret.apex.x) }!!]
        val rowHeight = ref.height
        if (rowHeight <= 0f) return InsertDecision(-1, "字高為 0")
        val row = rowChars.filter { abs(chars[it].bottom - ref.bottom) <= SAME_ROW * rowHeight }
        val charWidth = InkGestures.medianUnit(row.map { chars[it].width }).takeIf { it > 0f } ?: rowHeight
        // Size against the real row height.
        val rise = min(caret.start.y, caret.end.y) - caret.apex.y
        if (rise < MIN_TIP_HEIGHT * rowHeight) return InsertDecision(-1, "尖端只高出兩腳 %.2f 字高".format(rise / rowHeight))
        val widthUnits = caret.box.width / charWidth
        if (widthUnits < MIN_WIDTH || widthUnits > MAX_WIDTH) return InsertDecision(-1, "寬度 %.2f 字寬不在範圍".format(widthUnits))
        // The feet sit in the lower half of the row or just under it.
        val footMin = ref.top + FOOT_FROM * rowHeight
        val footMax = ref.bottom + FOOT_BELOW * rowHeight
        if (caret.start.y < footMin || caret.end.y < footMin || caret.start.y > footMax || caret.end.y > footMax) {
            return InsertDecision(-1, "兩腳不在字的下半部或底邊")
        }
        // The nearest seam between two neighbours of the row; the tip must be near it.
        val ordered = row.sortedBy { chars[it].left }
        var best = -1
        var bestDist = Float.MAX_VALUE
        for (k in 0 until ordered.size - 1) {
            val l = chars[ordered[k]]
            val r = chars[ordered[k + 1]]
            if (ordered[k + 1] != ordered[k] + 1) continue // not neighbours in the text
            val seam = (l.right + r.left) / 2f
            val dist = abs(caret.apex.x - seam)
            if (dist < bestDist) { bestDist = dist; best = ordered[k] }
        }
        if (best < 0) return InsertDecision(-1, "這排沒有相鄰的兩個字")
        if (bestDist > SEAM_REACH * charWidth) return InsertDecision(-1, "尖端離字縫太遠")
        return InsertDecision(best, "∧ 插在第 $best 與 ${best + 1} 字之間")
    }

    private fun centerX(b: Box) = (b.left + b.right) / 2f

    const val SHAPE_MIN_SIDE = 0.15f
    const val SHAPE_MAX_SIDE = 3.5f
    const val MIN_RISE = 0.3f
    const val MIN_LEG_SPAN = 0.2f
    const val MAX_BEND = 1.3f
    const val MIN_TIP_COS = -0.6f
    const val MAX_BACKTRACK = 0.15f
    const val MIN_TIP_HEIGHT = 0.4f
    const val MIN_WIDTH = 0.3f
    const val MAX_WIDTH = 1.5f
    const val FOOT_FROM = 0.45f
    const val FOOT_BELOW = 0.4f
    const val SEAM_REACH = 0.35f
    const val SAME_ROW = 0.5f
}
