package com.fskeyboard.ime.keyboard

import com.fskeyboard.ime.emoji.panelHeightPx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LandscapeHeightTest {
    @Test
    fun centeredRowsFollowTheSetting() {
        for (setting in listOf(32f, 40f, 46f)) {
            assertEquals(setting, SplitLayout.rowDp(384f, 5, true, setting), 0.001f)
        }
    }

    @Test
    fun centeredRowsAreCappedAtSixtyTwoPercent() {
        assertEquals(47.616f, SplitLayout.rowDp(384f, 5, true, 48f), 0.001f)
        assertTrue(5 * SplitLayout.rowDp(320f, 5, true, 48f) <= 320f * 0.62f + 0.001f)
    }

    @Test
    fun numberPadIsFourDpLower() {
        assertEquals(36f, SplitLayout.rowDp(384f, 5, false, 40f), 0.001f)
        assertEquals(44f, SplitLayout.rowDp(600f, 4, false, 48f), 0.001f)
        assertEquals(28f, SplitLayout.rowDp(200f, 5, false, 48f), 0.001f)
    }

    @Test
    fun panelIsKeyAreaMinusCandidateBar() {
        assertEquals(160f, SplitLayout.panelDp(384f, 40f), 0.001f)
        assertEquals(140f, SplitLayout.panelDp(200f, 32f), 0.001f)
    }

    @Test
    fun panelPixelsKeepPortraitUnchanged() {
        assertEquals(
            KeyboardHeight.keyAreaHeightPx(5, 42, 2f),
            panelHeightPx(false, 42, 48, 768, 2f),
        )
        assertEquals(320, panelHeightPx(true, 42, 40, 768, 2f))
    }

    @Test
    fun landscapeSettingIsClamped() {
        assertEquals(40, KeyboardHeight.DEFAULT_LANDSCAPE_ROW_DP)
        assertEquals(32, KeyboardHeight.clampLandscape(10))
        assertEquals(48, KeyboardHeight.clampLandscape(90))
        assertEquals(100, KeyboardHeight.landscapePercent(40))
    }
}
