package com.fskeyboard.ime.emoji

import com.fskeyboard.ime.keyboard.EnterChoice
import com.fskeyboard.ime.keyboard.KeySpec
import com.fskeyboard.ime.keyboard.KeyboardHeight
import com.fskeyboard.ime.keyboard.KeyboardLayouts
import com.fskeyboard.ime.keyboard.KeyboardMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiKeyboardTest {
    @Test
    fun emptyHistoryOpensOnTheFirstCatalogCategory() {
        assertEquals(1, emojiOpeningCategory(historyEmpty = true, categoryCount = 11))
        assertEquals(1, emojiOpeningCategory(historyEmpty = true, categoryCount = 2))
    }

    @Test
    fun historyOpensFirstWhenItHasEmoji() {
        assertEquals(0, emojiOpeningCategory(historyEmpty = false, categoryCount = 11))
        assertEquals(0, emojiOpeningCategory(historyEmpty = false, categoryCount = 1))
    }

    @Test
    fun emptyHistoryStaysPutWhenThereIsNoCatalogCategory() {
        assertEquals(0, emojiOpeningCategory(historyEmpty = true, categoryCount = 1))
        assertEquals(0, emojiOpeningCategory(historyEmpty = true, categoryCount = 0))
    }

    @Test
    fun returnKeyNamesTheLetterKeyboardItGoesBackTo() {
        assertEquals("ABC", emojiReturnLabel(KeyboardMode.LATIN))
        assertEquals("注", emojiReturnLabel(KeyboardMode.ZHUYIN))
        assertEquals("返回", emojiReturnLabel(KeyboardMode.HANDWRITING))
        for (mode in KeyboardMode.values()) {
            if (mode == KeyboardMode.LATIN || mode == KeyboardMode.HANDWRITING) continue
            assertEquals(mode.name, "注", emojiReturnLabel(mode))
        }
    }

    @Test
    fun heightMatchesTheLetterKeyAreaAtTheSameRowHeight() {
        val density = 2.75f
        val rowDp = 52
        val zhuyinRows = KeyboardLayouts.rows(KeyboardMode.ZHUYIN).size
        val latinRows = KeyboardLayouts.rows(KeyboardMode.LATIN).size
        assertEquals(KeyboardHeight.FALLBACK_ROW_COUNT, zhuyinRows)
        assertEquals(zhuyinRows, latinRows)
        assertEquals(
            KeyboardHeight.keyAreaHeightPx(zhuyinRows, rowDp, density),
            emojiKeyboardHeightPx(rowDp, density),
        )
        assertEquals(
            KeyboardHeight.keyAreaHeightPx(zhuyinRows, KeyboardHeight.MIN_ROW_DP, density),
            emojiKeyboardHeightPx(KeyboardHeight.MIN_ROW_DP, density),
        )
        assertTrue(
            emojiKeyboardHeightPx(KeyboardHeight.MAX_ROW_DP, density) >
                emojiKeyboardHeightPx(KeyboardHeight.MIN_ROW_DP, density),
        )
    }

    @Test
    fun theKeyRowIsOneRowOfTheKeyboardItReplaces() {
        assertEquals(104, emojiKeyRowPx(520, landscape = false))
        assertEquals(100, emojiKeyRowPx(400, landscape = true))
        fun width(keys: List<KeySpec>) = keys.sumOf { it.weight.toDouble() }
        val row = KeyboardLayouts.emojiRow(KeyboardMode.ZHUYIN, "注", EnterChoice())
        val zhuyin = KeyboardLayouts.rows(KeyboardMode.ZHUYIN).last().keys
        assertEquals(width(zhuyin), width(row), 0.001)
        assertEquals(zhuyin.last(), row.last())
    }

    @Test
    fun eightEmojiAcrossAndMoreOnlyWhereThereIsRoom() {
        assertEquals(8, emojiColumns(720, 2f))
        assertEquals(8, emojiColumns(960, 2f))
        assertEquals(17, emojiColumns(1560, 2f))
    }
}
