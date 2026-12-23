package com.fskeyboard.ime.handwriting

import com.fskeyboard.ime.ink.InkPoint
import com.fskeyboard.ime.ink.InkStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class NewlineGesturesTest {
    private val unit = 40f

    // Four characters in a row, each 40 x 40: x 100..260, y 100..140. Seams at x = 140, 180, 220.
    private val row = (0 until 4).map { Box(100f + 40f * it, 100f, 140f + 40f * it, 140f) }

    private fun stroke(pts: List<Pair<Float, Float>>) =
        InkStroke(pts.mapIndexed { i, p -> InkPoint(p.first, p.second, i * 10L) })

    private fun poly(vararg corners: Pair<Float, Float>): InkStroke {
        val pts = ArrayList<Pair<Float, Float>>()
        for (k in 0 until corners.size - 1) {
            for (i in 0 until 10) {
                val f = i / 10f
                pts.add((corners[k].first + (corners[k + 1].first - corners[k].first) * f) to
                    (corners[k].second + (corners[k + 1].second - corners[k].second) * f))
            }
        }
        pts.add(corners.last())
        return stroke(pts)
    }

    /** ┘ starting at (x, topY): down to bottomY, then left by [span]. */
    private fun mark(x: Float, topY: Float = 102f, bottomY: Float = 138f, span: Float = 30f) =
        poly(x to topY, x to bottomY, (x - span) to bottomY)

    private fun decide(s: InkStroke, boxes: List<Box> = row) = NewlineGestures.decide(s, unit, boxes)

    private fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float): InkStroke =
        stroke((0..40).map { i ->
            val a = 2.0 * PI * i / 40 * 1.02 - PI / 2
            (cx + rx * cos(a)).toFloat() to (cy + ry * sin(a)).toFloat()
        })

    // --- the gesture ---

    @Test
    fun markAtASeamBreaksThere() {
        val d = decide(mark(180f))
        assertTrue(d.reason, d.isNewline)
        assertEquals(1, d.after)
    }

    @Test
    fun markPicksTheNearestSeam() {
        assertEquals(0, decide(mark(143f)).after)
        assertEquals(2, decide(mark(218f)).after)
    }

    @Test
    fun slightlyTiltedMarkStillCounts() {
        val d = decide(poly(182f to 102f, 178f to 138f, 146f to 135f))
        assertTrue(d.reason, d.isNewline)
    }

    @Test
    fun markShapeIsRecognisedWithoutText() {
        assertTrue(NewlineGestures.shape(listOf(mark(180f)), unit))
    }

    // --- not on text, wrong place, wrong size ---

    @Test
    fun markInEmptySpaceIsWriting() {
        assertFalse(decide(mark(500f, topY = 402f, bottomY = 438f)).isNewline)
    }

    @Test
    fun markFarFromAnySeamIsWriting() {
        assertFalse(decide(mark(160f)).isNewline)
    }

    @Test
    fun markStartingAboveTheRowIsWriting() {
        assertFalse(decide(mark(180f, topY = 40f, bottomY = 76f)).isNewline)
    }

    @Test
    fun shortDownStrokeIsWriting() {
        assertFalse(decide(mark(180f, topY = 118f, bottomY = 132f)).isNewline)
    }

    @Test
    fun shortLeftStrokeIsWriting() {
        assertFalse(decide(mark(180f, span = 14f)).isNewline)
    }

    // --- angle ---

    @Test
    fun obtuseOrAcuteCornerIsNotAMark() {
        // Wide open (about 135 degrees) and sharp (about 45 degrees).
        assertFalse(NewlineGestures.shapeOf(poly(180f to 102f, 180f to 130f, 150f to 150f), unit))
        assertFalse(NewlineGestures.shapeOf(poly(180f to 102f, 180f to 138f, 160f to 112f), unit))
    }

    // --- one stroke only ---

    @Test
    fun twoStrokesAreNeverAMark() {
        val two = listOf(poly(180f to 102f, 180f to 138f), poly(180f to 138f, 150f to 138f))
        assertFalse(NewlineGestures.shape(two, unit))
    }

    // --- writing over text stays writing ---

    private fun assertWriting(s: InkStroke) {
        assertFalse("shape", NewlineGestures.shapeOf(s, unit))
        assertFalse(decide(s).isNewline)
    }

    @Test
    fun commonLettersAndStrokesAreNotMarks() {
        assertWriting(poly(150f to 120f, 210f to 120f)) // 一
        assertWriting(poly(180f to 100f, 180f to 138f)) // 丨
        assertWriting(ellipse(180f, 120f, 15f, 18f)) // o
        assertWriting(poly(160f to 105f, 180f to 138f, 200f to 105f)) // v
        assertWriting(poly(165f to 100f, 165f to 138f, 195f to 138f)) // L / 乚: down then RIGHT
        assertWriting(poly(195f to 100f, 195f to 130f, 180f to 138f, 168f to 128f)) // J
        assertWriting(poly(160f to 105f, 195f to 105f, 165f to 138f, 195f to 138f)) // 乙 / Z-like
    }

    @Test
    fun smoothJHookIsNotAMark() {
        // A J whose bottom is a round hook: down, curving left and up.
        val pts = ArrayList<Pair<Float, Float>>()
        for (i in 0..10) pts.add(195f to 100f + 2.5f * i)
        for (i in 1..10) {
            val a = PI * i / 10
            pts.add((180f + 15f * cos(a)).toFloat() to (125f + 12f * sin(a)).toFloat())
        }
        assertWriting(stroke(pts))
    }

    @Test
    fun twoStrokeRenAndBaAreWriting() {
        val ren = listOf(poly(180f to 105f, 165f to 138f), poly(175f to 120f, 195f to 138f))
        val ba = listOf(poly(172f to 108f, 165f to 138f), poly(188f to 108f, 198f to 138f))
        val ru = listOf(poly(170f to 105f, 180f to 125f, 190f to 138f), poly(178f to 112f, 165f to 138f))
        for (s in listOf(ren, ba, ru)) assertFalse(NewlineGestures.shape(s, unit))
    }

    // --- not confused with the other gestures ---

    @Test
    fun markIsNotScribbleSelectOrInsert() {
        val m = mark(180f)
        assertNull(SelectGestures.shapeOf(m, unit))
        assertNull(InkGestures.shape(listOf(m), unit).gesture)
        assertFalse(InsertGestures.shapeOf(m, unit))
    }

    @Test
    fun caretAndLinesAreNotMarks() {
        val caret = poly(165f to 138f, 180f to 112f, 195f to 138f)
        assertFalse(NewlineGestures.shapeOf(caret, unit))
        assertFalse(NewlineGestures.shapeOf(ellipse(180f, 120f, 40f, 32f), unit))
        assertFalse(NewlineGestures.shapeOf(poly(120f to 146f, 240f to 146f), unit))
    }

    // --- boxes with text offsets ---

    @Test
    fun editorApiBoxesGiveTheRightOffset() {
        val bounds = TextBounds(TextBounds.SUCCESS, row, listOf(5, 6, 7, 8))
        val chars = bounds.positioned().entries.sortedBy { it.key }.map { EstimatedChar(it.key, it.key + 1, it.value) }
        val d = NewlineGestures.decide(mark(180f), unit, chars.map { it.box })
        assertTrue(d.reason, d.isNewline)
        assertEquals(7, chars[d.after].end)
    }
}
