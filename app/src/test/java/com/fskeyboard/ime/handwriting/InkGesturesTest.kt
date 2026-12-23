package com.fskeyboard.ime.handwriting

import com.fskeyboard.ime.ink.InkPoint
import com.fskeyboard.ime.ink.InkStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InkGesturesTest {
    private val unit = 40f

    // Two characters, each 40 x 40, at x 100..140 and 140..180.
    private val text = listOf(Box(100f, 100f, 140f, 140f), Box(140f, 100f, 180f, 140f))
    private val context = GestureContext(unit, text)

    private fun stroke(vararg xy: Pair<Float, Float>) =
        InkStroke(xy.mapIndexed { i, p -> InkPoint(p.first, p.second, i * 10L) })

    /** A zigzag between x0 and x1 with [legs] horizontal passes, drifting down by [drift] in total. */
    private fun zigzag(x0: Float, x1: Float, y: Float, legs: Int, drift: Float): InkStroke {
        val pts = ArrayList<Pair<Float, Float>>()
        for (i in 0..legs) {
            val x = if (i % 2 == 0) x0 else x1
            pts.add(x to y + drift * i / legs)
            if (i < legs) pts.add((x + (if (i % 2 == 0) x1 else x0)) / 2f to y + drift * (i + 0.5f) / legs)
        }
        return stroke(*pts.toTypedArray())
    }

    @Test
    fun scribbleOverTextIsDetected() {
        val s = zigzag(100f, 180f, 110f, legs = 5, drift = 20f)
        val g = InkGestures.classify(listOf(s), context)
        assertTrue(g is InkGesture.Scribble)
        assertEquals(100f, g!!.bounds.left, 0.01f)
        assertEquals(180f, g.bounds.right, 0.01f)
    }

    @Test
    fun scribbleInEmptySpaceIsWriting() {
        val s = zigzag(400f, 480f, 110f, legs = 5, drift = 20f)
        assertNull(InkGestures.classify(listOf(s), context))
    }

    @Test
    fun scribbleWithNoKnownTextIsWriting() {
        val s = zigzag(100f, 180f, 110f, legs = 5, drift = 20f)
        assertNull(InkGestures.classify(listOf(s), GestureContext(unit, emptyList())))
    }

    @Test
    fun twoStrokesAreWriting() {
        val s = zigzag(100f, 180f, 110f, legs = 5, drift = 20f)
        assertNull(InkGestures.classify(listOf(s, s), context))
    }

    @Test
    fun tooBigIsWriting() {
        val s = zigzag(100f, 180f, 0f, legs = 5, drift = 160f) // 4 char heights tall
        assertNull(InkGestures.classify(listOf(s), context))
    }

    @Test
    fun tallScribbleIsDetectedNow() {
        // 2 char heights tall: the old horizontal-only rule refused it, the new rule accepts it.
        val s = zigzag(100f, 180f, 60f, legs = 5, drift = 80f)
        assertTrue(InkGestures.classify(listOf(s), context) is InkGesture.Scribble)
    }

    @Test
    fun tooFewTurnsIsWriting() {
        val s = zigzag(100f, 180f, 110f, legs = 2, drift = 10f) // 1 reversal
        assertNull(InkGestures.classify(listOf(s), context))
    }

    @Test
    fun straightLineIsWriting() {
        val s = stroke(100f to 120f, 140f to 120f, 180f to 120f)
        assertNull(InkGestures.classify(listOf(s), context))
    }

    @Test
    fun threeStrokesOfSanAreWriting() {
        val a = stroke(105f to 105f, 135f to 105f)
        val b = stroke(108f to 120f, 132f to 120f)
        val c = stroke(102f to 135f, 138f to 135f)
        assertNull(InkGestures.classify(listOf(a, b, c), context))
    }

    @Test
    fun oneStrokeSanZigzagIsWriting() {
        // 三 as one cursive stroke: right, back down-left, right, back down-left, right. Along its main
        // axis (the diagonal) it never turns back, so there is no back-and-forth.
        val s = stroke(
            105f to 105f, 135f to 108f,
            108f to 120f, 132f to 123f,
            102f to 135f, 138f to 138f,
        )
        assertNull(InkGestures.classify(listOf(s), context))
    }

    @Test
    fun wobblyScribbleOverOneCharacterIsDetected() {
        // Over one 40 x 40 character, 8 passes drifting down 30: a drifting single-character scribble
        // is a scribble now (it was writing under the old height-to-width rule).
        val s = zigzag(102f, 138f, 100f, legs = 8, drift = 30f)
        assertTrue(InkGestures.classify(listOf(s), context) is InkGesture.Scribble)
    }

    @Test
    fun steadyScribbleOverOneCharacterIsDetected() {
        // Same, but drifting only 20: ratio 0.56 <= 0.8.
        val s = zigzag(102f, 138f, 100f, legs = 8, drift = 20f)
        assertTrue(InkGestures.classify(listOf(s), context) is InkGesture.Scribble)
    }

    @Test
    fun shapeAloneNeedsNoText() {
        val s = zigzag(400f, 480f, 110f, legs = 5, drift = 20f)
        val shape = InkGestures.shape(listOf(s), unit)
        assertTrue(shape.gesture is InkGesture.Scribble)
        assertTrue(shape.metrics!!.rev >= 3)
        assertTrue(!InkGestures.coversText(shape.gesture!!, text))
    }

    private val area = Box(100f, 100f, 200f, 130f)
    private val coveredChar = Box(120f, 100f, 150f, 130f)
    private val farChar = Box(400f, 100f, 430f, 130f)
    private val line = Box(0f, 90f, 500f, 140f)

    @Test
    fun decideCharBoxCoveredIsScribble() {
        val v = InkGestures.decide(area, listOf(coveredChar), true, listOf(line), true)
        assertEquals(InkGestures.Verdict.SCRIBBLE, v)
    }

    @Test
    fun decideCharBoxNotCoveredIsWritingEvenOnLine() {
        // The character boxes already say there is no text there; the line box is not consulted.
        val v = InkGestures.decide(area, listOf(farChar), true, listOf(line), true)
        assertEquals(InkGestures.Verdict.WRITING_NO_TEXT, v)
    }

    @Test
    fun decideEditorSaysEmptyIsWriting() {
        val v = InkGestures.decide(area, emptyList(), true, listOf(line), true)
        assertEquals(InkGestures.Verdict.WRITING_EDITOR_EMPTY, v)
    }

    @Test
    fun decideLineWithDeleteGestureGoesToEditor() {
        val v = InkGestures.decide(area, emptyList(), false, listOf(line), true)
        assertEquals(InkGestures.Verdict.SCRIBBLE_VIA_EDITOR, v)
    }

    @Test
    fun decideLineWithoutDeleteGestureIsWriting() {
        val v = InkGestures.decide(area, emptyList(), false, listOf(line), false)
        assertEquals(InkGestures.Verdict.WRITING_NO_DELETE_GESTURE, v)
    }

    @Test
    fun decideNoBoxesAtAllIsWriting() {
        val v = InkGestures.decide(area, emptyList(), false, emptyList(), true)
        assertEquals(InkGestures.Verdict.WRITING_NO_BOXES, v)
    }

    @Test
    fun decideOffLineIsWriting() {
        val v = InkGestures.decide(area, emptyList(), false, listOf(Box(0f, 300f, 500f, 340f)), true)
        assertEquals(InkGestures.Verdict.WRITING_OFF_LINE, v)
    }

    @Test
    fun shapeSaysWhyNot() {
        val s = zigzag(100f, 180f, 110f, legs = 2, drift = 10f)
        val shape = InkGestures.shape(listOf(s), unit)
        assertNull(shape.gesture)
        assertTrue(shape.reason.isNotEmpty())
    }

    @Test
    fun zhiIsWriting() {
        // 之: dot, then a hooked stroke with one sweep back and a long tail.
        val s = stroke(
            120f to 102f, 124f to 108f,
            108f to 114f, 130f to 116f, 118f to 128f,
            110f to 136f, 138f to 138f,
        )
        assertNull(InkGestures.classify(listOf(s), context))
    }

    @Test
    fun scribbleBoxMustOverlapACharacter() {
        // Above the line of text: wide and flat, but 80 px over the characters.
        val s = zigzag(100f, 180f, 10f, legs = 5, drift = 20f)
        assertNull(InkGestures.classify(listOf(s), context))
    }
}
