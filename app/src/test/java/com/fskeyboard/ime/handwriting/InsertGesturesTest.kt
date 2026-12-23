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

class InsertGesturesTest {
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

    private fun caret(x: Float, tipY: Float = 112f, footY: Float = 138f, half: Float = 15f) =
        poly((x - half) to footY, x to tipY, (x + half) to footY)

    private fun decide(s: InkStroke, boxes: List<Box> = row) = InsertGestures.decide(s, unit, boxes)

    private fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float): InkStroke =
        stroke((0..40).map { i ->
            val a = 2.0 * PI * i / 40 * 1.02 - PI / 2
            (cx + rx * cos(a)).toFloat() to (cy + ry * sin(a)).toFloat()
        })

    // --- the gesture ---

    @Test
    fun caretBetweenTwoCharactersPicksThatSeam() {
        val d = decide(caret(180f))
        assertTrue(d.reason, d.isInsert)
        assertEquals(1, d.after)
    }

    @Test
    fun caretPicksTheNearestSeam() {
        assertEquals(0, decide(caret(143f)).after)
        assertEquals(2, decide(caret(218f)).after)
    }

    @Test
    fun feetAtTheBottomEdgeStillCount() {
        assertTrue(decide(caret(180f, footY = 146f)).isInsert)
    }

    @Test
    fun caretShapeIsRecognisedWithoutText() {
        assertTrue(InsertGestures.shape(listOf(caret(180f)), unit))
    }

    // --- not on text, wrong place, wrong size ---

    @Test
    fun caretInEmptySpaceIsWriting() {
        assertFalse(decide(caret(500f, tipY = 412f, footY = 438f)).isInsert)
    }

    @Test
    fun caretFarFromAnySeamIsWriting() {
        assertFalse(decide(caret(160f)).isInsert)
    }

    @Test
    fun caretOutsideTheRowEndsIsWriting() {
        assertFalse(decide(caret(80f)).isInsert)
        assertFalse(decide(caret(280f)).isInsert)
    }

    @Test
    fun lowTipIsWriting() {
        assertFalse(decide(caret(180f, tipY = 126f, footY = 138f)).isInsert)
    }

    @Test
    fun feetHighInTheRowIsWriting() {
        assertFalse(decide(caret(180f, tipY = 100f, footY = 117f)).isInsert)
    }

    @Test
    fun tooWideCaretIsWriting() {
        assertFalse(decide(caret(180f, half = 60f)).isInsert)
    }

    @Test
    fun tinyCaretIsWriting() {
        assertFalse(decide(caret(180f, tipY = 126f, footY = 138f, half = 4f)).isInsert)
    }

    @Test
    fun flatArchIsNotACaret() {
        assertFalse(InsertGestures.shape(listOf(poly(100f to 60f, 160f to 50f, 220f to 60f)), unit))
    }

    @Test
    fun bentLegsAreNotACaret() {
        assertFalse(InsertGestures.shape(listOf(poly(160f to 138f, 200f to 130f, 180f to 112f, 200f to 138f)), unit))
    }

    // --- one stroke only ---

    @Test
    fun twoStrokesAreNeverACaret() {
        // 人 / 八 / 入 written with two strokes.
        val ren = listOf(poly(180f to 105f, 165f to 138f), poly(175f to 120f, 195f to 138f))
        val ba = listOf(poly(172f to 108f, 165f to 138f), poly(188f to 108f, 198f to 138f))
        val ru = listOf(poly(170f to 105f, 180f to 125f, 190f to 138f), poly(178f to 112f, 165f to 138f))
        for (s in listOf(ren, ba, ru)) assertFalse(InsertGestures.shape(s, unit))
    }

    // --- writing over text stays writing ---

    private fun assertWriting(s: InkStroke) {
        assertFalse("shape", InsertGestures.shapeOf(s, unit))
        assertFalse(decide(s).isInsert)
    }

    @Test
    fun commonLettersAndStrokesAreNotCarets() {
        assertWriting(poly(150f to 120f, 210f to 120f)) // 一
        assertWriting(poly(180f to 100f, 180f to 138f)) // 丨
        assertWriting(ellipse(180f, 120f, 15f, 18f)) // o
        assertWriting(poly(160f to 105f, 180f to 138f, 200f to 105f)) // v
        assertWriting(poly(165f to 100f, 165f to 138f, 195f to 138f)) // L
        assertWriting(poly(195f to 100f, 195f to 130f, 180f to 138f, 168f to 128f)) // J
        assertWriting(poly(160f to 105f, 195f to 105f, 165f to 138f, 195f to 138f)) // 乙 / Z-like
    }

    // --- not confused with the other gestures ---

    @Test
    fun caretIsNotSelectNorScribble() {
        val c = caret(180f)
        assertNull(SelectGestures.shapeOf(c, unit))
        assertNull(InkGestures.shape(listOf(c), unit).gesture)
    }

    @Test
    fun circlesAndLinesAreNotCarets() {
        assertFalse(InsertGestures.shapeOf(ellipse(180f, 120f, 40f, 32f), unit))
        assertFalse(InsertGestures.shapeOf(poly(120f to 146f, 240f to 146f), unit))
    }

    // --- editor API boxes carry their text offset ---

    @Test
    fun textBoundsKeepEachBoxOffset() {
        val bounds = TextBounds(TextBounds.SUCCESS, row, listOf(5, 6, 7, 8))
        assertEquals(mapOf(5 to row[0], 6 to row[1], 7 to row[2], 8 to row[3]), bounds.positioned())
        assertTrue(TextBounds(TextBounds.SUCCESS, row).positioned().isEmpty())
    }

    @Test
    fun caretWithEditorApiBoxesMovesCursorToTheRightOffset() {
        // The text starts at offset 5; the editor API gave a box for each character.
        val bounds = TextBounds(TextBounds.SUCCESS, row, listOf(5, 6, 7, 8))
        val chars = bounds.positioned().entries.sortedBy { it.key }.map { EstimatedChar(it.key, it.key + 1, it.value) }
        val d = InsertGestures.decide(caret(180f), unit, chars.map { it.box })
        assertTrue(d.reason, d.isInsert)
        assertEquals(7, chars[d.after].end) // between the characters at offsets 6 and 7
    }

    @Test
    fun skippedWhitespaceKeepsTheOffsetsOfTheOthers() {
        // The character at offset 12 is a space and has no box.
        val bounds = TextBounds(TextBounds.SUCCESS, row, listOf(10, 11, 13, 14))
        val chars = bounds.positioned().entries.sortedBy { it.key }.map { EstimatedChar(it.key, it.key + 1, it.value) }
        val d = InsertGestures.decide(caret(220f), unit, chars.map { it.box })
        assertTrue(d.reason, d.isInsert)
        assertEquals(14, chars[d.after].end)
    }
}
