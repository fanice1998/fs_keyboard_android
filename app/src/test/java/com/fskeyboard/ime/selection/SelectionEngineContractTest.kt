package com.fskeyboard.ime.selection

import android.content.ContextWrapper
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.CandidateController
import com.fskeyboard.ime.candidate.CandidatePreference
import com.fskeyboard.ime.candidate.CandidateSource
import com.fskeyboard.ime.candidate.ImeUiState
import com.fskeyboard.ime.candidate.PartialLexicon
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.candidate.UnigramRow
import com.fskeyboard.ime.engine.ChiaKeyFrame
import com.fskeyboard.ime.engine.ZhuyinEngine
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.rerank.CandidatePipeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * Locks [SelectionEngine.propose]: frame rows keep [Candidate.engineIndex] for
 * [ZhuyinEngine.select], synthetic rows stay negative, and the controller publishes
 * that row without sorting a locked result.
 */
class SelectionEngineContractTest {
    @Test
    fun frameRowsKeepEngineIndexInChiaKeyOrder() {
        val frame = ChiaKeyFrame(
            reading = "",
            composing = "",
            committed = "",
            candidatesVisible = true,
            candidates = listOf("乙", "甲", "你"),
        )
        val preference = CandidatePreference()
        val open = engine().propose(frame, context(preference, rankLocked = false))
        assertEquals(listOf("乙", "甲", "你"), open.candidates.map { it.text })
        assertEquals(listOf(0, 1, 2), open.candidates.map { it.engineIndex })
        assertTrue(open.candidates.all { it.source == CandidateSource.RIME })
        assertFalse(open.rankLocked)

        val locked = engine().propose(frame, context(preference, rankLocked = true))
        assertEquals(open.candidates, locked.candidates)
        assertTrue(locked.rankLocked)
    }

    @Test
    fun partialRowsMatchLexiconOrderAndUseNegativeIndices() {
        val lexicon = PartialLexicon.index(
            listOf(
                UnigramRow.of("天", listOf("ㄊㄧㄢ"), -0.2),
                UnigramRow.of("甜", listOf("ㄊㄧㄢˊ"), -0.4),
                UnigramRow.of("田", listOf("ㄊㄧㄢˊ"), -0.5),
            ),
        )
        val reading = listOf(SyllableReading("ㄊㄧㄢ", ZhuyinTone.NONE))
        val direct = lexicon.candidates(reading, null)
        assertTrue(direct.isNotEmpty())
        val result = ChiaKeySelectionEngine(partial = { lexicon }).propose(
            ChiaKeyFrame.parse(""),
            SelectionContext(
                reading = reading,
                recentText = "",
                userPreference = CandidatePreference(),
                continuations = null,
                rankLocked = false,
            ),
        )
        val words = result.candidates.filter { !it.literal }
        assertEquals(direct.map { it.text }, words.map { it.text })
        assertEquals(direct.map { it.engineIndex }, words.map { it.engineIndex })
        assertEquals(direct.map { it.span }, words.map { it.span })
        assertTrue(words.all { it.engineIndex < 0 && it.source == CandidateSource.SYNTHETIC })
        assertEquals("ㄊㄧㄢ", result.candidates.last().text)
        assertTrue(result.candidates.last().literal)
        assertTrue(result.candidates.last().engineIndex < 0)
        assertFalse(result.rankLocked)

        val locked = ChiaKeySelectionEngine(partial = { lexicon }).propose(
            ChiaKeyFrame.parse(""),
            SelectionContext(
                reading = reading,
                recentText = "前文",
                userPreference = CandidatePreference(),
                continuations = null,
                rankLocked = true,
            ),
        )
        assertEquals(result.candidates.map { it.text }, locked.candidates.map { it.text })
        assertEquals(result.candidates.map { it.engineIndex }, locked.candidates.map { it.engineIndex })
        assertTrue(locked.rankLocked)
    }

    @Test
    fun controllerPublishesTheProposedRowUnchanged() {
        val preferenceSeen = ArrayList<CandidatePreference>()
        val fake = FakeSelectionEngine { context ->
            preferenceSeen += context.userPreference
            SelectionResult(
                candidates = listOf(
                    Candidate("短", engineIndex = 2, span = 1, extra = 5),
                    Candidate("造", engineIndex = -1, source = CandidateSource.SYNTHETIC, extra = 9),
                    Candidate("長", engineIndex = 0, span = 2, extra = 0),
                ),
                rankLocked = true,
            )
        }
        val states = ArrayList<ImeUiState>()
        val controller = controller(fake, states)
        controller.onStartInput(false)
        controller.onKey(KeyAction.Bopomofo("ㄊ", 't'))
        val shown = states.last().candidates.candidates
        assertEquals(listOf("短", "造", "長"), shown.map { it.text })
        assertEquals(listOf(2, -1, 0), shown.map { it.engineIndex })
        assertEquals(CandidateSource.RIME, shown[0].source)
        assertEquals(CandidateSource.SYNTHETIC, shown[1].source)
        assertEquals(CandidateSource.RIME, shown[2].source)
        assertEquals(1, fake.contexts.size)
        assertFalse(fake.contexts.single().rankLocked)
        assertEquals(listOf(SyllableReading("ㄊ", ZhuyinTone.NONE)), fake.contexts.single().reading)
        assertEquals("", fake.contexts.single().recentText)

        controller.onKey(KeyAction.Bopomofo("ㄧ", 'u'))
        assertEquals(2, fake.contexts.size)
        assertSame(preferenceSeen[0], preferenceSeen[1])
        assertEquals(
            listOf(SyllableReading("ㄊㄧ", ZhuyinTone.NONE)),
            fake.contexts[1].reading,
        )
        assertEquals(listOf("短", "造", "長"), states.last().candidates.candidates.map { it.text })
        assertEquals(listOf(2, -1, 0), states.last().candidates.candidates.map { it.engineIndex })
    }

    private fun engine() = ChiaKeySelectionEngine(partial = { PartialLexicon.EMPTY })

    private fun context(preference: CandidatePreference, rankLocked: Boolean): SelectionContext {
        return SelectionContext(
            reading = emptyList(),
            recentText = "recent",
            userPreference = preference,
            continuations = null,
            rankLocked = rankLocked,
        )
    }

    private fun controller(selection: SelectionEngine, states: MutableList<ImeUiState>): CandidateController {
        val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "beginBatchEdit", "endBatchEdit", "setComposingText", "finishComposingText",
                "commitText", "deleteSurroundingText",
                -> true
                "getTextBeforeCursor", "getTextAfterCursor", "getSelectedText", "getExtractedText" -> null
                "setSelection" -> true
                "toString" -> "field"
                "hashCode" -> 1
                "equals" -> false
                else -> null
            }
        } as InputConnection
        return CandidateController(
            context = ContextWrapper(null),
            pipeline = CandidatePipeline(),
            connection = { connection },
            editorInfo = { EditorInfo() },
            onUi = { states.add(it) },
            post = { it.run() },
            clipboard = { null },
            zhuyinEngine = IdleEngine,
            selectionEngine = selection,
        )
    }

    private class FakeSelectionEngine(
        private val onPropose: (SelectionContext) -> SelectionResult,
    ) : SelectionEngine {
        val contexts = ArrayList<SelectionContext>()

        override fun propose(frame: ChiaKeyFrame, context: SelectionContext): SelectionResult {
            contexts += context
            return onPropose(context)
        }
    }

    private object IdleEngine : ZhuyinEngine {
        private val idle = ChiaKeyFrame.parse("")
        override val ready = true
        override fun handleAscii(key: Char) = idle
        override fun handleKey(code: Int) = idle
        override fun select(index: Int) = idle
        override fun acknowledge() = Unit
        override fun reset() = Unit
    }
}
