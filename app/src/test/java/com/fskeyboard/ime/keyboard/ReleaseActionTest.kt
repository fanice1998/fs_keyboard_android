package com.fskeyboard.ime.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseActionTest {
    private val delete = KeySpec(
        label = "",
        action = KeyAction.Backspace,
        swipes = ComputerKeyMap.DEFAULT.swipes(ComputerKeyMap.DELETE),
    )

    @Test
    fun aSlideToAnUnsetDirectionStillDeletesOne() {
        assertNull(delete.swipeAction(SwipeDirection.DOWN_LEFT))
        assertEquals(KeyAction.Backspace, ReleaseAction.resolve(delete, SwipeDirection.DOWN_LEFT, true))
    }

    @Test
    fun aSlideUpRightIsForwardDelete() {
        assertEquals(
            KeyAction.Computer(ComputerKey.FORWARD_DELETE),
            ReleaseAction.resolve(delete, SwipeDirection.UP_RIGHT, true),
        )
    }

    @Test
    fun aLiftOffTheKeyBeforeTheSlopStillDeletesOne() {
        assertEquals(KeyAction.Backspace, ReleaseAction.resolve(delete, null, false))
    }

    @Test
    fun aTapDeletesOne() {
        assertEquals(KeyAction.Backspace, ReleaseAction.resolve(delete, null, true))
    }

    @Test
    fun aLetterWithSwipesTypesItselfOnAnUnsetDirectionOrOffTheKey() {
        val letter = KeySpec(
            label = "a",
            action = KeyAction.Character('a'),
            swipes = mapOf(SwipeDirection.UP to ComputerKey.ESC),
        )
        assertEquals(KeyAction.Character('a'), ReleaseAction.resolve(letter, SwipeDirection.LEFT, true))
        assertEquals(KeyAction.Character('a'), ReleaseAction.resolve(letter, null, false))
        assertEquals(KeyAction.Computer(ComputerKey.ESC), ReleaseAction.resolve(letter, SwipeDirection.UP, true))
    }

    @Test
    fun otherKeysStillTypeNothingWhenLiftedOffTheKey() {
        val enter = KeySpec(label = "", action = KeyAction.Enter)
        assertNull(ReleaseAction.resolve(enter, null, false))
        assertNull(ReleaseAction.resolve(enter, SwipeDirection.LEFT, true))
    }
}
