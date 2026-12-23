package com.fskeyboard.ime.handwriting

import com.fskeyboard.ime.ink.InkStroke
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** An axis-aligned box. Plain Kotlin so the gesture rules can be unit tested without Android. */
internal data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/** What a single pen stroke can mean besides handwriting. Each new gesture adds a case here. */
internal sealed interface InkGesture {
    /** The area the gesture acts on (the stroke's box), in the ink view's coordinates. */
    val bounds: Box

    /** Back-and-forth scribbling over text: delete what it covers. */
    data class Scribble(
        override val bounds: Box,
        val viaEditor: Boolean = false,
        /** Set when the characters came from [TextEstimator]: what to delete, and where (screen coordinates). */
        val estimated: EstimatedDelete? = null,
    ) : InkGesture
}

/**
 * What the detectors may look at.
 * [charHeight] is about one character's height in px; [textBoxes] are the boxes of the characters
 * already in the field (same coordinates as the strokes), empty when unknown.
 */
internal class GestureContext(val charHeight: Float, val textBoxes: List<Box>)

/**
 * Decides whether strokes are a gesture or just writing.
 *
 * Shared rules: only a single stroke that lies over already committed text is considered; anything
 * else is writing. [shape] and [coversText] are separate so the text boxes can be fetched only for
 * strokes that look like a gesture. The caller runs this when the commit timer fires, so a second stroke written
 * before that always makes the first one writing.
 *
 * To add a gesture: add a case to [InkGesture], write one `(InkStroke, GestureContext) -> InkGesture?`
 * function and add it to [detectors].
 */
internal object InkGestures {
    private val detectors: List<(InkStroke, GestureContext) -> InkGesture?> = listOf(::detectScribble)

    /** The shape step: [gesture] is set when the strokes look like a gesture; [reason] says why not. */
    class Shape(
        val gesture: InkGesture?,
        val reason: String,
        val metrics: ScribbleMetrics? = null,
    ) {
        val widthUnits: Float get() = metrics?.widthUnits ?: 0f
        val heightUnits: Float get() = metrics?.heightUnits ?: 0f
    }

    /** Step 1: does a single stroke look like a gesture, ignoring what is under it? [unit] is a character height. */
    fun shape(strokes: List<InkStroke>, unit: Float): Shape {
        if (strokes.size != 1) return Shape(null, "形狀：筆畫數 ${strokes.size} != 1")
        if (unit <= 0f) return Shape(null, "形狀：不知道字高")
        val stroke = strokes[0]
        if (stroke.points.size < 2) return Shape(null, "形狀：點太少")
        if (boxOf(stroke) == null) return Shape(null, "形狀：沒有外框")
        val m = metrics(stroke, unit) ?: return Shape(null, "形狀：路徑太短")
        for (detect in detectors) {
            detect(stroke, GestureContext(unit, emptyList()))?.let { return Shape(it, "形狀：像塗鴉", m) }
        }
        val reason = when {
            m.longUnits > MAX_LONG_SIDE -> "形狀：太大"
            m.pathUnits < MIN_PATH -> "形狀：路徑太短"
            m.dens < MIN_DENSITY -> "形狀：密度 < $MIN_DENSITY"
            m.rev < 2 -> "形狀：來回 ${m.rev} < 3"
            else -> "形狀：來回或轉角不夠"
        }
        return Shape(null, reason, m)
    }

    /** Step 2: the gesture counts only when it covers some of the text boxes. */
    fun coversText(gesture: InkGesture, textBoxes: List<Box>): Boolean =
        textBoxes.any { overlapsText(gesture.bounds, it) }

    /** The stroke lies on a line of text: it crosses the line sideways and covers part of its height. */
    fun coversLine(stroke: Box, line: Box): Boolean {
        val w = min(stroke.right, line.right) - max(stroke.left, line.left)
        val h = min(stroke.bottom, line.bottom) - max(stroke.top, line.top)
        return w > 0f && h >= OVERLAP_FRACTION * min(stroke.height, line.height)
    }

    /** The result of [decide]: what to do with a scribble-shaped stroke, and why (for the log). */
    enum class Verdict(val reason: String) {
        WRITING_NO_TEXT("沒蓋到字"),
        WRITING_EDITOR_EMPTY("沒蓋到字（輸入框回報區域內沒有字）"),
        WRITING_NO_BOXES("沒有字元框也沒有行框"),
        WRITING_OFF_LINE("沒蓋到行"),
        WRITING_NO_DELETE_GESTURE("蓋到行但輸入框不支援 DeleteGesture"),
        SCRIBBLE_ESTIMATED("蓋到推估的字"),
        SCRIBBLE("蓋到字"),
        SCRIBBLE_VIA_EDITOR("蓋到行，交給輸入框刪");

        val isScribble: Boolean get() = this == SCRIBBLE || this == SCRIBBLE_VIA_EDITOR || this == SCRIBBLE_ESTIMATED
    }

    /**
     * Step 2 with the fallbacks, all boxes in the stroke's coordinates. Character boxes win: when
     * there are some (from the editor or the cursor info) they alone decide, a line box is never
     * consulted. [editorAnswered] is true when the editor itself replied with [charBoxes] (empty
     * means it says there is no text there). Without character boxes, a line the stroke lies on is
     * deleted by the editor if it supports `DeleteGesture`; with no line either it is writing.
     */
    fun decide(
        bounds: Box,
        charBoxes: List<Box>,
        editorAnswered: Boolean,
        lineBoxes: List<Box>,
        supportsDeleteGesture: Boolean,
    ): Verdict {
        if (charBoxes.isNotEmpty()) {
            return if (charBoxes.any { overlapsText(bounds, it) }) Verdict.SCRIBBLE else Verdict.WRITING_NO_TEXT
        }
        if (editorAnswered) return Verdict.WRITING_EDITOR_EMPTY
        if (lineBoxes.isEmpty()) return Verdict.WRITING_NO_BOXES
        if (lineBoxes.none { coversLine(bounds, it) }) return Verdict.WRITING_OFF_LINE
        return if (supportsDeleteGesture) Verdict.SCRIBBLE_VIA_EDITOR else Verdict.WRITING_NO_DELETE_GESTURE
    }

    /** Both steps, for when the character boxes are already known. */
    fun classify(strokes: List<InkStroke>, context: GestureContext): InkGesture? {
        val gesture = shape(strokes, context.charHeight).gesture ?: return null
        return if (coversText(gesture, context.textBoxes)) gesture else null
    }

    /**
     * A scribble is a single stroke, at most [MAX_LONG_SIDE] character heights on its long side and
     * at least [MIN_PATH] long, that either goes back and forth along its main axis at least 3 times
     * or winds around (total turning >= 3.5 pi, not stretched) and in both cases is dense: the path
     * is long compared to its box. Direction does not matter: horizontal, vertical, diagonal, circles.
     */
    internal fun detectScribble(stroke: InkStroke, context: GestureContext): InkGesture? {
        val box = boxOf(stroke) ?: return null
        val m = metrics(stroke, context.charHeight) ?: return null
        return if (isScribbleShape(m)) InkGesture.Scribble(box) else null
    }

    fun isScribbleShape(m: ScribbleMetrics): Boolean {
        if (m.longUnits > MAX_LONG_SIDE || m.pathUnits < MIN_PATH || m.dens < MIN_DENSITY) return false
        return m.rev >= 3 || (m.turn >= MIN_TURN && m.rev >= 2 && m.asp <= MAX_ASPECT)
    }

    /** The numbers behind the shape rule, measured on the stroke resampled every [RESAMPLE_STEP] character heights. */
    class ScribbleMetrics(
        val rev: Int,
        /** Total absolute change of direction, in units of pi. */
        val turn: Float,
        /** Path length divided by (box width + box height). */
        val dens: Float,
        /** Long side divided by short side of the box. */
        val asp: Float,
        val widthUnits: Float,
        val heightUnits: Float,
        val pathUnits: Float,
    ) {
        val longUnits: Float get() = max(widthUnits, heightUnits)
    }

    fun metrics(stroke: InkStroke, unit: Float): ScribbleMetrics? {
        if (unit <= 0f || stroke.points.size < 2) return null
        val pts = resample(stroke, RESAMPLE_STEP * unit)
        val n = pts.size / 2
        if (n < 2) return null
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        var sx = 0.0; var sy = 0.0
        var path = 0f
        for (i in 0 until n) {
            val x = pts[2 * i]; val y = pts[2 * i + 1]
            l = min(l, x); r = max(r, x); t = min(t, y); b = max(b, y)
            sx += x; sy += y
            if (i > 0) path += kotlin.math.hypot(x - pts[2 * i - 2], y - pts[2 * i - 1])
        }
        val w = r - l
        val h = b - t
        val mx = sx / n
        val my = sy / n
        var sxx = 0.0; var syy = 0.0; var sxy = 0.0
        for (i in 0 until n) {
            val dx = pts[2 * i] - mx; val dy = pts[2 * i + 1] - my
            sxx += dx * dx; syy += dy * dy; sxy += dx * dy
        }
        val angle = 0.5 * kotlin.math.atan2(2 * sxy, sxx - syy)
        val c = kotlin.math.cos(angle)
        val s = kotlin.math.sin(angle)
        val proj = FloatArray(n) { ((pts[2 * it] - mx) * c + (pts[2 * it + 1] - my) * s).toFloat() }
        val rev = reversals(proj, MIN_SWING * unit)
        var turn = 0.0
        var prevAngle = 0.0
        for (i in 1 until n) {
            val a = kotlin.math.atan2((pts[2 * i + 1] - pts[2 * i - 1]).toDouble(), (pts[2 * i] - pts[2 * i - 2]).toDouble())
            if (i > 1) {
                var d = a - prevAngle
                while (d > Math.PI) d -= 2 * Math.PI
                while (d < -Math.PI) d += 2 * Math.PI
                turn += abs(d)
            }
            prevAngle = a
        }
        val shortSide = min(w, h)
        val asp = if (shortSide > 0f) max(w, h) / shortSide else Float.MAX_VALUE
        val dens = if (w + h > 0f) path / (w + h) else 0f
        return ScribbleMetrics(rev, (turn / Math.PI).toFloat(), dens, asp, w / unit, h / unit, path / unit)
    }

    /** Points every [step] of arc length, as x,y pairs; the first point is kept. */
    private fun resample(stroke: InkStroke, step: Float): FloatArray {
        val src = stroke.points
        val out = ArrayList<Float>()
        out.add(src[0].x); out.add(src[0].y)
        var cx = src[0].x
        var cy = src[0].y
        var acc = 0f
        var i = 1
        while (i < src.size) {
            val nx = src[i].x
            val ny = src[i].y
            val d = kotlin.math.hypot(nx - cx, ny - cy)
            if (d > 0f && acc + d >= step) {
                val f = (step - acc) / d
                cx += (nx - cx) * f
                cy += (ny - cy) * f
                out.add(cx); out.add(cy)
                acc = 0f
            } else {
                acc += d
                cx = nx; cy = ny
                i++
            }
        }
        return out.toFloatArray()
    }

    /** The stroke must cover a good part of a character in both directions. */
    fun overlapsText(stroke: Box, char: Box): Boolean {
        val w = min(stroke.right, char.right) - max(stroke.left, char.left)
        val h = min(stroke.bottom, char.bottom) - max(stroke.top, char.top)
        return w >= OVERLAP_FRACTION * char.width && h >= OVERLAP_FRACTION * char.height
    }

    /** Counts direction reversals of [v]; a reversal counts once the value has moved [swing] back. */
    private fun reversals(v: FloatArray, swing: Float): Int {
        var turns = 0
        var dir = 0 // +1 rising, -1 falling, 0 unknown
        var extreme = v[0]
        for (i in 1 until v.size) {
            val x = v[i]
            when (dir) {
                0 -> if (abs(x - extreme) >= swing) { dir = if (x > extreme) 1 else -1; extreme = x }
                1 -> if (x > extreme) extreme = x else if (extreme - x >= swing) { dir = -1; extreme = x; turns++ }
                else -> if (x < extreme) extreme = x else if (x - extreme >= swing) { dir = 1; extreme = x; turns++ }
            }
        }
        return turns
    }

    fun boxOf(stroke: InkStroke): Box? {
        val pts = stroke.points
        if (pts.isEmpty()) return null
        var l = Float.MAX_VALUE
        var t = Float.MAX_VALUE
        var r = -Float.MAX_VALUE
        var b = -Float.MAX_VALUE
        for (p in pts) {
            l = min(l, p.x); r = max(r, p.x)
            t = min(t, p.y); b = max(b, p.y)
        }
        return Box(l, t, r, b)
    }

    const val MIN_SWING = 0.3f
    const val RESAMPLE_STEP = 0.2f
    const val MAX_LONG_SIDE = 3.5f
    const val MIN_PATH = 2.5f
    const val MIN_DENSITY = 2.2f
    const val MIN_TURN = 3.5f
    const val MAX_ASPECT = 2.5f
    const val OVERLAP_FRACTION = 0.3f
}
