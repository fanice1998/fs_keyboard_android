package com.fskeyboard.ime.candidate

import android.content.ContextWrapper
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.fskeyboard.ime.selection.Decoder
import com.fskeyboard.ime.selection.ScriptedDecoder
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Test

/** With the switch on, the next words after a finished text come once more in 會意's order. */
class NextWordsRowTest {
    private class Rig(text: String, on: Boolean, inputType: Int = InputType.TYPE_CLASS_TEXT) {
        val asked = ArrayList<Pair<String, List<String>>>()
        val answers = ArrayList<(List<String>) -> Unit>()
        val states = ArrayList<ImeUiState>()
        private val decoder = object : Decoder by ScriptedDecoder({ listOf("字$it") }) {
            override fun nextWords(context: String, tables: List<String>, answer: (List<String>) -> Unit) {
                asked += context to tables
                answers += answer
            }
        }
        private val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
            InvocationHandler { proxy, method, args ->
                when (method.name) {
                    "getTextBeforeCursor" -> text
                    "hashCode" -> 1
                    "equals" -> proxy === args[0]
                    "toString" -> "field"
                    else -> null
                }
            },
        ) as InputConnection
        val controller = CandidateController(
            context = ContextWrapper(null),
            connection = { connection },
            editorInfo = { EditorInfo().apply { this.inputType = inputType } },
            onUi = { states += it },
            post = { it.run() },
            clipboard = { null },
            continuations = WordContinuations.open(compiledPairs(Triple("我們", "說", -0.2f), Triple("我們", "去", -0.5f)))!!,
            decoder = decoder,
            nextWordsByContext = { on },
        )

        init {
            controller.onStartInput(restarting = false)
        }

        val shown: List<String> get() = states.last().candidates.candidates.filter { !it.literal }.map { it.text }
    }

    @Test
    fun offTheTablesAloneAreShown() {
        val rig = Rig("今天我們", on = false)
        assertEquals(listOf("說", "去"), rig.shown)
        assertEquals(emptyList<Pair<String, List<String>>>(), rig.asked)
    }

    @Test
    fun onTheTablesComeFirstAndThenTheOrderOfTheText() {
        val rig = Rig("今天我們", on = true)
        assertEquals(listOf("說", "去"), rig.shown)
        assertEquals(listOf("今天我們" to listOf("說", "去")), rig.asked)
        rig.answers.single()(listOf("一起", "去", "說"))
        assertEquals(listOf("一起", "去", "說"), rig.shown)
        // The same text again is not asked again.
        rig.controller.onStartInput(restarting = true)
        assertEquals(listOf("一起", "去", "說"), rig.shown)
        assertEquals(1, rig.asked.size)
    }

    @Test
    fun aPasswordOrTextThatEndsInASpaceIsNotAskedAbout() {
        assertEquals(0, Rig("今天我們", on = true, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD).asked.size)
        assertEquals(0, Rig("今天我們 ", on = true).asked.size)
        assertEquals(0, Rig("hello", on = true).asked.size)
    }
}
