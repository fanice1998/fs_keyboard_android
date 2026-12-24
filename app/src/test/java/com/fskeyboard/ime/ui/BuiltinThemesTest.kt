package com.fskeyboard.ime.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltinThemesTest {
    @Test
    fun thereAreSixAndEachIsDifferent() {
        val all = BuiltinThemes.all()
        assertEquals(6, all.size)
        assertEquals(6, all.toSet().size)
        assertEquals(6, BuiltinTheme.values().map { it.id }.toSet().size)
    }

    @Test
    fun theFirstTwoAreThePaperAndInkThemesAsTheyAre() {
        assertEquals(ThemeSpec.of(KeyboardTheme.paper()), BuiltinTheme.PAPER.spec())
        assertEquals(ThemeSpec.of(KeyboardTheme.ink()), BuiltinTheme.INK.spec())
    }

    @Test
    fun everyThemeReadsOnBothSides() {
        for (theme in BuiltinTheme.values()) {
            val spec = theme.spec()
            for (night in listOf(false, true)) {
                val side = spec.side(night)
                val samples = if (spec.shape.backgroundKind == BackgroundKind.GRADIENT) {
                    listOf(side.background, side.backgroundEnd)
                } else {
                    listOf(side.background)
                }
                assertTrue("$theme keys night=$night", ThemeLegibility.keys(spec, night, samples) >= ThemeLegibility.THRESHOLD)
                assertTrue("$theme candidates night=$night", ThemeLegibility.candidates(spec, night, samples) >= ThemeLegibility.THRESHOLD)
            }
        }
    }

    @Test
    fun everyThemeSurvivesSavingAndReading() {
        for (theme in BuiltinTheme.values()) {
            val spec = theme.spec()
            assertEquals(spec, ThemeSpec.decode(spec.encode()))
        }
    }

    @Test
    fun theWorkbookIsAGridWithKaiAndUnderlinedCandidates() {
        val spec = BuiltinTheme.WORKBOOK.spec()
        assertEquals(KeyLayout.GRID, spec.shape.keyLayout)
        assertEquals(LabelFont.KAI, spec.shape.labelFont)
        assertEquals(CandidateStyle.LINE, spec.shape.candidateStyle)
        assertNotEquals(spec.light.background, spec.dark.background)
    }

    @Test
    fun theThickCapHasCapsAYellowToneKeyAndARedEnter() {
        val spec = BuiltinTheme.THICK_CAP.spec()
        assertEquals(KeyLayout.CAP, spec.shape.keyLayout)
        assertTrue(spec.shape.toneOwn)
        assertTrue(spec.shape.enterOwn)
        assertNotEquals(spec.light.key, spec.light.toneKey)
        assertNotEquals(spec.light.keyAction, spec.light.enterKey)
    }

    @Test
    fun textOnlyHasAGradientAndSerifAndNoKeyFaces() {
        val spec = BuiltinTheme.TEXT_ONLY.spec()
        assertEquals(BackgroundKind.GRADIENT, spec.shape.backgroundKind)
        assertEquals(KeyLayout.BARE, spec.shape.keyLayout)
        assertEquals(LabelFont.SERIF, spec.shape.labelFont)
    }

    @Test
    fun matchaJoinsTheKeysAndTintsWholeKeys() {
        val spec = BuiltinTheme.MATCHA.spec()
        assertEquals(KeyLayout.JOINED, spec.shape.keyLayout)
        assertEquals(ZoneMode.KEY, spec.shape.zoneMode)
    }
}
