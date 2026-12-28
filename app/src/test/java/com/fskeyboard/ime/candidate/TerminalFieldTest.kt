package com.fskeyboard.ime.candidate

import android.content.ContextWrapper
import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.InputConnection
import com.fskeyboard.ime.keyboard.ComputerKey
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.selection.ScriptedDecoder
import com.fskeyboard.ime.session.dispatchedKey
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A terminal has no text of its own. What is typed goes to a program, and only what that prints comes back,
 * some time later: right after a delete the line in front of the caret still reads as it was.
 */
class TerminalFieldTest {
    /**
     * Takes input the way the terminal of 飛雪桌面 does. [typed] is what the program got, with `<` for a backspace
     * and `>` for a forward delete. [screen] is what can be read, which follows with [print].
     */
    private class Terminal(
        private val type: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
        /** A text field with the same flag has its own text and changes it at once. */
        private val ownText: Boolean = false,
        private val prompt: String = "~ › ",
        letters: KeyboardMode = KeyboardMode.LATIN,
    ) {
        val typed = StringBuilder()
        var screen = prompt
        private var printed = 0
        private var words = ""
        var row = emptyList<Candidate>()

        /** The program has read everything and printed the line again. */
        fun print() {
            for (at in printed until typed.length) {
                if (typed[at] != '<') screen += typed[at] else if (screen.length > prompt.length) screen = screen.dropLast(1)
            }
            printed = typed.length
        }

        /** What the line holds in the end. */
        val line: String
            get() {
                print()
                return screen.removePrefix(prompt)
            }

        private fun send(text: String): Boolean {
            typed.append(text)
            if (ownText) print()
            return true
        }

        private fun finish(): Boolean = send(words).also { words = "" }

        private val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
            InvocationHandler { proxy, method, args ->
                when (method.name) {
                    "commitText" -> {
                        words = ""
                        send(args[0].toString())
                    }
                    "setComposingText" -> true.also { words = args[0].toString() }
                    "finishComposingText" -> finish()
                    "deleteSurroundingText" -> if (words.isNotEmpty()) {
                        true.also { words = words.dropLast(args[0] as Int) }
                    } else {
                        send("<".repeat(args[0] as Int) + ">".repeat(args[1] as Int))
                    }
                    "sendKeyEvent" -> {
                        val key = checkNotNull(dispatchedKey(args[0] as KeyEvent))
                        if (key.action == KeyEvent.ACTION_DOWN) {
                            finish()
                            send(if (key.keyCode == KeyEvent.KEYCODE_DEL) "<" else ">")
                        }
                        true
                    }
                    "getTextBeforeCursor" -> (screen + words).takeLast(args[0] as Int)
                    "getTextAfterCursor" -> ""
                    "getExtractedText" -> if (ownText) ExtractedText().also { it.text = screen } else null
                    "getSelectedText" -> null
                    "hashCode" -> 1
                    "equals" -> proxy === args[0]
                    "toString" -> "terminal"
                    else -> true
                }
            },
        ) as InputConnection

        val controller = CandidateController(
            context = ContextWrapper(null),
            connection = { connection },
            editorInfo = { EditorInfo().apply { inputType = type; initialSelStart = 0; initialSelEnd = 0 } },
            onUi = { row = it.candidates.candidates },
            post = { it.run() },
            letterMode = { letters },
            clipboard = { null },
            decoder = ScriptedDecoder { listOf("字") },
        )

        init {
            controller.onStartInput(restarting = false)
        }

        fun type(text: String) = text.forEach {
            controller.onKey(if (it == ' ') KeyAction.Space else KeyAction.Character(it))
        }

        /** One press of the delete key, held for [repeats] more. The hold timer stops when a delete did nothing. */
        fun delete(repeats: Int = 0, each: () -> Unit = {}) {
            controller.beginDeletePress()
            controller.onKey(KeyAction.Backspace)
            each()
            for (at in 0 until repeats) {
                controller.beginDeleteHold()
                controller.onKey(KeyAction.Backspace)
                each()
                if (!controller.backspaceProgress()) break
            }
            controller.endDeletePress()
        }
    }

    @Test
    fun aTapDeletesOnceBeforeTheScreenHasChanged() {
        val terminal = Terminal()
        terminal.type("git")
        terminal.print()

        terminal.delete()

        assertEquals("git<", terminal.typed.toString())
    }

    @Test
    fun aTapDeletesOnceWhenTheScreenChangesAtOnce() {
        val terminal = Terminal()
        terminal.type("git")
        terminal.print()

        repeat(3) { terminal.delete(each = terminal::print) }

        assertEquals("git<<<", terminal.typed.toString())
    }

    @Test
    fun aHeldDeleteGoesOnWhileTheScreenIsBehind() {
        val terminal = Terminal()
        terminal.type("git status")
        terminal.print()

        terminal.delete(repeats = 6)

        assertEquals("git", terminal.line)
    }

    /** The second row of a long command, or a program that shows nothing: the text goes on, but not on this row. */
    @Test
    fun aHeldDeleteGoesOnWithNothingToRead() {
        val terminal = Terminal(prompt = "")

        terminal.delete(repeats = 6)

        assertEquals("<".repeat(7), terminal.typed.toString())
    }

    @Test
    fun fastTypingWithCorrectionsArrivesAsTyped() {
        val terminal = Terminal()
        terminal.type("git sttaus")
        repeat(4) { terminal.delete() }
        terminal.type("atus --short")

        assertEquals("git status --short", terminal.line)
    }

    @Test
    fun forwardDeleteIsOneKey() {
        val terminal = Terminal()

        terminal.controller.onKey(KeyAction.Computer(ComputerKey.FORWARD_DELETE))

        assertEquals(">", terminal.typed.toString())
    }

    /** The program gets the chosen words only, not the bopomofo with deletes behind it. */
    @Test
    fun bopomofoStaysInTheKeyboardUntilTheWordIsChosen() {
        val terminal = Terminal(letters = KeyboardMode.ZHUYIN)

        "ㄅㄚ".forEach { terminal.controller.onKey(KeyAction.Bopomofo(it.toString(), ' ')) }
        terminal.controller.onKey(KeyAction.Backspace)
        terminal.controller.onKey(KeyAction.Bopomofo("ㄚ", ' '))
        terminal.controller.onCandidate(terminal.row.first { it.text == "字" })

        assertEquals("字", terminal.typed.toString())
    }

    /** Sliding over the space bar moves the caret elsewhere. Here there is none to move, so it stays a space. */
    @Test
    fun theSpaceBarIsNoTrackpadInATerminal() {
        assertFalse(Terminal().controller.beginCursor())
        assertTrue(Terminal(ownText = true).controller.beginCursor())
    }

    /** The flag alone does not make a terminal: such a field still deletes its own text, and a hold ends with it. */
    @Test
    fun aTextFieldWithoutSuggestionsDeletesAsBefore() {
        val field = Terminal(ownText = true, prompt = "")
        field.type("abc")

        field.delete(repeats = 9)

        assertEquals("", field.line)
        assertEquals("abc<<<", field.typed.toString())
    }
}
