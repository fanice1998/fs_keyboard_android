package com.fskeyboard.ime.candidate

import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.SplitLayout
import com.fskeyboard.ime.ui.centerSlotOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CenterCandidatesTest {
    @Test
    fun landscapeGroupedModesUseCenter() {
        listOf(KeyboardMode.ZHUYIN, KeyboardMode.LATIN, KeyboardMode.SYMBOLS, KeyboardMode.SYMBOLS_MORE)
            .forEach { assertTrue("$it", usesCenterCandidates(true, it)) }
    }

    @Test
    fun landscapeOthersKeepTheBar() {
        listOf(KeyboardMode.NUMBER, KeyboardMode.EMOJI, KeyboardMode.HANDWRITING)
            .forEach { assertFalse("$it", usesCenterCandidates(true, it)) }
    }

    @Test
    fun portraitNeverUsesCenter() {
        KeyboardMode.values().forEach { assertFalse("$it", usesCenterCandidates(false, it)) }
    }

    @Test
    fun centeredRowsAre40dpOnA384Screen() {
        assertEquals(40f, SplitLayout.metrics(795f, 384f, 5, 1f, centered = true).rowHeight, 0.001f)
        assertEquals(36f, SplitLayout.metrics(795f, 384f, 5, 1f, centered = false).rowHeight, 0.001f)
    }

    @Test
    fun centeredRowsStopAt62PercentOfScreen() {
        assertEquals(37.2f, SplitLayout.metrics(795f, 300f, 5, 1f, centered = true).rowHeight, 0.001f)
    }

    @Test
    fun slotShrinksByInsetAndVanishesWhenTooNarrow() {
        assertEquals(108 to 392, centerSlotOf(100f, 400f, 8))
        assertNull(centerSlotOf(100f, 110f, 8))
    }
}
