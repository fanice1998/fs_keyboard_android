package com.fskeyboard.ime.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class LatinEdgeReachTest {
    @Test
    fun firstKeyTakesLeadingBlankAndLastKeyTakesTrailingBlank() {
        val first = LatinEdgeReach.hit(0, 9, 20f, 60f, 20f, 20f)
        assertEquals(0f, first.first, 0f)
        assertEquals(60f, first.second, 0f)
        val last = LatinEdgeReach.hit(8, 9, 300f, 340f, 20f, 20f)
        assertEquals(300f, last.first, 0f)
        assertEquals(360f, last.second, 0f)
    }

    @Test
    fun middleKeysAndRowsWithoutBlankStayPut() {
        val middle = LatinEdgeReach.hit(4, 9, 100f, 140f, 20f, 20f)
        assertEquals(100f, middle.first, 0f)
        assertEquals(140f, middle.second, 0f)
        val flush = LatinEdgeReach.hit(0, 10, 3f, 40f, 0f, 0f)
        assertEquals(3f, flush.first, 0f)
        assertEquals(40f, flush.second, 0f)
    }
}
