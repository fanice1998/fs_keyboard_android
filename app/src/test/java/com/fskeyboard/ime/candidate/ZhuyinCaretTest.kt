package com.fskeyboard.ime.candidate

import android.content.ContextWrapper
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.InputConnection
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.selection.ScriptedDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/** A space glide moves the caret inside open bopomofo, and the keys then edit it there. */
class ZhuyinCaretTest {
    private val rows = mapOf(
        "ㄐㄧㄣㄊㄧㄢ" to listOf("今天", "金天"),
        "ㄐㄧㄣ" to listOf("今", "金"),
        "ㄐㄧㄣㄊㄢ" to listOf("金談"),
        "ㄊㄧㄢ" to listOf("天"),
        "ㄊㄢ" to listOf("談"),
        "ㄋㄧㄏㄠ" to listOf("你好"),
        "ㄋㄧ" to listOf("你"),
    )
    private val decoder = ScriptedDecoder { rows[it].orEmpty() }
    private val states = ArrayList<ImeUiState>()
    private val field = Field()
    private val controller = CandidateController(
        context = object : ContextWrapper(null) {},
        connection = { field.connection },
        editorInfo = { EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT } },
        onUi = { states += it },
        post = { it.run() },
        decoder = decoder,
        // One pixel a character.
        glideWidth = { it.length.toFloat() },
    )

    private val shown get() = states.last().preview.let { text ->
        states.last().previewCaret?.let { text.substring(0, it) + "|" + text.substring(it) } ?: text
    }
    private val row get() = states.last().candidates.candidates.map { it.text }

    private fun type(glyphs: String) = glyphs.forEach { controller.onKey(KeyAction.Bopomofo(it.toString(), ' ')) }

    private fun glide(characters: Int) {
        assertTrue(controller.beginCursor())
        controller.moveCursor(characters.toFloat(), 0f)
        controller.endCursor()
    }

    @Test
    fun aGlideMovesTheCaretInTheFieldAndTheBubble() {
        field.seed("嗨")
        type("ㄋㄧㄏㄠ")
        assertEquals("ㄋㄧㄏㄠ", shown)
        assertTrue(controller.beginCursor())
        assertTrue(controller.glidesInReading())
        assertTrue(controller.moveCursor(-2f, 0f))
        assertFalse(controller.moveCursor(-2f, 0f))
        assertEquals("ㄋㄧ|ㄏㄠ", shown)
        assertEquals("嗨ㄋㄧ|ㄏㄠ", field.marked)
        assertEquals("你好", row.first())
        // Neither end lets the caret out of the bopomofo.
        controller.moveCursor(-20f, 0f)
        assertEquals("嗨|ㄋㄧㄏㄠ", field.marked)
        controller.moveCursor(20f, 0f)
        assertEquals("嗨ㄋㄧㄏㄠ|", field.marked)
        assertNull(states.last().previewCaret)
        controller.endCursor()
        assertFalse(controller.glidesInReading())
    }

    @Test
    fun aMissingKeyIsPutInAndTheRowFollows() {
        type("ㄐㄧㄣㄊㄢ")
        assertEquals("金談", row.first())
        glide(-1)
        type("ㄧ")
        assertEquals("ㄐㄧㄣㄊㄧ|ㄢ", shown)
        assertEquals("ㄐㄧㄣㄊㄧ|ㄢ", field.marked)
        assertEquals("今天", row.first())
        controller.onKey(KeyAction.Enter)
        assertEquals("今天|", field.marked)
        assertEquals("", states.last().preview)
        assertNull(states.last().previewCaret)
    }

    @Test
    fun aStrayKeyIsTakenOut() {
        type("ㄐㄧㄣㄊㄧㄟㄢ")
        glide(-1)
        controller.onKey(KeyAction.Backspace)
        assertEquals("ㄐㄧㄣㄊㄧ|ㄢ", field.marked)
        assertEquals("今天", row.first())
        assertEquals(2, states.last().candidates.openSyllables)
    }

    /** The bopomofo is cut at the caret in the field. The engine must not take the front half for text. */
    @Test
    fun theContextIsOnlyTheTextBeforeTheComposition() {
        field.seed("嗨")
        type("ㄐㄧㄣㄊㄢ")
        glide(-1)
        type("ㄧ")
        assertEquals("嗨", decoder.queries.last().context)
    }

    @Test
    fun typingGoesOnWhereTheCaretIsAndAtTheEndAfterAPick() {
        type("ㄐㄧㄣㄊㄧㄢ")
        glide(-3)
        controller.onCandidate(states.last().candidates.candidates.first { it.text == "今" })
        assertEquals("今ㄊㄧㄢ|", field.marked)
        type("ㄑ")
        assertEquals("今ㄊㄧㄢㄑ", shown)
    }

    @Test
    fun deleteInFrontOfTheBopomofoLeavesTheFieldAlone() {
        field.seed("嗨")
        type("ㄋㄧ")
        glide(-2)
        controller.onKey(KeyAction.Backspace)
        assertEquals("嗨|ㄋㄧ", field.marked)
        assertFalse(controller.backspaceProgress())
        type("ㄧ")
        assertEquals("ㄧ|ㄋㄧ", shown)
    }

    @Test
    fun deleteBehindChosenHanziBringsItsBopomofoBack() {
        type("ㄐㄧㄣㄊㄧㄢ")
        controller.onCandidate(states.last().candidates.candidates.first { it.text == "金" })
        glide(-9)
        assertEquals("金|ㄊㄧㄢ", field.marked)
        controller.onKey(KeyAction.Backspace)
        assertEquals("ㄐㄧㄣ|ㄊㄧㄢ", field.marked)
        assertEquals("ㄐㄧㄣ|ㄊㄧㄢ", shown)
        assertTrue(controller.backspaceProgress())
    }

    @Test
    fun deletingAllOfItEndsTheComposition() {
        type("ㄋㄧ")
        glide(-1)
        controller.onKey(KeyAction.Backspace)
        glide(1)
        controller.onKey(KeyAction.Backspace)
        assertEquals("|", field.marked)
        assertFalse(states.last().hasUnconfirmedText)
        type("ㄋ")
        assertEquals("ㄋ", shown)
    }

    @Test
    fun leavingZhuyinWithTheCaretInsideWritesTheSentence() {
        type("ㄋㄧㄏㄠ")
        glide(-2)
        controller.onKey(KeyAction.SetMode(KeyboardMode.LATIN))
        assertEquals("你好|", field.marked)
    }

    @Test
    fun theEditorsReportOfTheMovedCaretKeepsTheComposition() {
        type("ㄋㄧㄏㄠ")
        glide(-2)
        // Some editors report the caret without the composing span.
        controller.onUpdateSelection(4, 4, 2, 2, -1, -1)
        assertEquals("ㄋㄧ|ㄏㄠ", shown)
        controller.onUpdateSelection(4, 4, 2, 2, 0, 4)
        assertEquals("ㄋㄧ|ㄏㄠ", shown)
    }

    @Test
    fun aTouchInTheMiddleIsTakenAsPressed() {
        type("ㄋㄧㄏㄠ")
        glide(-2)
        assertNull(controller.nextKeyPrior())
        assertNull(controller.nextTouchPrior())
    }

    /** One line of text with a caret and a composing span, as an editor keeps it. */
    private class Field {
        private val text = StringBuilder()
        private var caret = 0
        private var span: IntRange? = null

        val marked get() = StringBuilder(text).insert(caret, '|').toString()

        fun seed(value: String) {
            text.append(value)
            caret = text.length
        }

        private fun put(value: String): Int {
            val start = span?.first ?: caret
            text.replace(start, span?.let { it.last + 1 } ?: caret, value)
            caret = start + value.length
            return start
        }

        val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader, arrayOf(InputConnection::class.java),
        ) { _, method, args ->
            when (method.name) {
                "setComposingText" -> {
                    val value = args[0].toString()
                    val start = put(value)
                    span = if (value.isEmpty()) null else start until start + value.length
                    true
                }
                "commitText" -> {
                    put(args[0].toString())
                    span = null
                    true
                }
                "finishComposingText" -> {
                    span = null
                    true
                }
                "setSelection" -> {
                    caret = (args[0] as Int).coerceIn(0, text.length)
                    true
                }
                "getTextBeforeCursor" -> text.substring(0, caret).takeLast(args[0] as Int)
                "getTextAfterCursor" -> text.substring(caret).take(args[0] as Int)
                "getExtractedText" -> ExtractedText().also {
                    it.text = text.toString()
                    it.selectionStart = caret
                    it.selectionEnd = caret
                }
                "getSelectedText" -> null
                "hashCode" -> 1
                "equals" -> false
                "toString" -> "field"
                "getHandler" -> null
                "getCursorCapsMode" -> 0
                else -> true
            }
        } as InputConnection
    }
}
