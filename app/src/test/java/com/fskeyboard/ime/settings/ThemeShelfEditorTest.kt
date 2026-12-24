package com.fskeyboard.ime.settings

import com.fskeyboard.ime.ui.BackgroundKind
import com.fskeyboard.ime.ui.IdleTool
import com.fskeyboard.ime.ui.KeyboardTheme
import com.fskeyboard.ime.ui.ThemeGenerator
import com.fskeyboard.ime.ui.ThemeSpec
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeShelfEditorTest {
    private val paper = ThemeSpec.of(KeyboardTheme.paper())

    @Test
    fun themeTabHasThreeSectionsAndComesFirst() {
        assertEquals(ThemeTab.THEME, ThemeEditorRules.tabs(paper.shape).first())
        assertEquals(
            listOf(ThemeSection.THEME_SHELF, ThemeSection.THEME_QUICK, ThemeSection.THEME_SHARE),
            ThemeEditorRules.sections(ThemeTab.THEME, paper.shape),
        )
        assertEquals(ThemeTab.THEME, ThemeEditorNav().tab)
    }

    @Test
    fun pictureColorRowShowsOnlyOverAPicture() {
        val solid = ThemeEditorRules.items(ThemeSection.THEME_QUICK, paper.shape)
        assertFalse(ThemeItem.QUICK_PICTURE in solid)
        assertEquals(
            listOf(ThemeItem.QUICK_COLOR, ThemeItem.QUICK_RANDOM, ThemeItem.QUICK_MIRROR),
            solid,
        )
        val image = ThemeEditorRules.items(ThemeSection.THEME_QUICK, paper.shape.copy(backgroundKind = BackgroundKind.IMAGE))
        assertEquals(
            listOf(ThemeItem.QUICK_COLOR, ThemeItem.QUICK_PICTURE, ThemeItem.QUICK_RANDOM, ThemeItem.QUICK_MIRROR),
            image,
        )
    }

    @Test
    fun shareSectionHasCopyAndPaste() {
        assertEquals(
            listOf(ThemeItem.SHARE_COPY, ThemeItem.SHARE_PASTE),
            ThemeEditorRules.items(ThemeSection.THEME_SHARE, paper.shape),
        )
        assertEquals(listOf(ThemeItem.SHELF), ThemeEditorRules.items(ThemeSection.THEME_SHELF, paper.shape))
    }

    @Test
    fun quickEditsAreOneUndoStepEach() {
        val undo = ThemeUndoStack()
        val colored = ThemeEdits.quickColor(paper, 0xFF3366CC.toInt())
        assertNotEquals(paper, colored)
        undo.record(paper, colored)
        val random = ThemeEdits.randomTheme(colored, Random(1))
        undo.record(colored, random)
        val mirrored = ThemeEdits.mirrorSide(random, editingNight = false)
        undo.record(random, mirrored)
        assertEquals(3, undo.size)
        assertEquals(random, undo.undo())
        assertEquals(colored, undo.undo())
        assertEquals(paper, undo.undo())
    }

    @Test
    fun mirroringTheEditedSideMakesBothSidesAlike() {
        val mirrored = ThemeEdits.mirrorSide(paper, editingNight = true)
        assertEquals(paper.dark, mirrored.dark)
        assertEquals(paper.dark.background, mirrored.light.background)
        assertTrue(ThemeGenerator.passes(mirrored))
    }

    @Test
    fun theSwitchToolCanBeChosenLikeTheOthers() {
        val spec = ThemeEdits.toggleIdleTool(paper, IdleTool.SWITCH_THEME)
        assertEquals(listOf(IdleTool.SWITCH_THEME), spec.shape.idleTools)
        assertEquals(emptyList<IdleTool>(), ThemeEdits.toggleIdleTool(spec, IdleTool.SWITCH_THEME).shape.idleTools)
    }
}
