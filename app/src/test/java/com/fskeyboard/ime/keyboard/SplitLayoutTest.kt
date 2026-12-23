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

    private fun allLayouts(): List<List<KeyRow>> = listOf(
        KeyboardLayouts.rows(KeyboardMode.ZHUYIN, split = true),
        KeyboardLayouts.rows(KeyboardMode.LATIN, split = true),
        KeyboardLayouts.rows(KeyboardMode.ZHUYIN, zhuyinComputerLayout = true, split = true),
        KeyboardLayouts.rows(KeyboardMode.SYMBOLS, base = KeyboardMode.ZHUYIN, split = true),
        KeyboardLayouts.rows(KeyboardMode.SYMBOLS, base = KeyboardMode.LATIN, split = true),
        KeyboardLayouts.rows(KeyboardMode.SYMBOLS_MORE, base = KeyboardMode.ZHUYIN, split = true),
        KeyboardLayouts.rows(KeyboardMode.SYMBOLS_MORE, base = KeyboardMode.LATIN, split = true),
    )

    @Test
    fun deleteBorderLeansTowardEnter() {
        val m = SplitLayout.metrics(795f, 384f, rows = 5, density = 1f)
        for (rows in allLayouts()) {
            val row = rows.last()
            val delete = row.keys.size - 2
            val enter = row.keys.size - 1
            assertEquals(KeyAction.Backspace, row.keys[delete].action)
            val cell = m.zhuyinCell * row.splitScale
            val border = SplitLayout.right(row, delete, m)
            assertEquals(border + SplitLayout.DELETE_REACH * cell, SplitLayout.hitRight(row, delete, m), 0.001f)
            assertEquals(SplitLayout.hitRight(row, delete, m), SplitLayout.hitLeft(row, enter, m), 0.001f)
            // A point 0.1 cell past the old border is Delete, 0.3 cell past it is Enter.
            assertTrue(border + 0.1f * cell < SplitLayout.hitRight(row, delete, m))
            assertTrue(border + 0.3f * cell >= SplitLayout.hitLeft(row, enter, m))
            assertTrue(SplitLayout.hitRight(row, enter, m) - SplitLayout.hitLeft(row, enter, m) >= 40f)
        }
    }

    @Test
    fun otherKeysTouchWhereTheyDraw() {
        val m = SplitLayout.metrics(795f, 384f, rows = 5, density = 1f)
        for (rows in allLayouts()) {
            for ((r, row) in rows.withIndex()) {
                for (index in row.keys.indices) {
                    val isPair = r == rows.lastIndex && index >= row.keys.size - 2
                    if (isPair) continue
                    assertEquals(SplitLayout.left(row, index, m), SplitLayout.hitLeft(row, index, m), 0f)
                    assertEquals(SplitLayout.right(row, index, m), SplitLayout.hitRight(row, index, m), 0f)
                }
            }
        }
        for (rows in allLayouts()) {
            val row = rows.last()
            val delete = row.keys.size - 2
            assertEquals(SplitLayout.left(row, delete, m), SplitLayout.hitLeft(row, delete, m), 0f)
            assertEquals(SplitLayout.right(row, row.keys.size - 1, m), SplitLayout.hitRight(row, row.keys.size - 1, m), 0f)
        }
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
