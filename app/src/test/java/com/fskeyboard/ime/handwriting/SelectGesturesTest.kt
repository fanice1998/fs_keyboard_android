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

class SelectGesturesTest {
    private val unit = 40f

    // Four characters in a row, each 40 x 40: x 100..260, y 100..140.
    private val row = (0 until 4).map { Box(100f + 40f * it, 100f, 140f + 40f * it, 140f) }

    private fun stroke(vararg xy: Pair<Float, Float>) =
        InkStroke(xy.mapIndexed { i, p -> InkPoint(p.first, p.second, i * 10L) })

    private fun stroke(pts: List<Pair<Float, Float>>) = stroke(*pts.toTypedArray())

    /** An ellipse drawn once round, ending a little past where it started. */
    private fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float): InkStroke {
        val pts = (0..40).map { i ->
            val a = 2.0 * PI * i / 40 * 1.02 - PI / 2
            (cx + rx * cos(a)).toFloat() to (cy + ry * sin(a)).toFloat()
        }
        return stroke(pts)
    }

    private fun line(x0: Float, x1: Float, y: Float, wobble: Float = 2f): InkStroke =
        stroke((0..20).map { i -> (x0 + (x1 - x0) * i / 20f) to (y + if (i % 2 == 0) wobble else -wobble) })

    private fun decide(s: InkStroke, boxes: List<Box> = row, cursor: Box? = null): SelectDecision {
        val kind = SelectGestures.shape(listOf(s), unit) ?: return SelectDecision(null, emptyList(), "形狀不是")
        return SelectGestures.decide(s, kind, unit, boxes, cursor)
    }

    // --- circle ---

    @Test
    fun circleAroundTwoCharactersSelectsThem() {
        val d = decide(ellipse(140f, 120f, 40f, 32f))
        assertEquals(SelectKind.CIRCLE, d.kind)
        assertEquals(listOf(0, 1), d.indices)
    }

    @Test
    fun circleAroundOneCharacterSelectsIt() {
        val d = decide(ellipse(120f, 120f, 28f, 28f))
        assertEquals(listOf(0), d.indices)
    }

    @Test
    fun circleInEmptySpaceIsWriting() {
        assertFalse(decide(ellipse(500f, 400f, 30f, 30f)).isSelect)
    }

    @Test
    fun smallOverTheTextIsALetterNotACircle() {
        // an "o" smaller than the character it sits on
        assertFalse(decide(ellipse(120f, 120f, 10f, 10f)).isSelect)
    }

    @Test
    fun squareKouInEmptySpaceIsWriting() {
        val kou = stroke(500f to 400f, 540f to 400f, 540f to 440f, 500f to 440f, 500f to 402f)
        assertFalse(decide(kou).isSelect)
    }

    @Test
    fun circleNextToTextWithoutTheCentreIsWriting() {
        // right beside the last character, enclosing no centre
        assertFalse(decide(ellipse(285f, 120f, 20f, 30f)).isSelect)
    }

    // --- underline ---

    @Test
    fun underlineUnderTwoCharactersSelectsThem() {
        val d = decide(line(100f, 178f, 152f))
        assertEquals(SelectKind.UNDERLINE, d.kind)
        assertEquals(listOf(0, 1), d.indices)
    }

    @Test
    fun underlineTouchingTheBottomEdgeCounts() {
        assertEquals(listOf(2), decide(line(180f, 220f, 141f)).indices)
    }

    @Test
    fun lineUnderTheRowWithCursorOnTheNextLineIsWriting() {
        // 一 written right under the row, where the cursor already waits on the next line
        val nextLine = Box(100f, 145f, 100f, 185f)
        assertFalse(decide(line(100f, 140f, 152f), row, nextLine).isSelect)
    }

    @Test
    fun underlineWithCursorOnTheSameLineOrNoNextLineSelects() {
        val sameLine = Box(260f, 100f, 260f, 140f)
        assertEquals(listOf(0, 1), decide(line(100f, 178f, 152f), row, sameLine).indices)
        assertEquals(listOf(0, 1), decide(line(100f, 178f, 152f), row, null).indices)
    }

    @Test
    fun lineThroughTheMiddleIsNotAnUnderline() {
        assertFalse(decide(line(100f, 180f, 120f)).isSelect)
    }

    @Test
    fun lineTooFarBelowIsWriting() {
        assertFalse(decide(line(100f, 180f, 200f)).isSelect)
    }

    @Test
    fun lineAboveTheTextIsWriting() {
        assertFalse(decide(line(100f, 180f, 80f)).isSelect)
    }

    @Test
    fun shortLineIsWriting() {
        assertFalse(decide(line(110f, 125f, 152f)).isSelect)
    }

    @Test
    fun slantedLineIsNotAnUnderline() {
        val slanted = stroke(100f to 142f, 190f to 175f)
        assertNull(SelectGestures.shape(listOf(slanted), unit))
    }

    // --- writing in empty space and letters ---

    private val blank = listOf(Box(700f, 700f, 740f, 740f))

    private val writing = mapOf(
        "一" to line(500f, 540f, 400f),
        "人" to stroke(520f to 400f, 505f to 440f, 520f to 400f, 540f to 440f),
        "八" to stroke(510f to 400f, 500f to 440f, 520f to 420f, 540f to 440f),
        "入" to stroke(505f to 405f, 520f to 405f, 510f to 440f, 520f to 420f, 540f to 440f),
        "乙" to stroke(500f to 400f, 540f to 400f, 505f to 425f, 535f to 425f, 520f to 445f, 540f to 440f),
        "丨" to stroke(520f to 400f, 521f to 420f, 520f to 440f),
        "l" to stroke(520f to 400f, 521f to 420f, 520f to 440f),
        "v" to stroke(500f to 405f, 520f to 440f, 540f to 405f),
        "L" to stroke(500f to 400f, 500f to 440f, 540f to 440f),
        "J" to stroke(540f to 400f, 540f to 435f, 520f to 445f, 505f to 435f),
        "o" to ellipse(520f, 420f, 20f, 20f),
        "口" to stroke(500f to 400f, 540f to 400f, 540f to 440f, 500f to 440f, 500f to 402f),
        "〇" to ellipse(520f, 420f, 20f, 22f),
    )

    @Test
    fun lettersAndCharactersInEmptySpaceAreWriting() {
        for ((name, s) in writing) {
            assertFalse("$name with no text", decide(s, emptyList()).isSelect)
            assertFalse("$name away from the text", decide(s, blank).isSelect)
        }
    }

    @Test
    fun oneStrokeShapesOfLettersAreNotCirclesOrLines() {
        for (name in listOf("人", "八", "入", "乙", "丨", "l", "v", "L", "J")) {
            assertNull(name, SelectGestures.shape(listOf(writing.getValue(name)), unit))
        }
    }

    @Test
    fun twoStrokeCharactersOverTextAreWriting() {
        // 人 and 八 as two strokes, drawn over the characters
        val stroke1 = stroke(120f to 100f, 105f to 140f)
        val stroke2 = stroke(118f to 115f, 135f to 140f)
        assertNull(SelectGestures.shape(listOf(stroke1, stroke2), unit))
        val other = line(120f, 150f, 120f)
        assertNull(SelectGestures.shape(listOf(other, other), unit))
    }

    @Test
    fun oneStrokeCharactersOverTextAreNotSelections() {
        for (name in listOf("人", "八", "入", "乙", "丨", "v", "L", "J")) {
            assertFalse(name, decide(writing.getValue(name), row).isSelect)
        }
    }

    // --- other gestures ---

    @Test
    fun selectionsAreNotScribbles() {
        val circle = ellipse(140f, 120f, 40f, 32f)
        val underline = line(100f, 178f, 152f)
        assertNull(InkGestures.shape(listOf(circle), unit).gesture)
        assertNull(InkGestures.shape(listOf(underline), unit).gesture)
    }

    @Test
    fun scribblesAreNotSelections() {
        // back and forth over the first two characters, as in InkGesturesTest
        val pts = ArrayList<Pair<Float, Float>>()
        val legs = 5
        for (i in 0..legs) {
            val x = if (i % 2 == 0) 100f else 180f
            val y = 110f + 20f * i / legs
            pts.add(x to y)
            if (i < legs) pts.add(140f to y + 20f * 0.5f / legs)
        }
        val s = stroke(pts)
        assertTrue(InkGestures.shape(listOf(s), unit).gesture != null)
        assertNull(SelectGestures.shape(listOf(s), unit))
    }
}
