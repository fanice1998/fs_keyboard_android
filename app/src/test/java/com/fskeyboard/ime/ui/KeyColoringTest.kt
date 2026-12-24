package com.fskeyboard.ime.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyColoringTest {
    private val paper = ThemeSpec.of(KeyboardTheme.paper())

    private fun coloring(shape: ThemeShape, night: Boolean = false, through: Int = 100, solid: Boolean = false) =
        KeyColoring.of(paper.side(night), shape, through, solid, night)

    @Test
    fun nothingIsOwnWhileEverythingIsOff() {
        assertEquals(KeyColoring.EMPTY, coloring(paper.shape))
    }

    @Test
    fun keysAreSortedIntoFiveGroups() {
        assertEquals(KeyGroup.TONE, KeyGroup.of(KeyKind.TONE, actionRole = false))
        assertEquals(KeyGroup.SPACE, KeyGroup.of(KeyKind.SPACE, actionRole = true))
        assertEquals(KeyGroup.ENTER, KeyGroup.of(KeyKind.ENTER, actionRole = true))
        assertEquals(KeyGroup.ACTION, KeyGroup.of(KeyKind.FUNCTION, actionRole = true))
        assertEquals(KeyGroup.LETTER, KeyGroup.of(KeyKind.INITIAL, actionRole = false))
    }

    @Test
    fun labelZonesColorOnlyTheText() {
        val c = coloring(paper.shape.copy(zoneMode = ZoneMode.LABEL))
        assertEquals(paper.light.zoneInitial, c.ink(KeyKind.INITIAL, KeyGroup.LETTER))
        assertEquals(paper.light.zoneMedial, c.ink(KeyKind.MEDIAL, KeyGroup.LETTER))
        assertEquals(paper.light.zoneFinal, c.ink(KeyKind.FINAL, KeyGroup.LETTER))
        assertEquals(paper.light.zoneTone, c.ink(KeyKind.TONE, KeyGroup.TONE))
        assertEquals(KeyColoring.NONE, c.ink(KeyKind.LETTER, KeyGroup.LETTER))
        assertEquals(KeyColoring.NONE, c.face(KeyKind.INITIAL, KeyGroup.LETTER, pressed = false))
    }

    @Test
    fun keyZonesMixTheZoneIntoTheFace() {
        val day = coloring(paper.shape.copy(zoneMode = ZoneMode.KEY))
        assertEquals(
            mix(paper.light.key, paper.light.zoneMedial, 0.20f),
            day.face(KeyKind.MEDIAL, KeyGroup.LETTER, pressed = false),
        )
        val night = coloring(paper.shape.copy(zoneMode = ZoneMode.KEY), night = true)
        assertEquals(
            mix(paper.dark.key, paper.dark.zoneFinal, 0.30f),
            night.face(KeyKind.FINAL, KeyGroup.LETTER, pressed = false),
        )
        // The text keeps the theme's text color.
        assertEquals(KeyColoring.NONE, day.ink(KeyKind.MEDIAL, KeyGroup.LETTER))
        assertEquals(
            pressedFill(mix(paper.light.key, paper.light.zoneInitial, 0.20f)),
            day.face(KeyKind.INITIAL, KeyGroup.LETTER, pressed = true),
        )
    }

    @Test
    fun theToneKeysOwnColorWinsOverTheToneZone() {
        val c = coloring(paper.shape.copy(zoneMode = ZoneMode.LABEL, toneOwn = true))
        assertEquals(paper.light.toneLabel, c.ink(KeyKind.TONE, KeyGroup.TONE))
    }

    @Test
    fun theSameZoneAlwaysGetsTheSameFace() {
        val c = coloring(paper.shape.copy(zoneMode = ZoneMode.KEY))
        assertEquals(
            c.face(KeyKind.INITIAL, KeyGroup.LETTER, pressed = false),
            c.face(KeyKind.INITIAL, KeyGroup.LETTER, pressed = false),
        )
        assertNotEquals(
            c.face(KeyKind.INITIAL, KeyGroup.LETTER, pressed = false),
            c.face(KeyKind.MEDIAL, KeyGroup.LETTER, pressed = false),
        )
    }

    @Test
    fun enterFallsBackToTheFunctionKeysText() {
        val c = coloring(paper.shape.copy(actionLabelOwn = true))
        assertEquals(paper.light.actionLabel, c.ink(KeyKind.ENTER, KeyGroup.ENTER))
        assertEquals(paper.light.actionLabel, c.ink(KeyKind.FUNCTION, KeyGroup.ACTION))
        val own = coloring(paper.shape.copy(actionLabelOwn = true, enterOwn = true))
        assertEquals(paper.light.enterLabel, own.ink(KeyKind.ENTER, KeyGroup.ENTER))
    }

    @Test
    fun seeThroughFacesKeepTheirShareAndSolidOnesDoNot() {
        val shape = paper.shape.copy(spaceOwn = true)
        assertEquals(0x66, (coloring(shape, through = 40).spaceFace ushr 24) and 0xFF)
        assertEquals(0xFF, (coloring(shape, through = 40, solid = true).spaceFace ushr 24) and 0xFF)
    }

    @Test
    fun theFirstLookOfAKindIsDifferentFromTheKeyItFollows() {
        val side = paper.light
        assertNotEquals(side.key, OwnDefaults.toneKey(side))
        assertNotEquals(side.key, OwnDefaults.spaceKey(side))
        assertEquals(side.accent, OwnDefaults.enterKey(side))
        assertTrue(contrastRatio(OwnDefaults.inkOn(side.accent), side.accent) >= 3.0)
        assertTrue(OwnDefaults.untouched(side.key, side.key))
    }
}
