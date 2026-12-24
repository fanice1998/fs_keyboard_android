package com.fskeyboard.ime.keyboard

import com.fskeyboard.ime.switching.KeyboardListPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardSwitchTest {
    private val zhuyin = KeyboardMode.ZHUYIN
    private val latin = KeyboardMode.LATIN
    private val hand = KeyboardMode.HANDWRITING

    @Test
    fun aTapGoesThroughAllThree() {
        assertEquals(latin, KeyboardSwitch.next(zhuyin, zhuyin, handwriting = true))
        assertEquals(hand, KeyboardSwitch.next(latin, latin, handwriting = true))
        assertEquals(zhuyin, KeyboardSwitch.next(hand, latin, handwriting = true))
    }

    @Test
    fun withoutHandwritingATapIsTheOldToggle() {
        assertEquals(latin, KeyboardSwitch.next(zhuyin, zhuyin, handwriting = false))
        assertEquals(zhuyin, KeyboardSwitch.next(latin, latin, handwriting = false))
        assertEquals(listOf(zhuyin, latin), KeyboardSwitch.list(false))
    }

    @Test
    fun handwritingOpenedByThePenGoesBackToWhereItCameFrom() {
        assertEquals(latin, KeyboardSwitch.next(hand, latin, handwriting = false))
        assertEquals(zhuyin, KeyboardSwitch.next(hand, zhuyin, handwriting = false))
    }

    @Test
    fun theSystemWinsOnlyWhenItsEntryChanged() {
        // Nothing new from the system: our own choice stands, also when the two disagree.
        assertTrue(SystemKeyboardChoice.handwriting(now = false, seen = false, chosen = true))
        assertFalse(SystemKeyboardChoice.handwriting(now = true, seen = true, chosen = false))
        assertTrue(SystemKeyboardChoice.handwriting(now = null, seen = false, chosen = true))
        // The user picked the other entry in the system's list.
        assertTrue(SystemKeyboardChoice.handwriting(now = true, seen = false, chosen = false))
        assertFalse(SystemKeyboardChoice.handwriting(now = false, seen = true, chosen = true))
    }

    @Test
    fun theListStaysInsideTheKeyboardAndAboveTheGlobe() {
        assertEquals(60 to 0, KeyboardListPlace.of(60f, 204f, 400, 170, 200, 4))
        assertEquals(226 to 4, KeyboardListPlace.of(380f, 208f, 400, 170, 200, 4))
        assertEquals(4 to 0, KeyboardListPlace.of(0f, 204f, 100, 170, 200, 4))
    }
}
