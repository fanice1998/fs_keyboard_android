package com.fskeyboard.ime.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardHeightTest {
    @Test
    fun defaultSitsInsideTheAdjustableRange() {
        assertTrue(KeyboardHeight.DEFAULT_ROW_DP in KeyboardHeight.MIN_ROW_DP..KeyboardHeight.MAX_ROW_DP)
        assertEquals(91, KeyboardHeight.percentOfDefault(KeyboardHeight.DEFAULT_ROW_DP))
        assertEquals(100, KeyboardHeight.percentOfDefault(KeyboardHeight.STANDARD_ROW_DP))
    }

    @Test
    fun clampKeepsASavedHeightInsideTheRange() {
        assertEquals(KeyboardHeight.MIN_ROW_DP, KeyboardHeight.clamp(1))
        assertEquals(KeyboardHeight.MAX_ROW_DP, KeyboardHeight.clamp(200))
        assertEquals(52, KeyboardHeight.clamp(52))
    }

    @Test
    fun zeroRowHeightUsesTheDefault() {
        assertEquals(KeyboardHeight.DEFAULT_ROW_DP, KeyboardHeight.rowDpOrDefault(0))
        assertEquals(KeyboardHeight.DEFAULT_ROW_DP, KeyboardHeight.rowDpOrDefault(-4))
        assertEquals(52, KeyboardHeight.rowDpOrDefault(52))
    }

    @Test
    fun emptyRowsStillReserveAKeyArea() {
        val density = 2.75f
        val height = KeyboardHeight.keyAreaHeightPx(rowCount = 0, rowDp = 0, density = density)
        val rowPx = (KeyboardHeight.DEFAULT_ROW_DP * density).toInt()
        val padPx = (6f * density).toInt()
        assertEquals(KeyboardHeight.FALLBACK_ROW_COUNT * rowPx + padPx, height)
        assertTrue(height > 0)
    }

    @Test
    fun loadedRowsMatchTheKeyboardViewFormula() {
        val density = 2.75f
        val height = KeyboardHeight.keyAreaHeightPx(rowCount = 5, rowDp = 42, density = density)
        val rowPx = (42 * density).toInt()
        val padPx = (6f * density).toInt()
        assertEquals(5 * rowPx + padPx, height)
    }
}
