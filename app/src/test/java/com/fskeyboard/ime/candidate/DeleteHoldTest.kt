package com.fskeyboard.ime.candidate

import android.content.ContextWrapper
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.fskeyboard.ime.engine.ChiaKeyFrame
import com.fskeyboard.ime.engine.UnavailableZhuyinEngine
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.rerank.CandidatePipeline
import com.fskeyboard.ime.selection.SelectionContext
import com.fskeyboard.ime.selection.SelectionEngine
import com.fskeyboard.ime.selection.SelectionResult
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A held delete key only deletes. The row is looked up once, after the finger lifts. */
class DeleteHoldTest {
    /** Remembers every reading it was asked for and answers with one row that names it. */
    private class Selection : SelectionEngine {
        val asked = ArrayList<String>()

        override fun propose(frame: ChiaKeyFrame, context: SelectionContext): SelectionResult {
            if (context.reading.isEmpty()) return SelectionResult(emptyList(), rankLocked = false)
            val reading = context.reading.joinToString("") { it.body + it.tone.mark }
            asked += reading
            val row = Candidate("字$reading", engineIndex = -1, source = CandidateSource.SYNTHETIC, span = context.reading.size, reading = reading)
            return SelectionResult(listOf(row), rankLocked = true)
        }
    }

    /** A field that reports its caret after each key, as an app does. */
    private class Rig(text: String = "", letters: KeyboardMode = KeyboardMode.ZHUYIN) {
        val selection = Selection()
        val posted = ArrayList<Runnable>()
        val field = StringBuilder(text)
        var composing = ""
        val states = ArrayList<ImeUiState>()
        private val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
            InvocationHandler { proxy, method, args ->
                when (method.name) {
                    "getTextBeforeCursor" -> field.toString() + composing
                    "setComposingText" -> true.also { composing = args[0].toString() }
                    "finishComposingText" -> true.also {
                        field.append(composing)
                        composing = ""
                    }
                    "commitText" -> true.also {
                        field.append(args[0].toString())
                        composing = ""
                    }
                    "deleteSurroundingText" -> true.also { field.setLength(maxOf(0, field.length - args[0] as Int)) }
                    "hashCode" -> 1
                    "equals" -> proxy === args[0]
                    "toString" -> "field"
                    else -> null
                }
            },
        ) as InputConnection
        val controller = CandidateController(
            context = ContextWrapper(null),
            pipeline = CandidatePipeline(),
            connection = { connection },
            editorInfo = { EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT } },
            onUi = { states += it },
            post = { posted += it },
            letterMode = { letters },
            clipboard = { null },
            continuations = nextWords(),
            zhuyinEngine = UnavailableZhuyinEngine(ready = true),
            selectionEngine = selection,
        )

        init {
            controller.onStartInput(restarting = false)
        }

        val shown: List<String> get() = states.last().candidates.candidates.map { it.text }

        fun key(action: KeyAction) {
            val before = field.length + composing.length
            controller.onKey(action)
            val now = field.length + composing.length
            if (now == before) return
            val from = if (composing.isEmpty()) -1 else field.length
            controller.onUpdateSelection(before, before, now, now, from, if (composing.isEmpty()) -1 else now)
        }

        fun type(glyphs: String) = glyphs.forEach { key(KeyAction.Bopomofo(it.toString(), ' ')) }

        fun word(letters: String) = letters.forEach { key(KeyAction.Character(it)) }

        /** The touch that deletes once, then [repeats] from the hold timer. */
        fun hold(repeats: Int) {
            controller.beginDeletePress()
            key(KeyAction.Backspace)
            repeat(repeats) {
                controller.beginDeleteHold()
                key(KeyAction.Backspace)
            }
        }

        fun lift() = controller.endDeletePress()

        fun runPosted() {
            val now = posted.toList()
            posted.clear()
            now.forEach { it.run() }
        }
    }

    @Test
    fun repeatedDeletesSelectNothingAndLeaveNoStaleRow() {
        val rig = Rig()
        rig.type("ㄋㄧˇㄏㄠˇㄇㄚ")
        rig.hold(0)
        rig.selection.asked.clear()
        for (left in listOf("ㄋㄧˇㄏㄠˇ", "ㄋㄧˇㄏㄠ", "ㄋㄧˇㄏ")) {
            rig.controller.beginDeleteHold()
            rig.key(KeyAction.Backspace)
            assertEquals(left, rig.composing)
            assertEquals(left, rig.states.last().preview)
            assertEquals(emptyList<String>(), rig.shown)
            assertTrue(rig.states.last().hasUnconfirmedText)
        }
        assertEquals(emptyList<String>(), rig.selection.asked)
    }

    @Test
    fun liftingTheFingerSelectsOnceForWhatIsLeft() {
        val rig = Rig()
        rig.type("ㄋㄧˇㄏㄠˇ")
        rig.hold(2)
        rig.selection.asked.clear()
        rig.lift()
        assertEquals(emptyList<String>(), rig.selection.asked)
        rig.runPosted()
        rig.runPosted()
        assertEquals("ㄋㄧˇ", rig.composing)
        assertEquals(listOf("ㄋㄧˇ"), rig.selection.asked)
        assertEquals(listOf("字ㄋㄧˇ"), rig.shown)
    }

    @Test
    fun aKeyRightAfterTheHoldLooksUpItsOwnRowOnly() {
        val rig = Rig()
        rig.type("ㄋㄧˇㄏㄠˇ")
        rig.hold(1)
        rig.lift()
        rig.selection.asked.clear()
        rig.type("ㄞ")
        rig.runPosted()
        assertEquals(listOf("ㄋㄧˇㄏㄞ"), rig.selection.asked)
        assertEquals(listOf("字ㄋㄧˇㄏㄞ"), rig.shown)
        assertEquals("ㄋㄧˇㄏㄞ", rig.composing)
    }

    @Test
    fun typingOnAfterTheHoldIsLikeTypingItFresh() {
        val rig = Rig()
        rig.type("ㄋㄧˇㄏㄠˇㄇㄚ")
        rig.hold(3)
        rig.lift()
        rig.runPosted()
        rig.type("ㄞˊ")
        val fresh = Rig()
        fresh.type("ㄋㄧˇㄏㄞˊ")
        assertEquals(fresh.composing, rig.composing)
        assertEquals(fresh.shown, rig.shown)
    }

    @Test
    fun aSingleTapStillSelectsAtOnce() {
        val rig = Rig()
        rig.type("ㄋㄧˇㄏㄠˇ")
        rig.selection.asked.clear()
        rig.hold(0)
        assertEquals(listOf("ㄋㄧˇㄏㄠ"), rig.selection.asked)
        assertEquals(listOf("字ㄋㄧˇㄏㄠ"), rig.shown)
        rig.lift()
        rig.runPosted()
        assertEquals(1, rig.selection.asked.size)
    }

    @Test
    fun aSecondPressAfterAHoldIsATapAgain() {
        val rig = Rig()
        rig.type("ㄋㄧˇㄏㄠˇ")
        rig.hold(1)
        rig.lift()
        rig.selection.asked.clear()
        rig.hold(0)
        rig.lift()
        rig.runPosted()
        assertEquals(listOf("ㄋㄧˇ"), rig.selection.asked)
        assertEquals(listOf("字ㄋㄧˇ"), rig.shown)
    }

    @Test
    fun deletingSentTextOffersNextWordsOnlyAfterTheHold() {
        val rig = Rig("我們我們我們")
        assertEquals(listOf("說"), rig.shown)
        rig.controller.beginDeletePress()
        rig.controller.beginDeleteHold()
        rig.key(KeyAction.Backspace)
        val drawn = rig.states.size
        repeat(3) {
            rig.controller.beginDeleteHold()
            rig.key(KeyAction.Backspace)
            assertEquals(emptyList<String>(), rig.shown)
        }
        // The row was emptied once. The other repeats draw nothing.
        assertEquals(drawn, rig.states.size)
        assertEquals("我們", rig.field.toString())
        rig.lift()
        rig.runPosted()
        assertEquals(drawn + 1, rig.states.size)
        assertEquals(listOf("說"), rig.shown)
    }

    @Test
    fun aHoldThatRunsPastTheCompositionKeepsDeletingTheField() {
        val rig = Rig("我們好")
        rig.type("ㄋㄧˇ")
        rig.hold(3)
        assertEquals("", rig.composing)
        assertEquals("我們", rig.field.toString())
        assertEquals(emptyList<String>(), rig.shown)
        rig.lift()
        rig.runPosted()
        assertEquals(listOf("說"), rig.shown)
    }

    @Test
    fun anEnglishWordIsCompletedAgainAfterTheHold() {
        val rig = Rig(letters = KeyboardMode.LATIN)
        rig.word("hello")
        assertEquals("hello", rig.composing)
        rig.hold(1)
        assertEquals("hel", rig.composing)
        assertEquals(emptyList<String>(), rig.shown)
        rig.lift()
        rig.runPosted()
        assertEquals("hel", rig.composing)
        assertEquals("hel", rig.shown.first())
    }

    @Test
    fun anotherFieldForgetsTheHold() {
        val rig = Rig("我們")
        rig.controller.beginDeletePress()
        rig.controller.beginDeleteHold()
        rig.controller.onFinishInput()
        rig.controller.onStartInput(restarting = false)
        assertEquals(listOf("說"), rig.shown)
    }
}

private fun nextWords(): WordContinuations = WordContinuations.open(compiledPairs(Triple("我們", "說", -0.2f)))!!
