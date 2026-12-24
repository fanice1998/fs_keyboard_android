package com.fskeyboard.ime.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisibleInkTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    @Test
    fun aClearColorStaysAsItIs() {
        val blue = 0xFF1A73E8.toInt()
        assertEquals(blue, VisibleInk.of(blue, listOf(white)))
    }

    @Test
    fun everyBuiltinThemeShowsItsEffectsPatternAndLine() {
        for (theme in BuiltinTheme.values()) {
            val spec = theme.spec()
            for (night in listOf(false, true)) {
                val side = spec.side(night)
                for (back in listOf(side.key, side.background)) {
                    assertTrue("$theme $night", contrastRatio(side.effectColor, back) >= 2.0)
                }
                assertTrue("$theme $night", contrastRatio(side.patternColor, side.background) >= 2.0)
                val chrome = spec.candidateChrome(night)
                assertTrue("$theme $night", contrastRatio(chrome.line, chrome.bar) >= 2.0)
            }
        }
    }

    @Test
    fun aPaleColorKeepsItsHue() {
        val pale = 0xFFD6E6FA.toInt()
        val made = VisibleInk.of(pale, listOf(white))
        assertTrue(contrastRatio(made, white) >= VisibleInk.MIN_CONTRAST)
        assertEquals(ThemeGenerator.hslOf(pale)[0], ThemeGenerator.hslOf(made)[0], 3f)
    }

    @Test
    fun grayStaysGrayAndNothingIsImpossible() {
        val made = VisibleInk.of(0xFFF0F0F0.toInt(), listOf(white))
        assertTrue(ThemeGenerator.hslOf(made)[1] < 0.05f)
        // White and black at once leave the best there is.
        assertTrue(contrastRatio(VisibleInk.of(white, listOf(white, black)), white) > 2.0)
        assertEquals(white, VisibleInk.of(white, emptyList()))
    }
}
