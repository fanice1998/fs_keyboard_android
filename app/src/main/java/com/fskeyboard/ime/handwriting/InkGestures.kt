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
    data class Scribble(override val bounds: Box, val viaEditor: Boolean = false) : InkGesture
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
        val widthUnits: Float = 0f,
        val heightUnits: Float = 0f,
        val turns: Int = 0,
        val pathRatio: Float = 0f,
    )

    /** Step 1: does a single stroke look like a gesture, ignoring what is under it? [unit] is a character height. */
    fun shape(strokes: List<InkStroke>, unit: Float): Shape {
        if (strokes.size != 1) return Shape(null, "形狀：筆畫數 ${strokes.size} != 1")
        if (unit <= 0f) return Shape(null, "形狀：不知道字高")
        val stroke = strokes[0]
        if (stroke.points.size < 2) return Shape(null, "形狀：點太少")
        val box = boxOf(stroke) ?: return Shape(null, "形狀：沒有外框")
        val path = pathLength(stroke)
        val turns = horizontalTurns(stroke, MIN_SWING * unit)
        val wu = box.width / unit
        val hu = box.height / unit
        val ratio = if (box.width > 0f) path / box.width else 0f
        fun no(reason: String) = Shape(null, reason, wu, hu, turns, ratio)
        for (detect in detectors) {
            detect(stroke, GestureContext(unit, emptyList()))?.let { return Shape(it, "形狀：像塗鴉", wu, hu, turns, ratio) }
        }
        return when {
            box.height > MAX_HEIGHT * unit -> no("形狀：太高")
            box.width < MIN_SWING * unit -> no("形狀：太窄")
            box.height > MAX_HEIGHT_TO_WIDTH * box.width -> no("形狀：高寬比太大")
            path < MIN_PATH_TO_WIDTH * box.width -> no("形狀：路徑長度比 < $MIN_PATH_TO_WIDTH")
            else -> no("形狀：轉向 $turns < $MIN_TURNS")
        }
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

    /** Both steps, for when the character boxes are already known. */
    fun classify(strokes: List<InkStroke>, context: GestureContext): InkGesture? {
        val gesture = shape(strokes, context.charHeight).gesture ?: return null
        return if (coversText(gesture, context.textBoxes)) gesture else null
    }

    /**
     * A scribble turns around horizontally at least [MIN_TURNS] times, each swing at least
     * [MIN_SWING] character heights long, stays within [MAX_HEIGHT] character heights, is not much
     * taller than wide (so a cursive 三 is not one) and its path is long compared to its width.
     */
    internal fun detectScribble(stroke: InkStroke, context: GestureContext): InkGesture? {
        val box = boxOf(stroke) ?: return null
        val unit = context.charHeight
        if (box.height > MAX_HEIGHT * unit) return null
        if (box.width < MIN_SWING * unit) return null
        if (box.height > MAX_HEIGHT_TO_WIDTH * box.width) return null
        if (pathLength(stroke) < MIN_PATH_TO_WIDTH * box.width) return null
        if (horizontalTurns(stroke, MIN_SWING * unit) < MIN_TURNS) return null
        return InkGesture.Scribble(box)
    }

    /** The stroke must cover a good part of a character in both directions. */
    fun overlapsText(stroke: Box, char: Box): Boolean {
        val w = min(stroke.right, char.right) - max(stroke.left, char.left)
        val h = min(stroke.bottom, char.bottom) - max(stroke.top, char.top)
        return w >= OVERLAP_FRACTION * char.width && h >= OVERLAP_FRACTION * char.height
    }

    /** Counts direction reversals in x; a reversal counts once the pen has moved [swing] back. */
    private fun horizontalTurns(stroke: InkStroke, swing: Float): Int {
        val pts = stroke.points
        var turns = 0
        var dir = 0 // +1 moving right, -1 moving left, 0 unknown
        var extreme = pts[0].x // furthest x in the current direction
        for (i in 1 until pts.size) {
            val x = pts[i].x
            when (dir) {
                0 -> {
                    if (abs(x - extreme) >= swing) {
                        dir = if (x > extreme) 1 else -1
                        extreme = x
                    }
                }
                1 -> {
                    if (x > extreme) extreme = x
                    else if (extreme - x >= swing) { dir = -1; extreme = x; turns++ }
                }
                else -> {
                    if (x < extreme) extreme = x
                    else if (x - extreme >= swing) { dir = 1; extreme = x; turns++ }
                }
            }
        }
        return turns
    }

    private fun pathLength(stroke: InkStroke): Float {
        var sum = 0f
        val pts = stroke.points
        for (i in 1 until pts.size) {
            val dx = pts[i].x - pts[i - 1].x
            val dy = pts[i].y - pts[i - 1].y
            sum += kotlin.math.sqrt(dx * dx + dy * dy)
        }
        return sum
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

    const val MIN_TURNS = 3
    const val MIN_SWING = 0.4f
    const val MAX_HEIGHT = 1.5f
    const val MAX_HEIGHT_TO_WIDTH = 1.0f
    const val MIN_PATH_TO_WIDTH = 3f
    const val OVERLAP_FRACTION = 0.3f
}
