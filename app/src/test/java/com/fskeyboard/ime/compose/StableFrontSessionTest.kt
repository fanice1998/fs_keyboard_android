package com.fskeyboard.ime.compose

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.CandidateSource
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.engine.ChiaKeyFrame
import com.fskeyboard.ime.engine.EngineSnapshot
import com.fskeyboard.ime.engine.ZhuyinEngine
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.lexicon.Lexicon
import com.fskeyboard.ime.selection.SelectionResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Test

/** The session keeps the front still, and what it sends is what the first chip says. */
class StableFrontSessionTest {
    /** Rows by typed bopomofo. Anything else gets no row. */
    private class Host(val rows: Map<String, List<String>>) : ZhuyinHost {
        var last = EngineSnapshot()
        val commits = ArrayList<String>()
        var asked = 0
        val shown get() = last.candidates.map { it.text }
        override fun mode() = KeyboardMode.ZHUYIN
        override fun commit(text: String) { commits += text }
        override fun apply(snapshot: EngineSnapshot) { last = snapshot }
        override fun edit(block: () -> Unit) = block()
        override fun promote(candidate: Candidate) = Unit
        override fun rememberPhrase(candidate: Candidate) = Unit
        override fun savePreference() = Unit
        override fun createdMatching(reading: String): List<Candidate> = emptyList()
        override fun refreshIdleSuggestions() = Unit
        override fun propose(frame: ChiaKeyFrame, reading: List<SyllableReading>, rankLocked: Boolean): SelectionResult {
            asked += 1
            return result(reading.joinToString("") { it.body + it.tone.mark }, reading.size)
        }

        fun result(key: String, size: Int) = SelectionResult(
            rows[key].orEmpty().map { text ->
                Candidate(
                    text = text,
                    engineIndex = -2,
                    source = CandidateSource.SYNTHETIC,
                    span = text.length,
                    reading = key,
                )
            },
            rankLocked = true,
        )
    }

    private class Timer {
        var job: Runnable? = null
        val settle = DeleteSettle(
            postDelayed = { runnable, _ -> job = runnable },
            removeCallbacks = { runnable -> if (job === runnable) job = null },
        )

        fun fire() {
            val runnable = job ?: return
            job = null
            runnable.run()
        }
    }

    private val rows = mapOf(
        "ㄊㄚ" to listOf("他"),
        "ㄊㄚㄗㄞ" to listOf("他在"),
        "ㄊㄚㄗㄞㄍㄨㄥ" to listOf("他在公"),
        "ㄊㄚㄗㄞㄍㄨㄥㄩ" to listOf("它在公寓", "他"),
        "ㄊㄚㄗㄞㄍㄨㄥㄩㄢ" to listOf("它在公園", "他在"),
        "ㄍㄨㄥ" to listOf("工"),
        "ㄍㄨㄥㄩㄢ" to listOf("公園"),
    )
    private val host = Host(rows)
    private val pause = Timer()
    private val settle = Timer()

    private fun session(withPause: Boolean = true) = ZhuyinCompositionSession(
        Ready, NoLexicon, host, settle = settle.settle, pause = if (withPause) pause.settle else null,
    )

    private fun ZhuyinCompositionSession.type(glyphs: String) {
        for (glyph in glyphs) onKey(KeyAction.Bopomofo(glyph.toString(), ' '))
    }

    @Test
    fun withoutAPauseTimerRowsAreTheEngines() {
        session(withPause = false).type("ㄊㄚㄗㄞㄍㄨㄥㄩ")
        assertEquals("它在公寓", host.shown[0])
    }

    @Test
    fun theFrontStaysWhileTypingAndIsCorrectedAfterThePause() {
        val session = session()
        session.type("ㄊㄚㄗㄞㄍㄨㄥㄩ")
        assertEquals("他在公寓", host.shown[0])
        session.type("ㄢ")
        assertEquals("他在公園", host.shown[0])
        val asked = host.asked
        pause.fire()
        assertEquals(listOf("它在公園", "他在公園"), host.shown.take(2))
        // The pause shows the row the engine already gave; it is not asked again.
        assertEquals(asked, host.asked)
    }

    @Test
    fun anotherKeyRestartsThePause() {
        val session = session()
        session.type("ㄊㄚㄗㄞㄍㄨㄥㄩ")
        val first = pause.job
        assertNotNull(first)
        session.type("ㄢ")
        assertNotNull(pause.job)
        assertNotSame(first, pause.job)
    }

    @Test
    fun aBackgroundReorderDoesNotMoveTheFront() {
        val session = session()
        session.type("ㄊㄚㄗㄞㄍㄨㄥㄩㄢ")
        session.applyDeferred(
            SelectionResult(host.result("ㄊㄚㄗㄞㄍㄨㄥㄩㄢ", 4).candidates.map { it.copy(text = it.text.replace('園', '元')) }, true),
        )
        assertEquals("他在公元", host.shown[0])
        pause.fire()
        assertEquals("它在公元", host.shown[0])
    }

    @Test
    fun aPickLetsTheRestStartFresh() {
        val session = session()
        session.type("ㄊㄚㄗㄞㄍㄨㄥㄩㄢ")
        session.acceptCandidate(host.last.candidates.first { it.text == "他在" })
        assertEquals("他在ㄍㄨㄥㄩㄢ", host.last.preedit)
        assertEquals("公園", host.shown[0])
    }

    @Test
    fun aTapSendsTheChipAndNothingIsLeftWaiting() {
        val session = session()
        session.type("ㄊㄚㄗㄞㄍㄨㄥㄩㄢ")
        session.acceptCandidate(host.last.candidates[0])
        assertEquals(listOf("他在公園"), host.commits)
        assertNull(pause.job)
    }

    @Test
    fun deletingKeepsTheFrontAndTheRedoShowsTheEngineRow() {
        val session = session()
        session.type("ㄊㄚㄗㄞㄍㄨㄥㄩㄢ")
        session.onBackspace()
        assertEquals("他在公寓", host.shown[0])
        assertNull(pause.job)
        settle.fire()
        assertEquals("它在公寓", host.shown[0])
    }

    @Test
    fun afterAHeldDeleteTheEngineRowIsShownAndTypingGoesOnFromIt() {
        val session = session()
        session.type("ㄊㄚㄗㄞㄍㄨㄥㄩㄢ")
        session.onBackspace(repeat = true)
        assertEquals(emptyList<String>(), host.shown)
        assertNull(pause.job)
        session.refreshAfterHold()
        assertEquals("它在公寓", host.shown[0])
        session.type("ㄢ")
        assertEquals("它在公園", host.shown[0])
    }

    private object Ready : ZhuyinEngine {
        private val idle = ChiaKeyFrame.parse("")
        override val ready = true
        override fun handleAscii(key: Char) = idle
        override fun handleKey(code: Int) = idle
        override fun select(index: Int) = idle
        override fun acknowledge() = Unit
        override fun reset() = Unit
    }

    private object NoLexicon : Lexicon {
        override fun following(before: String): List<String> = emptyList()
        override fun partialCandidates(readings: List<SyllableReading>): List<Candidate> = emptyList()
    }
}
