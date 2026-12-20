package com.fskeyboard.ime.keyboard

import android.text.InputType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NumberPadTest {
    @Test
    fun numberPhoneAndDateFieldsAskForTheirOwnPad() {
        assertEquals(NumberPad.NONE, NumberPad.from(InputType.TYPE_CLASS_NUMBER))
        assertEquals(NumberPad(kind = NumberPadKind.PHONE), NumberPad.from(InputType.TYPE_CLASS_PHONE))
        assertEquals(NumberPad(kind = NumberPadKind.DATETIME), NumberPad.from(InputType.TYPE_CLASS_DATETIME))
        assertEquals(
            NumberPad.NONE,
            NumberPad.from(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD),
        )
        assertNull(NumberPad.from(InputType.TYPE_CLASS_TEXT))
        assertNull(NumberPad.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        assertNull(NumberPad.from(InputType.TYPE_NULL))
    }

    @Test
    fun aNumberFieldKeepsOnlyTheMarksItAskedFor() {
        assertEquals(
            NumberPad(decimal = true),
            NumberPad.from(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL),
        )
        assertEquals(
            NumberPad(signed = true),
            NumberPad.from(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED),
        )
        assertEquals(
            NumberPad(signed = true, decimal = true),
            NumberPad.from(
                InputType.TYPE_CLASS_NUMBER or
                    InputType.TYPE_NUMBER_FLAG_SIGNED or
                    InputType.TYPE_NUMBER_FLAG_DECIMAL,
            ),
        )
        assertEquals(
            NumberPad(kind = NumberPadKind.PHONE),
            NumberPad.from(InputType.TYPE_CLASS_PHONE or InputType.TYPE_NUMBER_FLAG_DECIMAL),
        )
    }

    private fun assertFullGrid(rows: List<KeyRow>) {
        assertEquals(4, rows.size)
        for (row in rows) {
            assertEquals(0f, row.leading, 0f)
            assertEquals(0f, row.trailing, 0f)
            assertEquals(4f, row.keys.sumOf { it.weight.toDouble() }.toFloat(), 0.001f)
        }
        val keys = rows.flatMap { it.keys }
        assertEquals(KeyAction.Backspace, rows[0].keys.last().action)
        assertEquals(KeyAction.Enter, rows[3].keys.last().action)
        assertEquals(1, keys.count { it.action == KeyAction.Backspace })
        assertEquals(1, keys.count { it.action == KeyAction.Enter })
        assertTrue(keys.none { it.action is KeyAction.SetMode || it.action == KeyAction.Space })
        assertTrue(keys.none { it.icon == KeyIcon.GLOBE || it.icon == KeyIcon.SYMBOLS })
    }

    @Test
    fun plainNumberPadIsFourRowsWithCursorKeys() {
        val rows = KeyboardLayouts.rows(KeyboardMode.NUMBER)
        assertFullGrid(rows)
        assertEquals(KeyAction.Computer(ComputerKey.LEFT), rows[1].keys.last().action)
        assertEquals(KeyAction.Computer(ComputerKey.RIGHT), rows[2].keys.last().action)
        assertEquals(listOf(3f, 1f), rows[3].keys.map { it.weight })
        assertEquals(KeyAction.Character('0'), rows[3].keys.first().action)
    }

    @Test
    fun zeroWidensTowardTheMissingSide() {
        val both = KeyboardLayouts.rows(KeyboardMode.NUMBER, numberPad = NumberPad(signed = true, decimal = true))
        assertFullGrid(both)
        assertEquals(listOf("-", "0", ".", ""), both[3].keys.map { it.label })
        assertEquals(listOf(1f, 1f, 1f, 1f), both[3].keys.map { it.weight })
        val signed = KeyboardLayouts.rows(KeyboardMode.NUMBER, numberPad = NumberPad(signed = true))
        assertFullGrid(signed)
        assertEquals(listOf("-", "0", ""), signed[3].keys.map { it.label })
        assertEquals(listOf(1f, 2f, 1f), signed[3].keys.map { it.weight })
        val decimal = KeyboardLayouts.rows(KeyboardMode.NUMBER, numberPad = NumberPad(decimal = true))
        assertFullGrid(decimal)
        assertEquals(listOf("0", ".", ""), decimal[3].keys.map { it.label })
        assertEquals(listOf(2f, 1f, 1f), decimal[3].keys.map { it.weight })
    }

    @Test
    fun phonePadHasPlusStarHashAndSpace() {
        val rows = KeyboardLayouts.rows(KeyboardMode.NUMBER, numberPad = NumberPad(kind = NumberPadKind.PHONE))
        assertFullGrid(rows)
        assertEquals(KeyAction.Character('+'), rows[1].keys.last().action)
        assertEquals(KeyAction.Character(' '), rows[2].keys.last().action)
        assertEquals(
            listOf('*', '0', '#'),
            rows[3].keys.take(3).map { (it.action as KeyAction.Character).value },
        )
        assertTrue(rows.all { row -> row.keys.all { it.weight == 1f } })
    }

    @Test
    fun dateTimePadHasSlashColonMinusAndSpace() {
        val rows = KeyboardLayouts.rows(KeyboardMode.NUMBER, numberPad = NumberPad(kind = NumberPadKind.DATETIME))
        assertFullGrid(rows)
        assertEquals(KeyAction.Character('/'), rows[1].keys.last().action)
        assertEquals(KeyAction.Character(':'), rows[2].keys.last().action)
        assertEquals(
            listOf('-', '0', ' '),
            rows[3].keys.take(3).map { (it.action as KeyAction.Character).value },
        )
    }

    @Test
    fun minusAndTheDecimalPointOnlyAppearWhenAsked() {
        val plain = KeyboardLayouts.rows(KeyboardMode.NUMBER).flatMap { it.keys }
        assertFalse(plain.any { it.label == "-" || it.label == "." })
    }
}
