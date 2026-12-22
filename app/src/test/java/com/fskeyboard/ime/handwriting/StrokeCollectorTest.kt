package com.fskeyboard.ime.handwriting

import com.fskeyboard.ime.pen.PenAction
import com.fskeyboard.ime.pen.PenEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StrokeCollectorTest {
    private fun ev(a: PenAction, x: Float, t: Long) = PenEvent(action = a, x = x, y = 0f, timeMillis = t)

    @Test
    fun downMoveUpMakesOneStroke() {
        val c = StrokeCollector()
        c.accept(ev(PenAction.DOWN, 0f, 1))
        assertTrue(c.isDrawing)
        c.accept(ev(PenAction.MOVE, 1f, 2))
        c.accept(ev(PenAction.UP, 2f, 3))
        assertEquals(1, c.strokes.size)
        assertEquals(3, c.strokes[0].points.size)
        assertTrue(!c.isDrawing)
    }

    private fun stroke(c: StrokeCollector, x: Float, t: Long) {
        c.accept(ev(PenAction.DOWN, x, t))
        c.accept(ev(PenAction.UP, x, t + 1))
    }

    @Test
    fun removeFirstKeepsStrokesWrittenAfterwards() {
        val c = StrokeCollector()
        stroke(c, 1f, 1)
        stroke(c, 2f, 3)
        val sent = c.strokes.size // recognition is sent with two strokes
        stroke(c, 3f, 5) // written while recognizing
        c.accept(ev(PenAction.DOWN, 4f, 7)) // and one still being drawn
        c.removeFirst(sent)
        assertEquals(1, c.strokes.size)
        assertEquals(3f, c.strokes[0].points[0].x, 0f)
        assertTrue(c.isDrawing)
    }

    @Test
    fun removeFirstWithLargeCountEmptiesFinishedStrokes() {
        val c = StrokeCollector()
        stroke(c, 1f, 1)
        c.removeFirst(5)
        assertTrue(c.isEmpty)
    }

    @Test
    fun hoverAndCancelAddNothing() {
        val c = StrokeCollector()
        c.accept(ev(PenAction.HOVER_MOVE, 0f, 1))
        c.accept(ev(PenAction.DOWN, 0f, 2))
        c.accept(ev(PenAction.CANCEL, 0f, 3))
        assertTrue(c.isEmpty)
    }
}
