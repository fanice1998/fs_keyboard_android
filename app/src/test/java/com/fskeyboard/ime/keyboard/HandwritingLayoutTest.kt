package com.fskeyboard.ime.keyboard

import com.fskeyboard.ime.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandwritingLayoutTest {
    private fun units(row: KeyRow) = row.leading + row.trailing + row.keys.sumOf { it.weight.toDouble() }.toFloat()

    /** Left and right edge of the key with [action], as a share of its row. */
    private fun span(row: KeyRow, action: KeyAction): Pair<Float, Float> {
        val index = row.keys.indexOfFirst { it.action == action }
        val left = row.leading + row.keys.take(index).sumOf { it.weight.toDouble() }.toFloat()
        return left / units(row) to (left + row.keys[index].weight) / units(row)
    }

    @Test
    fun theSymbolPagesHaveNoHandwritingKey() {
        for (mode in listOf(KeyboardMode.SYMBOLS, KeyboardMode.SYMBOLS_MORE)) {
            for (base in listOf(KeyboardMode.ZHUYIN, KeyboardMode.LATIN)) for (split in listOf(false, true)) {
                val keys = KeyboardLayouts.rows(mode, base = base, split = split).flatMap { it.keys }
                assertFalse(keys.any { it.label == "手寫" || it.action == KeyAction.SetMode(KeyboardMode.HANDWRITING) })
            }
        }
    }

    @Test
    fun theSymbolPagesReturnToHandwritingWhenOpenedThere() {
        for (mode in listOf(KeyboardMode.SYMBOLS, KeyboardMode.SYMBOLS_MORE)) for (split in listOf(false, true)) {
            val keys = KeyboardLayouts
                .rows(mode, base = KeyboardMode.LATIN, split = split, home = KeyboardMode.HANDWRITING)
                .flatMap { it.keys }
            assertEquals(KeyAction.SetMode(KeyboardMode.HANDWRITING), keys.first { it.words == R.string.key_back }.action)
            assertFalse(keys.any { it.label == "ABC" || it.label == "注音" })
        }
        val page = KeyboardLayouts.rows(KeyboardMode.SYMBOLS, base = KeyboardMode.LATIN, home = KeyboardMode.HANDWRITING)
        assertTrue(page.flatMap { it.keys }.any { it.label == "「" })
    }

    @Test
    fun portraitKeepsTheKeysWhereZhuyinHasThem() {
        val zhuyin = KeyboardLayouts.rows(KeyboardMode.ZHUYIN)
        val writing = KeyboardLayouts.rows(KeyboardMode.HANDWRITING)
        assertEquals(zhuyin.size, writing.size)
        for (action in listOf(KeyAction.SetMode(KeyboardMode.SYMBOLS), KeyAction.NextKeyboard, KeyAction.Enter)) {
            val old = span(zhuyin.last(), action)
            val new = span(writing.last(), action)
            assertEquals("$action", old.first, new.first, 0.001f)
            assertEquals("$action", old.second, new.second, 0.001f)
        }
        // Delete is wider here, and covers the place it has in zhuyin.
        val old = span(zhuyin[3], KeyAction.Backspace)
        val new = span(writing[3], KeyAction.Backspace)
        assertEquals(old.second, new.second, 0.001f)
        assertTrue(new.first < old.first)
    }

    @Test
    fun theRowsBesideTheWritingAreaLeaveTheSameBlank() {
        val rows = KeyboardLayouts.rows(KeyboardMode.HANDWRITING).take(KeyboardLayouts.WRITING_ROWS)
        val blank = rows.map { it.leading / units(it) }
        blank.forEach { assertEquals(blank.first(), it, 0.0001f) }
        assertEquals("，。？！、：", rows.dropLast(1).flatMap { it.keys }.joinToString("") { it.label })
    }

    @Test
    fun landscapeKeepsTheKeysWhereZhuyinHasThem() {
        val zhuyin = KeyboardLayouts.rows(KeyboardMode.ZHUYIN, split = true).last()
        val rows = KeyboardLayouts.rows(KeyboardMode.HANDWRITING, split = true)
        val writing = rows.last()
        assertEquals(4, rows.size)
        for (action in listOf(
            KeyAction.SetMode(KeyboardMode.SYMBOLS), KeyAction.NextKeyboard, KeyAction.Backspace, KeyAction.Enter,
        )) {
            val old = zhuyin.keys.indexOfFirst { it.action == action }
            val new = writing.keys.indexOfFirst { it.action == action }
            assertEquals("$action", zhuyin.splitX[old], writing.splitX[new], 0.0001f)
            assertEquals("$action", zhuyin.splitW[old], writing.splitW[new], 0.0001f)
        }
        val m = SplitLayout.metrics(832f, 384f, rows.size, 1f)
        val (left, right) = checkNotNull(SplitLayout.blank(rows, m))
        assertEquals(m.edge + 2f * m.zhuyinCell, left, 0.01f)
        assertEquals(832f - m.edge - 3.5f * m.zhuyinCell, right, 0.01f)
    }

    @Test
    fun handwritingHasEveryKeyAKeyboardNeeds() {
        for (split in listOf(false, true)) {
            val keys = KeyboardLayouts.rows(KeyboardMode.HANDWRITING, split = split).flatMap { it.keys }
            val actions = keys.map { it.action }
            for (needed in listOf(
                KeyAction.NextKeyboard, KeyAction.ClearInk, KeyAction.Space, KeyAction.Backspace, KeyAction.Enter,
                KeyAction.SetMode(KeyboardMode.SYMBOLS), KeyAction.Character('，'), KeyAction.Character('。'),
            )) assertEquals("$needed", 1, actions.count { it == needed })
            assertEquals(KeyAction.KeyboardList, keys.first { it.icon == KeyIcon.GLOBE }.secondary)
        }
    }
}
