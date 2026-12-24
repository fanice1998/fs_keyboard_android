package com.fskeyboard.ime.keyboard

import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnterActionsTest {
    @Test
    fun noEnterActionIsAlwaysANewline() {
        val choice = EnterActions.choose(
            action = EditorInfo.IME_ACTION_SEARCH,
            noEnterAction = true,
            actionLabel = "搜尋",
            actionId = 9,
            multiline = false,
        )
        assertTrue(choice.newline)
    }

    @Test
    fun aCustomLabelUsesItsOwnId() {
        val choice = EnterActions.choose(
            action = EditorInfo.IME_ACTION_SEARCH,
            noEnterAction = false,
            actionLabel = " 送出 ",
            actionId = 42,
            multiline = true,
        )
        assertEquals(42, choice.actionId)
        assertFalse(choice.newline)
        // Some fields leave the id at 0. Enter still runs their action.
        assertFalse(EnterActions.choose(EditorInfo.IME_ACTION_NONE, false, "Go", 0, multiline = true).newline)
        assertTrue(EnterActions.choose(EditorInfo.IME_ACTION_NONE, false, "  ", 42, multiline = true).newline)
    }

    @Test
    fun namedActionsRunEvenOnSeveralLines() {
        for (action in listOf(
            EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_SEND,
            EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_DONE, EditorInfo.IME_ACTION_PREVIOUS,
        )) {
            for (multiline in listOf(false, true)) {
                val choice = EnterActions.choose(action, false, null, 0, multiline)
                assertEquals(action, choice.actionId)
                assertFalse(choice.newline)
            }
        }
    }

    @Test
    fun anUnspecifiedFieldBreaksLinesOrFinishes() {
        val lines = EnterActions.choose(EditorInfo.IME_ACTION_UNSPECIFIED, false, null, 0, multiline = true)
        assertTrue(lines.newline)
        val single = EnterActions.choose(EditorInfo.IME_ACTION_NONE, false, null, 0, multiline = false)
        assertFalse(single.newline)
        assertEquals(EditorInfo.IME_ACTION_DONE, single.actionId)
    }

    @Test
    fun unconfirmedTextUsesConfirmationEnterChoice() {
        fun enterChoice(hasUnconfirmed: Boolean, info: EditorInfo?): EnterChoice {
            return if (hasUnconfirmed) EnterChoice(confirming = true) else EnterActions.choose(info)
        }

        val info = EditorInfo().apply { imeOptions = EditorInfo.IME_ACTION_SEARCH }
        val confirming = enterChoice(hasUnconfirmed = true, info)
        assertTrue(confirming.confirming)
        assertFalse(confirming.newline)
        assertEquals(EditorInfo.IME_ACTION_SEARCH, enterChoice(hasUnconfirmed = false, info).actionId)
    }
}
