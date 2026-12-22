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
    data class Scribble(override val bounds: Box) : InkGesture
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
 * else is writing. The caller runs this when the commit timer fires, so a second stroke written
 * before that always makes the first one writing.
 *
 * To add a gesture: add a case to [InkGesture], write one `(InkStroke, GestureContext) -> InkGesture?`
 * function and add it to [detectors].
 */
internal object InkGestures {
    private val detectors: List<(InkStroke, GestureContext) -> InkGesture?> = listOf(::detectScribble)

    fun classify(strokes: List<InkStroke>, context: GestureContext): InkGesture? {
        if (strokes.size != 1 || context.charHeight <= 0f) return null
        val stroke = strokes[0]
        if (stroke.points.size < 2) return null
        val box = boxOf(stroke) ?: return null
        if (context.textBoxes.none { overlapsText(box, it) }) return null
        for (detect in detectors) detect(stroke, context)?.let { return it }
        return null
    }

    /**
     * A scribble turns around horizontally at least [MIN_TURNS] times, each swing at least
     * [MIN_SWING] character heights long, stays within [MAX_HEIGHT] character heights, is wider
     * than tall (so a cursive 三 is not one) and its path is long compared to its width.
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
    const val MAX_HEIGHT_TO_WIDTH = 0.8f
    const val MIN_PATH_TO_WIDTH = 3f
    const val OVERLAP_FRACTION = 0.3f
}
