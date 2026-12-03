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
    fun populatedPartialRowsMatchTheLexiconAndStaySynthetic() {
        // One bopomofo. A longer body such as ㄓㄨ is not stored under that spelling:
        // keysOf restores the key buffer only after every prefix of a syllable, so the
        // second prefix is concatenated onto the first. ㄓ is the key that actually hits.
        val lexicon = PartialLexicon.index(
            listOf(
                UnigramRow.of("注", listOf("ㄓㄨˋ"), -1.2),
                UnigramRow.of("主", listOf("ㄓㄨˇ"), -1.0),
                UnigramRow.of("中", listOf("ㄓㄨㄥ"), -0.4),
            ),
        )
        assertEquals(3, lexicon.wordCount)
        val reading = listOf(SyllableReading("ㄓ", ZhuyinTone.NONE))
        val direct = lexicon.candidates(reading, null)
        assertEquals(listOf("主", "注", "中"), direct.map { it.text })
        assertEquals(listOf(-1, -1, -1), direct.map { it.engineIndex })
        assertEquals(listOf(1, 1, 2), direct.map { it.extra })
        assertTrue(direct.all { it.source == CandidateSource.SYNTHETIC && it.span == 1 && !it.literal })

        val frame = ChiaKeyFrame(
            reading = "",
            composing = "",
            committed = "",
            candidatesVisible = true,
            candidates = listOf("乙", "甲"),
        )
        val preference = CandidatePreference()
        val engine = ChiaKeySelectionEngine(partial = { lexicon })
        val framed = engine.propose(frame, context(preference, rankLocked = false))
        assertEquals(listOf("乙", "甲"), framed.candidates.map { it.text })
        assertEquals(listOf(0, 1), framed.candidates.map { it.engineIndex })
        assertTrue(framed.candidates.all { it.source == CandidateSource.RIME })

        val result = engine.propose(
            frame,
            SelectionContext(
                reading = reading,
                recentText = "",
                userPreference = preference,
                continuations = null,
                rankLocked = false,
            ),
        )
        val words = result.candidates.filter { !it.literal }
        assertEquals(direct, words)
        assertEquals(listOf("主", "注", "中", "ㄓ"), result.candidates.map { it.text })
        assertEquals(listOf(-1, -1, -1, -2), result.candidates.map { it.engineIndex })
        assertTrue(result.candidates.all { it.source == CandidateSource.SYNTHETIC })
        assertTrue(result.candidates.none { it.text == "乙" || it.text == "甲" })
        val literal = result.candidates.last()
        assertTrue(literal.literal)
        assertEquals("ㄓ", literal.reading)
        assertEquals(1, literal.span)
        assertFalse(result.rankLocked)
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
