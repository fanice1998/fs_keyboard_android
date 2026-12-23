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
        /** Set when the editor's own character boxes decided: what to hand to `DeleteGesture` (screen coordinates). */
        val deleteArea: Box? = null,
    ) : InkGesture

    /**
     * A circle around characters or an underline under them: select those characters.
     * Either [area] (screen coordinates, for the editor's `SelectGesture`) or the text range
     * [start, end) (for `setSelection`) is set, depending on where the character boxes came from;
     * with neither, only the ink is cleared.
     */
    data class Select(
        override val bounds: Box,
        val kind: SelectKind,
        val area: Box? = null,
        val start: Int = -1,
        val end: Int = -1,
    ) : InkGesture

    /** A ∧ between two characters: put the cursor at text offset [position]; -1 means only clear the ink. */
    data class Insert(
        override val bounds: Box,
        val position: Int = -1,
    ) : InkGesture

    /** A ┘ between two characters: break the line at text offset [position]; -1 means only clear the ink. */
    data class Newline(
        override val bounds: Box,
        val position: Int = -1,
    ) : InkGesture

    /** A short vertical line between two characters: put a space at text offset [position]; -1 means only clear the ink. */
    data class Split(
        override val bounds: Box,
        val position: Int = -1,
    ) : InkGesture

    /** A ∪ over a space: remove the space at text offsets [start, end); -1 means only clear the ink. */
    data class Join(
        override val bounds: Box,
        val start: Int = -1,
        val end: Int = -1,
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
        val shaped = m.rev >= 3 || (m.turn >= MIN_TURN && m.rev >= 2 && m.asp <= MAX_ASPECT)
        // Joined-up handwriting mixes strokes in all directions; a scribble keeps to one axis,
        // keeps circling one way, or just goes back and forth very many times.
        return shaped && (max(m.axial, m.curl) >= MIN_AXIS_OR_CURL || m.rev >= MANY_REVERSALS)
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
        /** Axis alignment of the path, 0..1: near 1 when it keeps going back and forth along one axis. */
        val axial: Float = 0f,
        /** How consistently the path turns one way, 0..1: near 1 when it keeps circling. */
        val curl: Float = 0f,
    ) {
        val longUnits: Float get() = max(widthUnits, heightUnits)
    }

    fun metrics(stroke: InkStroke, unit: Float): ScribbleMetrics? {
        if (unit <= 0f || stroke.points.size < 2) return null
        val raw = boxOf(stroke) ?: return null
        val long = max(raw.width, raw.height)
        // The character height can be far off, so the long side of the stroke caps the step and swing.
        val step = min(RESAMPLE_STEP * unit, long / 12f)
        val swing = min(MIN_SWING * unit, 0.35f * long)
        if (step <= 0f) return null
        val pts = resample(stroke, step)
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
        val rev = reversals(proj, swing)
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
        val (axial, curl) = axialAndCurl(resample(stroke, FINE_STEP * unit))
        return ScribbleMetrics(rev, (turn / Math.PI).toFloat(), dens, asp, w / unit, h / unit, path / unit, axial, curl)
    }

    /** [axial] and [curl] of a resampled path (x,y pairs); see [ScribbleMetrics]. */
    private fun axialAndCurl(pts: FloatArray): Pair<Float, Float> {
        val n = pts.size / 2
        if (n < 3) return 0f to 0f
        var cs = 0.0; var sn = 0.0
        var segs = 0
        var sum = 0.0; var sumAbs = 0.0; var sumKept = 0.0
        var prev = 0.0
        for (i in 1 until n) {
            val dx = (pts[2 * i] - pts[2 * i - 2]).toDouble()
            val dy = (pts[2 * i + 1] - pts[2 * i - 1]).toDouble()
            if (dx == 0.0 && dy == 0.0) continue
            val a = kotlin.math.atan2(dy, dx)
            cs += kotlin.math.cos(2 * a); sn += kotlin.math.sin(2 * a)
            if (segs > 0) {
                var d = a - prev
                while (d > Math.PI) d -= 2 * Math.PI
                while (d < -Math.PI) d += 2 * Math.PI
                sumAbs += abs(d)
                if (abs(d) < FOLD_BACK) sumKept += d
            }
            segs++
            prev = a
        }
        if (segs == 0) return 0f to 0f
        val axial = (kotlin.math.hypot(cs, sn) / segs).toFloat()
        val curl = if (sumAbs > 0.0) (abs(sumKept) / sumAbs).toFloat() else 0f
        return axial to curl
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

    /**
     * The stroke clearly covers a character: at least [OVERLAP_FRACTION] of its height vertically, and
     * horizontally either half of the character's width or most of the stroke's own width lying
     * inside it (a narrow vertical scribble over a single character).
     */
    fun overlapsText(stroke: Box, char: Box): Boolean = overlapRatios(stroke, char).let { (h, v) ->
        v >= OVERLAP_FRACTION && (h >= MIN_CHAR_COVER || inkInside(stroke, char) >= MIN_INK_INSIDE)
    }

    /** Horizontal share of the character's width and vertical share of its height that the stroke covers. */
    fun overlapRatios(stroke: Box, char: Box): Pair<Float, Float> {
        val w = min(stroke.right, char.right) - max(stroke.left, char.left)
        val h = min(stroke.bottom, char.bottom) - max(stroke.top, char.top)
        if (char.width <= 0f || char.height <= 0f) return 0f to 0f
        return (w / char.width) to (h / char.height)
    }

    /** The share of the stroke's width that lies inside the character's horizontal span. */
    fun inkInside(stroke: Box, char: Box): Float {
        val w = min(stroke.right, char.right) - max(stroke.left, char.left)
        return if (stroke.width > 0f) w / stroke.width else if (w >= 0f) 1f else 0f
    }

    /** The middle half of [box] in both directions: a range that selects just this one character. */
    fun core(box: Box): Box {
        val dx = box.width / 4f
        val dy = box.height / 4f
        return Box(box.left + dx, box.top + dy, box.right - dx, box.bottom - dy)
    }

    fun union(boxes: List<Box>): Box = Box(
        boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom },
    )

    /** The median of the positive [values] (0 when there are none): one bad source cannot drag it far. */
    fun medianUnit(values: List<Float>): Float {
        val v = values.filter { it > 0f }.sorted()
        if (v.isEmpty()) return 0f
        return if (v.size % 2 == 1) v[v.size / 2] else (v[v.size / 2 - 1] + v[v.size / 2]) / 2f
    }

    /** The stroke as unit-height coordinates relative to its box's top-left, 2 decimals, at most [max] points. */
    fun inkTrace(stroke: InkStroke, unit: Float, max: Int = 64): String {
        val box = boxOf(stroke) ?: return ""
        val pts = stroke.points
        if (unit <= 0f || pts.isEmpty()) return ""
        val idx = if (pts.size <= max) pts.indices.toList() else (0 until max).map { it * (pts.size - 1) / (max - 1) }
        return idx.joinToString(" ") {
            "%.2f,%.2f".format(java.util.Locale.US, (pts[it].x - box.left) / unit, (pts[it].y - box.top) / unit)
        }
    }

    /** At most this many characters may be deleted: the stroke's width in average character widths. */
    fun maxDeleteCount(strokeWidth: Float, avgCharWidth: Float): Int =
        if (avgCharWidth <= 0f) 1 else max(1, kotlin.math.round(strokeWidth / avgCharWidth + 0.3f).toInt())

    /**
     * The indices of [chars] to delete for [stroke] (chars in reading order): those it clearly covers,
     * and when that is more than [maxDeleteCount] allows, only the best-covered connected run of that length.
     */
    fun selectCovered(stroke: Box, chars: List<Box>): List<Int> {
        val hit = chars.indices.filter { overlapsText(stroke, chars[it]) }
        if (hit.isEmpty()) return hit
        val avg = chars.map { it.width }.average().toFloat()
        val cap = maxDeleteCount(stroke.width, avg)
        if (hit.size <= cap) return hit
        // Runs of neighbours; keep the window of [cap] neighbours with the most overlap.
        fun share(i: Int) = max(0f, min(stroke.right, chars[i].right) - max(stroke.left, chars[i].left))
        var best = emptyList<Int>()
        var bestScore = -1f
        for (a in hit.indices) {
            val window = ArrayList<Int>()
            var k = a
            while (k < hit.size && window.size < cap && (window.isEmpty() || hit[k] == window.last() + 1)) {
                window.add(hit[k]); k++
            }
            val score = window.sumOf { share(it).toDouble() }.toFloat()
            if (score > bestScore) { bestScore = score; best = window }
        }
        return best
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
    const val MIN_CHAR_COVER = 0.5f
    const val MIN_INK_INSIDE = 0.7f
    const val FINE_STEP = 0.1f
    private val FOLD_BACK = 150.0 * Math.PI / 180.0
    const val MIN_AXIS_OR_CURL = 0.3f
    const val MANY_REVERSALS = 6
}
