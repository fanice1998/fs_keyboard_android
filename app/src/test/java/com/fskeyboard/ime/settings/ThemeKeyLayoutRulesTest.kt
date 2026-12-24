package com.fskeyboard.ime.settings

import com.fskeyboard.ime.ui.KeyBorderStyle
import com.fskeyboard.ime.ui.KeyLayout
import com.fskeyboard.ime.ui.KeyboardTheme
import com.fskeyboard.ime.ui.ThemeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeKeyLayoutRulesTest {
    private val paper = ThemeSpec.of(KeyboardTheme.paper())

    private fun shapeOf(layout: KeyLayout) = paper.shape.copy(keyLayout = layout, keyBorderStyle = KeyBorderStyle.FULL)

    private fun all(layout: KeyLayout): Set<ThemeItem> {
        val shape = shapeOf(layout)
        return ThemeSection.values().flatMap { ThemeEditorRules.items(it, shape) }.toSet()
    }

    @Test
    fun cornerAndGapAreHiddenForGridAndBare() {
        for (layout in listOf(KeyLayout.GRID, KeyLayout.BARE)) {
            val items = all(layout)
            for (hidden in listOf(ThemeItem.KEY_CORNER, ThemeItem.KEY_CORNER_KIND, ThemeItem.KEY_GAP_X, ThemeItem.KEY_GAP_Y)) {
                assertFalse("$layout $hidden", hidden in items)
            }
        }
        for (layout in listOf(KeyLayout.SPLIT, KeyLayout.JOINED, KeyLayout.CAP)) {
            assertTrue(ThemeItem.KEY_CORNER in all(layout))
            assertTrue(ThemeItem.KEY_GAP_X in all(layout))
        }
    }

    @Test
    fun depthRowsFollowTheLayout() {
        assertEquals(setOf(ThemeItem.KEY_SHADOW, ThemeItem.KEY_GLOSS), depth(KeyLayout.SPLIT))
        assertEquals(setOf(ThemeItem.KEY_SHADOW), depth(KeyLayout.JOINED))
        assertEquals(setOf(ThemeItem.CAP_DEPTH, ThemeItem.KEY_SHADOW, ThemeItem.KEY_GLOSS), depth(KeyLayout.CAP))
        assertTrue(depth(KeyLayout.GRID).isEmpty())
        assertTrue(depth(KeyLayout.BARE).isEmpty())
    }

    private fun depth(layout: KeyLayout): Set<ThemeItem> =
        ThemeEditorRules.items(ThemeSection.KEYS_DEPTH, shapeOf(layout)).toSet()

    @Test
    fun theDepthSmallCategoryDisappearsWhenItHasNoRows() {
        val sections = ThemeEditorRules.sections(ThemeTab.KEYS, shapeOf(KeyLayout.GRID))
        assertFalse(ThemeSection.KEYS_DEPTH in sections)
    }

    @Test
    fun toneShapeOnlyForSplitAndCap() {
        assertTrue(ThemeItem.TONE_PILL in all(KeyLayout.SPLIT))
        assertTrue(ThemeItem.TONE_PILL in all(KeyLayout.CAP))
        assertFalse(ThemeItem.TONE_PILL in all(KeyLayout.JOINED))
        assertFalse(ThemeItem.TONE_PILL in all(KeyLayout.GRID))
        assertFalse(ThemeItem.TONE_PILL in all(KeyLayout.BARE))
    }

    @Test
    fun borderStyleIsHiddenButGridStillHasItsLine() {
        assertTrue(ThemeItem.KEY_BORDER_STYLE in all(KeyLayout.SPLIT))
        assertTrue(ThemeItem.KEY_BORDER_STYLE in all(KeyLayout.JOINED))
        for (layout in listOf(KeyLayout.GRID, KeyLayout.CAP, KeyLayout.BARE)) {
            assertFalse(ThemeItem.KEY_BORDER_STYLE in all(layout))
        }
        assertTrue(ThemeItem.KEY_BORDER_THICKNESS in all(KeyLayout.GRID))
        assertTrue(ThemeItem.KEY_BORDER_COLOR in all(KeyLayout.GRID))
        assertFalse(ThemeItem.KEY_BORDER_THICKNESS in all(KeyLayout.CAP))
    }

    @Test
    fun changingTheLayoutCanBeUndone() {
        val undo = ThemeUndoStack()
        val after = ThemeEdits.keyLayout(paper, KeyLayout.CAP)
        undo.record(paper, after)
        assertEquals(KeyLayout.CAP, after.shape.keyLayout)
        assertEquals(paper, undo.undo())
        // The stored border style survives a trip through a layout that hides it.
        val round = ThemeEdits.keyLayout(ThemeEdits.keyLayout(after, KeyLayout.GRID), KeyLayout.SPLIT)
        assertEquals(after.shape.keyBorderStyle, round.shape.keyBorderStyle)
    }
}
