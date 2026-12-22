package com.fskeyboard.ime.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitLayoutTest {
    @Test
    fun cellsAndRowsFollowTheWidthAndScreen() {
        val m = SplitLayout.metrics(795f, 384f, rows = 5, density = 1f)
        assertEquals(787f * 0.0585f, m.zhuyinCell, 0.001f)
        assertEquals(787f * 0.0585f * 1.2f, m.latinCell, 0.001f)
        assertEquals(36f, m.rowHeight, 0.001f)
        assertEquals(6f * m.zhuyinCell, 5f * m.latinCell, 0.001f)
    }

    @Test
    fun rowHeightShrinksOnlyWhenFiveRowsExceedHalfTheScreen() {
        assertEquals(36f, SplitLayout.metrics(795f, 384f, rows = 4, density = 1f).rowHeight, 0.001f)
        assertEquals(32f, SplitLayout.metrics(795f, 320f, rows = 5, density = 1f).rowHeight, 0.001f)
        assertEquals(28f, SplitLayout.metrics(795f, 200f, rows = 5, density = 1f).rowHeight, 0.001f)
    }

    @Test
    fun cellWidthIsClamped() {
        assertEquals(52f, SplitLayout.metrics(1200f, 384f, 5, 1f).zhuyinCell, 0.001f)
        assertEquals(34f, SplitLayout.metrics(400f, 384f, 5, 1f).zhuyinCell, 0.001f)
    }

    @Test
    fun densityScalesDpToPixels() {
        val m = SplitLayout.metrics(795f * 2f, 384f * 2f, 5, 2f)
        assertEquals(72f, m.rowHeight, 0.01f)
        assertEquals(8f, m.edge, 0.001f)
    }

    @Test
    fun narrowScreenKeepsALargeBlankBetweenTheGroups() {
        val m = SplitLayout.metrics(640f, 360f, 5, 1f)
        val rows = KeyboardLayouts.rows(KeyboardMode.ZHUYIN, split = true)
        val (left, right) = SplitLayout.blank(rows, m)!!
        assertTrue(right > left)
        assertTrue(right - left > 180f)
    }

    @Test
    fun blankIsNullWithoutGroups() {
        val m = SplitLayout.metrics(795f, 384f, 4, 1f)
        assertNull(SplitLayout.blank(KeyboardLayouts.rows(KeyboardMode.NUMBER, split = true), m))
        assertNull(SplitLayout.blank(emptyList(), m))
    }

    @Test
    fun blankCountsTheStaggerOnTheThirdRow() {
        val m = SplitLayout.metrics(795f, 384f, 5, 1f)
        val rows = KeyboardLayouts.rows(KeyboardMode.ZHUYIN, split = true)
        val (left, right) = SplitLayout.blank(rows, m)!!
        assertEquals(m.edge + 6f * m.zhuyinCell, left, 0.01f)
        assertEquals(795f - m.edge - 5.5f * m.zhuyinCell, right, 0.01f)
    }
}
