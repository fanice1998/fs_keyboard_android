package com.fskeyboard.ime.compose

import com.fskeyboard.ime.selection.ZhuyinSelection
import com.fskeyboard.ime.selection.ManualTimer
import com.fskeyboard.ime.selection.ScriptedDecoder
import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.CandidateSource
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.engine.EngineSnapshot
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Test

/** The session keeps the front still, and what it sends is what the first chip says. */
class StableFrontSessionTest {
    private class Host : ZhuyinHost {
        var last = EngineSnapshot()
        val commits = ArrayList<String>()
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
    }

    private val rows = mapOf(
        "ㄊㄚ" to listOf("他"),
        "ㄊㄚㄗㄞ" to listOf("他在"),
        "ㄊㄚㄗㄞㄍㄨㄥ" to listOf("他在公"),
        "ㄊㄚㄗㄞㄍㄨㄥㄩ" to listOf("它在公寓"),
        "ㄊㄚㄗㄞㄍㄨㄥㄩㄢ" to listOf("它在公園"),
        "ㄍㄨㄥ" to listOf("工"),
        "ㄍㄨㄥㄩㄢ" to listOf("公園"),
    )
    /** Sentences by typed bopomofo. Anything else gets none. */
    private val decoder = ScriptedDecoder { rows[it].orEmpty() }
    private val host = Host()
    private val pause = ManualTimer()
    private lateinit var selection: ZhuyinSelection

    private fun session(holdFront: Boolean = true): ZhuyinCompositionSession {
        selection = ZhuyinSelection(decoder, slips = { null }, later = pause.later, holdFront = holdFront)
        return ZhuyinCompositionSession({ emptyList() }, host, selection, decoder)
    }

    private fun ZhuyinCompositionSession.type(glyphs: String) {
        for (glyph in glyphs) onKey(KeyAction.Bopomofo(glyph.toString(), ' '))
    }

    @Test
    fun withoutHoldingTheFrontRowsAreTheEngines() {
        session(holdFront = false).type("ㄊㄚㄗㄞㄍㄨㄥㄩ")
        assertEquals("它在公寓", host.shown[0])
    }

    @Test
    fun theFrontStaysWhileTypingAndIsCorrectedAfterThePause() {
        val session = session()
        session.type("ㄊㄚㄗㄞㄍㄨㄥㄩ")
        assertEquals("他在公寓", host.shown[0])
        session.type("ㄢ")
        assertEquals("他在公園", host.shown[0])
        val asked = decoder.asked.size
        pause.fire()
        assertEquals(listOf("它在公園", "他在公園"), host.shown.take(2))
        // The pause shows the row the engine already gave; it is not asked again.
        assertEquals(asked, decoder.asked.size)
    }

    @Test
    fun anotherKeyRestartsThePause() {
        val session = session()
        session.type("ㄊㄚㄗㄞㄍㄨㄥㄩ")
        val first = pause.queued
        assertNotNull(first)
        session.type("ㄢ")
        assertNotNull(pause.queued)
        assertNotSame(first, pause.queued)
    }

    @Test
    fun aBackgroundReorderDoesNotMoveTheFront() {
        val session = session()
        session.type("ㄊㄚㄗㄞㄍㄨㄥㄩㄢ")
        decoder.improve("它在公元")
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
        assertNull(pause.queued)
    }

    @Test
    fun enterBeforeThePauseSendsTheEnginesSentence() {
        val session = session()
        session.type("ㄊㄚㄗㄞㄍㄨㄥㄩㄢ")
        assertEquals("他在公園", host.shown[0])
        session.onEnter()
        assertEquals(listOf("它在公園"), host.commits)
    }

    @Test
    fun deletingKeepsTheFrontAndTheRedoShowsTheEngineRow() {
        val session = session()
        session.type("ㄊㄚㄗㄞㄍㄨㄥㄩㄢ")
        session.onBackspace()
        assertEquals("他在公寓", host.shown[0])
        pause.fire()
        assertEquals("它在公寓", host.shown[0])
    }

    @Test
    fun afterAHeldDeleteTheEngineRowIsShownAndTypingGoesOnFromIt() {
        val session = session()
        session.type("ㄊㄚㄗㄞㄍㄨㄥㄩㄢ")
        session.onBackspace(repeat = true)
        assertEquals(emptyList<String>(), host.shown)
        assertNull(pause.queued)
        session.refreshAfterHold()
        assertEquals("它在公寓", host.shown[0])
        session.type("ㄢ")
        assertEquals("它在公園", host.shown[0])
    }
}
