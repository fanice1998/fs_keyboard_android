package com.fskeyboard.ime.handwriting

import com.fskeyboard.ime.ink.InkPoint
import com.fskeyboard.ime.ink.InkStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StrikeGesturesTest {
    private val unit = 40f

    // Four characters in a row, each 40 x 40: x 100..260, y 100..140.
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

    private fun line(x1: Float, x2: Float, y: Float, dy: Float = 0f) = poly(x1 to y, x2 to (y + dy))

    private fun decide(s: InkStroke, boxes: List<Box> = row) = StrikeGestures.decide(s, unit, boxes)

    // --- the gesture ---

    @Test
    fun lineThroughTwoCharactersStrikesThem() {
        val d = decide(line(105f, 175f, 120f))
        assertTrue(d.reason, d.isStrike)
        assertEquals(listOf(0, 1), d.indices)
    }

    @Test
    fun rightToLeftWorksToo() {
        val d = decide(line(255f, 185f, 121f, dy = 2f))
        assertTrue(d.reason, d.isStrike)
        assertEquals(listOf(2, 3), d.indices)
    }

    @Test
    fun characterCoveredLessThanHalfIsKept() {
        // 100..195: covers chars 0, 1 fully and char 2 by 15/40.
        assertEquals(listOf(0, 1), decide(line(100f, 195f, 120f)).indices)
    }

    @Test
    fun slightlyTiltedLineStillCounts() {
        assertTrue(decide(line(105f, 175f, 118f, dy = 5f)).isStrike)
    }

    @Test
    fun shapeNeedsNoText() {
        assertTrue(StrikeGestures.shape(listOf(line(105f, 175f, 120f)), unit))
    }

    // --- not on text / wrong place ---

    @Test
    fun lineInEmptySpaceIsWriting() {
        assertFalse(decide(line(400f, 470f, 120f)).isStrike)
    }

    @Test
    fun lineBelowTheCharactersIsAnUnderlineNotAStrike() {
        assertFalse(decide(line(105f, 175f, 146f)).isStrike)
    }

    @Test
    fun lineAboveTheMiddleIsNotAStrike() {
        assertFalse(decide(line(105f, 175f, 105f)).isStrike)
    }

    @Test
    fun tooShortLineIsWriting() {
        // 20px over 40px wide characters: a "一" inside one character.
        assertFalse(decide(line(110f, 126f, 120f)).isStrike)
    }

    // --- not a flat single-direction line ---

    @Test
    fun scribbleBackAndForthIsNotAStrike() {
        val s = poly(105f to 118f, 175f to 120f, 105f to 122f, 175f to 124f)
        assertFalse(StrikeGestures.shape(listOf(s), unit))
        assertFalse(decide(s).isStrike)
    }

    @Test
    fun steepOrVerticalStrokesAreNotStrikes() {
        assertFalse(decide(poly(140f to 102f, 140f to 138f)).isStrike) // 丨
        assertFalse(decide(poly(105f to 102f, 175f to 138f)).isStrike) // diagonal
    }

    @Test
    fun letterShapesAreNotStrikes() {
        assertFalse(decide(poly(120f to 102f, 120f to 138f, 150f to 138f)).isStrike) // L / 乚
        assertFalse(decide(poly(120f to 102f, 140f to 138f, 160f to 102f)).isStrike) // v
        assertFalse(decide(poly(120f to 138f, 140f to 102f, 160f to 138f)).isStrike) // ∧
        assertFalse(decide(poly(150f to 102f, 150f to 138f, 120f to 138f)).isStrike) // ┘
        assertFalse(decide(poly(105f to 105f, 175f to 105f, 175f to 135f, 105f to 135f, 105f to 105f)).isStrike) // box / o
    }

    @Test
    fun twoStrokesAreNeverAStrike() {
        // 人 / 八 written over text have two strokes: the shape step refuses the group.
        assertFalse(StrikeGestures.shape(listOf(line(105f, 175f, 120f), line(105f, 175f, 125f)), unit))
    }

    @Test
    fun emptyBlankLineWriting() {
        // "一" in blank space with no characters at all.
        assertFalse(decide(line(105f, 175f, 120f), emptyList()).isStrike)
    }

    @Test
    fun characterHeightFarOffStillWorks() {
        // The unit is 3 times too big; real characters are about 13 px tall and 13 wide.
        val small = (0 until 6).map { Box(100f + 13f * it, 100f, 113f + 13f * it, 113f) }
        val s = line(101f, 140f, 106f)
        assertTrue(StrikeGestures.shape(listOf(s), 40f))
        val d = StrikeGestures.decide(s, 40f, small)
        assertTrue(d.reason, d.isStrike)
        assertEquals(listOf(0, 1, 2), d.indices)
    }

    // --- against the other gestures ---

    @Test
    fun otherGestureShapesAreNotStrikeShapes() {
        assertFalse(StrikeGestures.shape(listOf(poly(120f to 138f, 140f to 102f, 160f to 138f)), unit))
        assertFalse(StrikeGestures.shape(listOf(poly(150f to 102f, 150f to 138f, 120f to 138f)), unit))
    }
}
