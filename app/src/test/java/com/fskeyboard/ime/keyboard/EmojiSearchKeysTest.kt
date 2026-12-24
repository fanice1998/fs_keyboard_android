package com.fskeyboard.ime.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiSearchKeysTest {
    private val back = KeyAction.SetMode(KeyboardMode.EMOJI)

    private fun forEachLayout(check: (name: String, before: List<KeyRow>, after: List<KeyRow>) -> Unit) {
        for (mode in listOf(KeyboardMode.ZHUYIN, KeyboardMode.LATIN)) {
            for (split in listOf(false, true)) {
                for (computer in listOf(false, true)) {
                    val rows = KeyboardLayouts.rows(mode, zhuyinComputerLayout = computer, split = split)
                    check("$mode split=$split computer=$computer", rows, emojiSearchRows(rows))
                }
            }
        }
    }

    @Test
    fun everyLayoutHasTheWayBackInPlaceOfSymbols() = forEachLayout { name, before, after ->
        val actions = after.flatMap { it.keys }.map { it.action }
        // Landscape zhuyin has two keys to the symbols.
        val symbols = before.flatMap { it.keys }.count { (it.action as? KeyAction.SetMode)?.mode == KeyboardMode.SYMBOLS }
        assertTrue(name, symbols >= 1)
        assertEquals(name, symbols, actions.count { it == back })
        assertEquals(name, 0, actions.count { it is KeyAction.SetMode && it.mode.isSymbols })
        assertTrue(name, KeyAction.NextKeyboard in actions && KeyAction.Space in actions && KeyAction.Backspace in actions)
    }

    @Test
    fun theRowsKeepTheirWidth() = forEachLayout { name, before, after ->
        assertEquals(name, before.size, after.size)
        before.zip(after).forEach { (old, new) ->
            assertEquals(name, old.keys.sumOf { it.weight.toDouble() }, new.keys.sumOf { it.weight.toDouble() }, 0.001)
            assertEquals(name, old.splitW.sum(), new.splitW.sum(), 0.001f)
            if (new.splitX.isNotEmpty()) {
                assertEquals(name, new.keys.size, new.splitX.size)
                assertEquals(name, new.keys.size, new.splitW.size)
                val right = { row: KeyRow -> row.splitX.zip(row.splitW) { x, w -> x + w }.sorted() }
                assertTrue(name, right(old).containsAll(right(new)))
                assertEquals(name, old.keys.size - old.splitAt, new.keys.size - new.splitAt)
            }
        }
    }

    @Test
    fun theLettersStayWhereTheyAre() = forEachLayout { name, before, after ->
        val letters = { rows: List<KeyRow> ->
            rows.dropLast(1).map { row -> row.keys.filter { it.action !is KeyAction.SetMode } to row.splitX }
        }
        assertEquals(name, letters(before), letters(after))
    }
}
