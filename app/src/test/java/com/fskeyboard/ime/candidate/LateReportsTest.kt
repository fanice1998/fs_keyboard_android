package com.fskeyboard.ime.candidate

import android.content.ContextWrapper
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.InputConnection
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.selection.ScriptedDecoder
import java.lang.reflect.Proxy
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A busy app tells the keyboard about its caret only after more keys were typed. What is typed must not depend on that.
 * Before, delete then took the space in front of a letter instead of the letter, and an app that ends the composing
 * text by itself got every word again with each letter.
 */
class LateReportsTest {
    @Test
    fun deleteTakesTheLetterWhenTheReportOfTheSpaceBeforeItIsLate() {
        val rig = Rig("abc")
        rig.type(" ")
        rig.type("o")
        // Only now the app tells of the space, where nothing was composing yet.
        rig.deliver(1)
        rig.type("<")
        assertEquals("abc ", rig.text)
    }

    @Test
    fun aLateReportDoesNotMoveTheCaretIntoTheWord() {
        val rig = Rig("")
        rig.type("he")
        rig.deliver(1)
        rig.type("llo ")
        assertEquals("hello ", rig.text)
    }

    @Test
    fun aWordTheAppEndedIsNotWrittenAgain() {
        val rig = Rig("", endsWords = true)
        rig.type("hello")
        assertEquals("hello", rig.text)
        rig.type("<<")
        assertEquals("hel", rig.text)
        rig.type("p ")
        assertEquals("help ", rig.text)
    }

    @Test
    fun aSentMessageDoesNotComeBackAfterTheCaretWasMovedInItsLastWord() {
        val rig = Rig("")
        rig.type("hello")
        rig.deliverAll()
        assertTrue(rig.controller.beginCursor())
        assertTrue(rig.controller.moveCursor(-2f, 0f))
        rig.controller.endCursor()
        rig.deliverAll()
        rig.field.clearedByApp()
        rig.deliverAll()
        rig.type("x")
        assertEquals("x", rig.text)
    }

    @Test
    fun keysActWhereTheCaretWasPutAndNotInTheOpenWord() {
        val rig = Rig("one two ")
        rig.type("three")
        rig.deliverAll()
        rig.field.tap(3)
        rig.deliverAll()
        rig.type("<")
        assertEquals("on two three", rig.text)
        rig.type("e")
        assertEquals("one two three", rig.text)
    }

    @Test
    fun aDeletedSelectionTakesTheOpenWordWithIt() {
        val rig = Rig("")
        rig.type("hello")
        rig.deliverAll()
        rig.field.tap(0, 5)
        rig.deliverAll()
        rig.type("<x")
        assertEquals("x", rig.text)
    }

    @Test
    fun theReadsStopOnceTheAppHasShownThatItKeepsWords() {
        val rig = Rig("")
        rig.type("he")
        rig.deliverAll()
        rig.type("l")
        rig.deliverAll()
        val before = rig.field.reads
        rig.type("p")
        // One look at the text in front for the suggestions, one behind the caret.
        assertEquals(2, rig.field.reads - before)
        assertFalse(rig.field.told.wordStart < 0)
    }

    @Test
    fun englishIsTheSameHoweverLateTheReportsAre() = sameWithAnyDelay(KeyboardMode.LATIN, "abcdehlo  <<", endsWords = false)

    @Test
    fun zhuyinIsTheSameHoweverLateTheReportsAre() = sameWithAnyDelay(KeyboardMode.ZHUYIN, "ㄋㄧˇㄏㄠˇㄇㄚ<\n", endsWords = false)

    @Test
    fun englishIsTheSameInAnAppThatEndsWords() = sameWithAnyDelay(KeyboardMode.LATIN, "abcdehlo  <<", endsWords = true)

    private fun sameWithAnyDelay(mode: KeyboardMode, keys: String, endsWords: Boolean) {
        val random = Random(5)
        repeat(300) { round ->
            // The text in front is never used up, because unit tests have no key events to delete with then.
            val typed = String(CharArray(14) { keys[random.nextInt(keys.length)] })
            val atOnce = Rig("fifteen letters ", mode).apply { type(typed) { deliverAll() } }
            for (latest in 1..3) {
                val delay = Random(round)
                val late = Rig("fifteen letters ", mode, endsWords).apply {
                    type(typed) { deliver(field.waiting.size - delay.nextInt(latest + 1)) }
                }
                assertEquals("\"$typed\", up to $latest reports late", atOnce.text, late.text)
            }
        }
    }

    private class Rig(start: String, mode: KeyboardMode = KeyboardMode.LATIN, endsWords: Boolean = false) {
        val field = Field(start, endsWords)
        val controller = CandidateController(
            context = ContextWrapper(null),
            connection = { field.connection },
            editorInfo = {
                EditorInfo().apply {
                    inputType = InputType.TYPE_CLASS_TEXT
                    initialSelStart = start.length
                    initialSelEnd = start.length
                }
            },
            onUi = {},
            post = { it.run() },
            letterMode = { mode },
            clipboard = { null },
            decoder = ScriptedDecoder { listOf("字$it") },
            glideWidth = { it.length.toFloat() },
        )
        val text get() = field.text.toString()

        init {
            controller.onStartInput(restarting = false)
        }

        /** `<` is a tap on delete. */
        fun type(keys: String, afterEach: Rig.() -> Unit = {}) = keys.forEach { key ->
            when (key) {
                '<' -> {
                    controller.beginDeletePress()
                    controller.onKey(KeyAction.Backspace)
                    controller.endDeletePress()
                }
                ' ' -> controller.onKey(KeyAction.Space)
                '\n' -> controller.onKey(KeyAction.Enter)
                in 'a'..'z' -> controller.onKey(KeyAction.Character(key))
                else -> controller.onKey(KeyAction.Bopomofo(key.toString(), ' '))
            }
            afterEach()
        }

        fun deliver(count: Int) = repeat(count) {
            val (old, now) = field.waiting.removeFirst()
            controller.onUpdateSelection(old.start, old.end, now.start, now.end, now.wordStart, now.wordEnd)
        }

        fun deliverAll() = deliver(field.waiting.size)
    }

    private data class Report(val start: Int, val end: Int, val wordStart: Int, val wordEnd: Int)

    /** Edits as BaseInputConnection does, and keeps its reports until they are delivered. */
    private class Field(start: String, val endsWords: Boolean) {
        val text = StringBuilder(start)
        var from = start.length
        var to = start.length
        var wordStart = -1
        var wordEnd = -1
        var told = Report(from, to, -1, -1)
        val waiting = ArrayDeque<Pair<Report, Report>>()
        var reads = 0
        private var batches = 0

        fun clearedByApp() {
            text.setLength(0)
            tap(0)
            wordStart = -1
            wordEnd = -1
            report()
        }

        fun tap(at: Int, until: Int = at) {
            from = at
            to = until
            report()
        }

        private fun report() {
            if (batches > 0) return
            send()
            if (!endsWords || wordStart < 0) return
            wordStart = -1
            wordEnd = -1
            send()
        }

        private fun send() {
            val now = Report(from, to, wordStart, wordEnd)
            if (now == told) return
            waiting += told to now
            told = now
        }

        private fun replace(value: String, composing: Boolean) {
            val first = if (wordStart >= 0) wordStart else from
            text.replace(first, if (wordStart >= 0) wordEnd else to, value)
            from = first + value.length
            to = from
            wordStart = if (composing && value.isNotEmpty()) first else -1
            wordEnd = if (composing && value.isNotEmpty()) from else -1
            report()
        }

        /** The composing text is not deleted, also when the caret is behind it. */
        private fun deleteAround(before: Int, after: Int) {
            val first = if (wordStart >= 0) minOf(from, wordStart) else from
            val last = if (wordStart >= 0) maxOf(to, wordEnd) else to
            text.delete(last, minOf(text.length, last + after))
            val gone = minOf(before, first)
            text.delete(first - gone, first)
            from -= gone
            to -= gone
            if (wordStart >= 0) {
                wordStart -= gone
                wordEnd -= gone
            }
            report()
        }

        val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "getTextBeforeCursor" -> text.substring(maxOf(0, from - args[0] as Int), from).also { reads++ }
                "getTextAfterCursor" -> text.substring(to, minOf(text.length, to + args[0] as Int)).also { reads++ }
                "getSelectedText" -> if (from == to) null else text.substring(from, to)
                "getExtractedText" -> ExtractedText().also {
                    it.text = text.toString()
                    it.selectionStart = from
                    it.selectionEnd = to
                }
                "setComposingText" -> true.also { replace(args[0].toString(), composing = true) }
                "commitText" -> true.also { replace(args[0].toString(), composing = false) }
                "finishComposingText" -> true.also {
                    wordStart = -1
                    wordEnd = -1
                    report()
                }
                "deleteSurroundingText" -> true.also { deleteAround(args[0] as Int, args[1] as Int) }
                "setSelection" -> true.also { tap(args[0] as Int, args[1] as Int) }
                "beginBatchEdit" -> true.also { batches++ }
                "endBatchEdit" -> true.also {
                    batches--
                    report()
                }
                "hashCode" -> 1
                "equals" -> proxy === args[0]
                "toString" -> "field"
                else -> if (method.returnType == java.lang.Boolean.TYPE) false else null
            }
        } as InputConnection
    }
}
