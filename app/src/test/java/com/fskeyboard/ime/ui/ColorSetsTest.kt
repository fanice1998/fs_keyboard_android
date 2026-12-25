package com.fskeyboard.ime.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorSetsTest {
    private val starts = BuiltinThemes.all()

    @Test
    fun everySetReadsOnEveryThemeDayAndNight() {
        for (start in starts) for (set in ColorSet.values()) {
            assertTrue("$set", ThemeGenerator.passes(ColorSets.apply(start, set)))
        }
    }

    @Test
    fun onlyColorsAndTheGlassChange() {
        for (start in starts) for (set in ColorSet.values()) {
            val was = start.shape
            val now = ColorSets.apply(start, set).shape
            assertEquals(was.keyLayout, now.keyLayout)
            assertEquals(was.labelFont, now.labelFont)
            assertEquals(was.keyCornerDp, now.keyCornerDp)
            assertEquals(was.candidateStyle, now.candidateStyle)
            assertEquals(was.animation, now.animation)
            assertEquals(was.keySound, now.keySound)
            assertEquals(was.sidePaddingDp, now.sidePaddingDp)
            assertEquals(was.bottomPaddingDp, now.bottomPaddingDp)
        }
    }

    @Test
    fun theSetInUseIsMarkedAndNoOther() {
        for (start in starts) {
            for (set in ColorSet.values()) assertFalse("$set", ColorSets.isOn(start, set))
            for (set in ColorSet.values()) {
                val worn = ColorSets.apply(start, set)
                assertEquals("twice is once", worn, ColorSets.apply(worn, set))
                assertEquals(listOf(set), ColorSet.values().filter { ColorSets.isOn(worn, it) })
            }
        }
    }

    @Test
    fun theOrderTheSetsWereTriedInDoesNotMatter() {
        val straight = ColorSets.apply(starts.first(), ColorSet.BERRY)
        val round = ColorSet.values().fold(starts.first()) { spec, set -> ColorSets.apply(spec, set) }
        assertEquals(straight, ColorSets.apply(round, ColorSet.BERRY))
    }

    @Test
    fun theGlassStaysClearEnoughToSee() {
        for (set in ColorSet.values()) {
            val spec = ColorSets.apply(starts.first(), set)
            assertTrue("$set ${spec.shape.keyThroughPercent}", spec.shape.keyThroughPercent >= 20)
        }
    }
}
