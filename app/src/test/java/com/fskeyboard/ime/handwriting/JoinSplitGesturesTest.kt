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

class JoinSplitGesturesTest {
    private val unit = 40f

    // "ab cd": five characters 20 wide, 40 tall, x 100..200, y 100..140. Index 2 is the space (x 140..160).
    private val row = (0 until 5).map { Box(100f + 20f * it, 100f, 120f + 20f * it, 140f) }
    private val spaces = listOf(false, false, true, false, false)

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

    private fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float): InkStroke =
        stroke((0..40).map { i ->
            val a = 2.0 * PI * i / 40 * 1.02 - PI / 2
            (cx + rx * cos(a)).toFloat() to (cy + ry * sin(a)).toFloat()
        })

    /** A short vertical line at [x]. */
    private fun line(x: Float, top: Float = 104f, bottom: Float = 136f) = poly(x to top, x to bottom)

    /** A ∪ bowl (parabola) from x0 to x1, ends at [top], bottom at [bottom]. */
    private fun bowl(x0: Float = 136f, x1: Float = 164f, top: Float = 126f, bottom: Float = 138f): InkStroke =
        stroke((0..20).map { i ->
            val t = i / 20f
            (x0 + (x1 - x0) * t) to (top + (bottom - top) * (1f - (1f - 2f * t) * (1f - 2f * t)))
        })

    private fun split(s: InkStroke, boxes: List<Box> = row, sp: List<Boolean> = spaces) =
        JoinSplitGestures.decideSplit(s, unit, boxes, sp)

    private fun join(s: InkStroke, boxes: List<Box> = row, sp: List<Boolean> = spaces) =
        JoinSplitGestures.decideJoin(s, unit, boxes, sp)

    // --- split ---

    @Test
    fun lineBetweenTwoLettersSplits() {
        val d = split(line(120f))
        assertTrue(d.reason, d.isGesture)
        assertEquals(0, d.index)
        assertEquals(3, split(line(180f)).index)
    }

    @Test
    fun lineOnAChineseSeamIsWriting() {
        val chinese = "中文字符號".map { JoinSplitGestures.isLatinLetterOrDigit(it) }
        val d = JoinSplitGestures.decideSplit(line(120f), unit, row, List(5) { false }, chinese)
        assertFalse(d.reason, d.isGesture)
    }

    @Test
    fun lineOnAnEnglishSeamSplits() {
        val english = "ab1cd".map { JoinSplitGestures.isLatinLetterOrDigit(it) }
        val d = JoinSplitGestures.decideSplit(line(120f), unit, row, List(5) { false }, english)
        assertTrue(d.reason, d.isGesture)
        assertEquals(0, d.index)
    }

    @Test
    fun lineDrawnUpwardAlsoSplits() {
        assertTrue(split(line(120f, top = 136f, bottom = 104f)).isGesture)
    }

    @Test
    fun lineOnASeamNextToASpaceIsWriting() {
        assertFalse(split(line(140f)).isGesture)
        assertFalse(split(line(160f)).isGesture)
    }

    @Test
    fun lineInTheMiddleOfALetterIsWriting() {
        assertFalse(split(line(110f)).isGesture)
    }

    @Test
    fun lineInEmptySpaceIsWriting() {
        assertFalse(split(line(500f)).isGesture) // beside the text, same height
        assertFalse(split(line(120f, top = 404f, bottom = 436f)).isGesture) // below the text
    }

    @Test
    fun tooShortOrTooLongLineIsWriting() {
        assertFalse(split(line(120f, top = 112f, bottom = 128f)).isGesture) // 0.4 row height
        assertFalse(split(line(120f, top = 80f, bottom = 150f)).isGesture) // 1.75 row heights
    }

    @Test
    fun tiltedLineStillSplitsButFlatOrSlantedOnesDoNot() {
        assertTrue(split(poly(122f to 104f, 118f to 136f)).isGesture)
        assertFalse(JoinSplitGestures.splitShapeOf(poly(100f to 104f, 130f to 136f), unit))
        assertFalse(JoinSplitGestures.splitShapeOf(poly(100f to 120f, 140f to 120f), unit))
    }

    @Test
    fun splitNeedsTwoCharacters() {
        assertFalse(split(line(120f), listOf(row[0]), listOf(false)).isGesture)
    }

    // --- join ---

    @Test
    fun bowlOverASpaceJoins() {
        val d = join(bowl())
        assertTrue(d.reason, d.isGesture)
        assertEquals(2, d.index)
    }

    @Test
    fun bowlNotOverTheSpaceIsWriting() {
        assertFalse(join(bowl(106f, 134f)).isGesture) // between a and b: no space there
        assertFalse(join(bowl(166f, 194f)).isGesture)
    }

    @Test
    fun bowlTooNarrowTooWideOrTooHighIsWriting() {
        assertFalse(join(bowl(144f, 156f, top = 130f)).isGesture) // narrower than the space
        assertFalse(join(bowl(100f, 200f, top = 118f, bottom = 138f)).isGesture) // 5 character widths
        assertFalse(join(bowl(136f, 164f, top = 66f, bottom = 78f)).isGesture) // far above the row
    }

    @Test
    fun bowlInEmptySpaceIsWriting() {
        assertFalse(join(bowl(436f, 464f, top = 426f, bottom = 438f)).isGesture)
    }

    // --- writing stays writing ---

    private fun assertNotAGesture(s: InkStroke) {
        assertFalse("split shape", JoinSplitGestures.splitShapeOf(s, unit) && split(s).isGesture)
        assertFalse("join shape", JoinSplitGestures.joinShapeOf(s, unit) && join(s).isGesture)
    }

    @Test
    fun lettersAndStrokesWrittenOverTheSpaceAreNotGestures() {
        assertNotAGesture(poly(136f to 120f, 164f to 120f)) // 一
        assertNotAGesture(poly(150f to 100f, 150f to 138f)) // 丨 l I (a vertical line, but not on a seam)
        assertNotAGesture(ellipse(150f, 120f, 15f, 18f)) // o
        assertNotAGesture(poly(136f to 105f, 150f to 138f, 164f to 105f)) // v
        assertNotAGesture(poly(136f to 100f, 136f to 138f, 164f to 138f)) // L
        assertNotAGesture(poly(164f to 100f, 164f to 130f, 150f to 138f, 138f to 128f)) // J
        assertNotAGesture(poly(136f to 105f, 164f to 105f, 140f to 138f, 164f to 138f)) // 乙
        assertNotAGesture(poly(136f to 126f, 136f to 138f, 164f to 138f, 164f to 126f)) // 凵
    }

    @Test
    fun oneStrokeUWithItsRightStemIsNotABowl() {
        // u: down, round the bottom, up, then down the stem.
        val pts = ArrayList<Pair<Float, Float>>()
        for (i in 0..10) pts.add(136f to 110f + 2.4f * i)
        for (i in 1..10) {
            val a = PI * i / 10
            pts.add((150f - 14f * cos(a)).toFloat() to (134f + 4f * sin(a)).toFloat())
        }
        for (i in 1..10) pts.add(164f to 134f - 2.4f * i)
        for (i in 1..10) pts.add(164f to 110f + 2.8f * i)
        assertFalse(JoinSplitGestures.joinShapeOf(stroke(pts), unit))
    }

    @Test
    fun vShapeIsNotABowl() {
        assertFalse(JoinSplitGestures.joinShapeOf(poly(136f to 126f, 150f to 138f, 164f to 126f), unit))
    }

    @Test
    fun twoStrokeRenAndBaAreNeverGestures() {
        val ren = listOf(poly(150f to 105f, 135f to 138f), poly(145f to 120f, 165f to 138f))
        val ba = listOf(poly(142f to 108f, 135f to 138f), poly(158f to 108f, 168f to 138f))
        for (s in listOf(ren, ba)) {
            assertFalse(JoinSplitGestures.splitShape(s, unit))
            assertFalse(JoinSplitGestures.joinShape(s, unit))
        }
    }

    // --- not confused with the other gestures ---

    @Test
    fun lineAndBowlAreNotTheOtherGestures() {
        for (s in listOf(line(120f), bowl())) {
            assertNull(SelectGestures.shapeOf(s, unit))
            assertNull(InkGestures.shape(listOf(s), unit).gesture)
            assertFalse(InsertGestures.shapeOf(s, unit))
            assertFalse(NewlineGestures.shapeOf(s, unit))
            assertFalse(StrikeGestures.shapeOf(s, unit))
        }
    }

    @Test
    fun otherGesturesAreNotLinesOrBowls() {
        val strike = poly(100f to 120f, 140f to 120f)
        val caret = poly(165f to 138f, 180f to 112f, 195f to 138f)
        val newline = poly(180f to 102f, 180f to 138f, 150f to 138f)
        for (s in listOf(strike, caret, newline, ellipse(180f, 120f, 40f, 32f))) {
            assertFalse(JoinSplitGestures.splitShapeOf(s, unit))
            assertFalse(JoinSplitGestures.joinShapeOf(s, unit))
        }
    }

    // --- boxes with text offsets ---

    @Test
    fun editorApiBoxesGiveTheRightOffsets() {
        val bounds = TextBounds(TextBounds.SUCCESS, row, listOf(5, 6, 7, 8, 9))
        val chars = bounds.positioned().entries.sortedBy { it.key }.map { EstimatedChar(it.key, it.key + 1, it.value) }
        val boxes = chars.map { it.box }
        assertEquals(6, chars[split(line(120f), boxes).index].end)
        assertEquals(7, chars[join(bowl(), boxes).index].start)
    }
}
