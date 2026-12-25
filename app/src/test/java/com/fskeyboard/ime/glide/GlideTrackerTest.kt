package com.fskeyboard.ime.glide

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlideTrackerTest {
    private var now = 1000L

    /** Keys are 100 pixels wide. */
    private fun zhuyin() = GlideTracker(100f, 50f, 50f, now, pauseMs = 140)
    private fun english() = GlideTracker(100f, 50f, 50f, now, onSpaceBar = { _, y -> y > 400f })

    /** Straight on to a place, 10 pixels every 5 milliseconds. */
    private fun GlideTracker.goTo(x: Float, y: Float) {
        val fromX = x(count - 1)
        val fromY = y(count - 1)
        val steps = (maxOf(kotlin.math.abs(x - fromX), kotlin.math.abs(y - fromY)) / 10).toInt()
        for (step in 1..steps) {
            now += 5
            move(fromX + (x - fromX) * step / steps, fromY + (y - fromY) * step / steps, now)
        }
    }

    @Test
    fun aFingerDrawsOnceItIsClearlyOffItsKey() {
        val track = zhuyin()
        track.move(90f, 50f, now)
        assertFalse(track.gliding)
        // Far enough, but keys are higher than wide: this is still the same key.
        track.move(50f, 125f, now, leftKey = false)
        assertFalse(track.gliding)
        track.move(125f, 50f, now)
        assertTrue(track.gliding)
        // The way from the start counts too.
        assertEquals(Spot(0.5f, 0.5f), track.path().first)
    }

    @Test
    fun aRestIsAPauseWhenItIsLongEnough() {
        val track = zhuyin()
        track.goTo(300f, 50f)
        now += 100
        assertFalse(track.rest(now))
        now += 60
        assertTrue(track.rest(now))
        assertFalse("said once", track.rest(now + 50))
        track.goTo(600f, 50f)
        track.path().let { path -> assertEquals(3f, path.x[path.pauses.single()], 0.11f) }
        assertEquals(1, track.marks.size)
    }

    @Test
    fun theTimeOfTheEventsDecidesWhatAPauseIs() {
        // Nobody called rest: the main thread was busy.
        val slow = zhuyin()
        slow.goTo(300f, 50f)
        now += 200
        slow.goTo(600f, 50f)
        assertEquals(1, slow.path().pauses.size)
        // The timer ran because the next event was late, not the finger.
        val late = zhuyin()
        late.goTo(300f, 50f)
        assertTrue(late.rest(now + 150))
        late.goTo(600f, 50f)
        assertArrayEquals(IntArray(0), late.path().pauses)
    }

    @Test
    fun tremblingIsStillARestAndTwoCloseTogetherAreOne() {
        val track = zhuyin()
        track.goTo(360f, 50f)
        now += 500
        assertTrue(track.rest(now))
        track.goTo(400f, 50f)
        val length = track.path().length
        repeat(50) {
            now += 10
            track.move(400f + it % 3, 50f + it % 2, now)
        }
        assertEquals(length, track.path().length, 0.01f)
        assertFalse(track.rest(now))
        assertEquals(1, track.path().pauses.size)
    }

    @Test
    fun anEnglishGlideIsCutAtTheSpaceBar() {
        val track = english()
        track.goTo(300f, 50f)
        now += 500
        assertFalse("a rest says nothing in English", track.rest(now))
        assertNull(track.restDue())
        var words = 0
        var first: GlideTracker.Word? = null
        for (y in 60..450 step 10) {
            now += 5
            track.move(300f, y.toFloat(), now)
            track.finishedWord?.let { words++; first = it }
        }
        assertEquals(1, words)
        assertFalse(first!!.fromSpace)
        assertTrue(first!!.toSpace)
        // Along the space bar nothing is drawn.
        track.goTo(600f, 450f)
        assertNull(track.word())
        track.goTo(600f, 100f)
        val second = requireNotNull(track.word())
        assertTrue(second.fromSpace)
        assertFalse(second.toSpace)
        assertEquals(6f, second.path.first.x, 0.11f)
        assertNotNull(track.marks.single())
    }

    @Test
    fun goingBackToTheFirstKeyMeansNothing() {
        val track = zhuyin()
        track.goTo(150f, 50f)
        track.goTo(60f, 50f)
        assertTrue(track.path().comesBack(1.3f))
        track.goTo(400f, 50f)
        assertFalse(track.path().comesBack(1.3f))
        track.goTo(60f, 50f)
        assertFalse(track.path().comesBack(1.3f))
    }
}
