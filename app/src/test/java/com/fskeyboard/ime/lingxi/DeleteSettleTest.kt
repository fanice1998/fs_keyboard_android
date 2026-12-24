package com.fskeyboard.ime.lingxi

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.CandidatePreference
import com.fskeyboard.ime.candidate.PartialLexicon
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.compose.DeleteSettle
import com.fskeyboard.ime.compose.ZhuyinCompositionSession
import com.fskeyboard.ime.compose.ZhuyinHost
import com.fskeyboard.ime.engine.ChiaKeyFrame
import com.fskeyboard.ime.engine.EngineSnapshot
import com.fskeyboard.ime.engine.ZhuyinEngine
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.lexicon.Lexicon
import com.fskeyboard.ime.selection.ChiaKeySelectionEngine
import com.fskeyboard.ime.selection.SelectionContext
import com.fskeyboard.ime.selection.SelectionResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Deleting skips the neighbour-key readings; the full lookup comes back once the user stops. */
class DeleteSettleTest {
    private class Fixture {
        var calls = 0
        var queued: Runnable? = null
        val host = SettleHost()
        val session: ZhuyinCompositionSession

        init {
            val syllables = listOf("ㄋㄧˇ", "ㄏㄠˇ")
            val bytes = encodeLexicon(
                syllables,
                listOf(
                    LexiconRow(intArrayOf(0), "你", 0.5f, 0),
                    LexiconRow(intArrayOf(1), "好", 0.5f, 0),
                    LexiconRow(intArrayOf(0, 1), "你好", 0.5f, 0),
                ),
            )
            val lm = LingxiLm(byteArrayOf(), intArrayOf(0), floatArrayOf(), intArrayOf(0), byteArrayOf(), byteArrayOf())
            val engine = LingxiEngine(LingxiTables(decodeLexicon(bytes), lm, LingxiCensus(1, 1, 1, 1, 1, 1)), null)
            val slot = LingxiSlot()
            slot.engine = engine
            host.attach(
                ChiaKeySelectionEngine(
                    partial = { PartialLexicon.EMPTY },
                    lingxi = slot,
                    alternatives = { _ ->
                        calls += 1
                        null
                    },
                ),
            )
            val settle = DeleteSettle(
                postDelayed = { job, _ -> queued = job },
                removeCallbacks = { job -> if (queued === job) queued = null },
            )
            session = ZhuyinCompositionSession(SettleReadyEngine, SettleNoLexicon, host, slot, settle = settle)
        }

        fun type(glyphs: String) {
            for (glyph in glyphs) session.onKey(KeyAction.Bopomofo(glyph.toString(), ' '))
        }
    }

    @Test
    fun deleteLookupSkipsNeighbourReadings() {
        val f = Fixture()
        f.type("ㄋㄧˇㄏㄠˇ")
        assertTrue(f.calls > 0)
        val typed = f.calls
        assertTrue(f.session.onBackspace())
        assertEquals(typed, f.calls)
    }

    @Test
    fun typingKeyStillAsksForNeighbourReadings() {
        val f = Fixture()
        f.type("ㄋㄧˇㄏ")
        val before = f.calls
        f.type("ㄠ")
        assertTrue(f.calls > before)
    }

    @Test
    fun stoppingRedoesTheLookupWithNeighbourReadings() {
        val f = Fixture()
        f.type("ㄋㄧˇㄏㄠˇ")
        f.session.onBackspace()
        val before = f.calls
        val job = f.queued
        assertNotNull(job)
        // A Handler drops a job once it runs; the fake keeps it until told.
        f.queued = null
        job!!.run()
        assertEquals(before + 1, f.calls)
        // The redo does not queue another one.
        assertNull(f.queued)
    }

    @Test
    fun anotherKeyBeforeTheDelayCancelsTheRedo() {
        val f = Fixture()
        f.type("ㄋㄧˇㄏㄠˇ")
        f.session.onBackspace()
        assertNotNull(f.queued)
        f.type("ㄠ")
        assertNull(f.queued)
    }

    @Test
    fun theFullLookupWaitsWhileTheKeyIsStillDown() {
        val f = Fixture()
        f.type("ㄋㄧˇㄏㄠˇ")
        f.host.keyDown = true
        f.session.onBackspace()
        val before = f.calls
        f.queued!!.run()
        assertEquals(before, f.calls)
        f.host.keyDown = false
        f.session.deleteReleased()
        assertEquals(before + 1, f.calls)
        f.session.deleteReleased()
        assertEquals(before + 1, f.calls)
    }

    @Test
    fun aHeldDeleteLooksNothingUpAndTheReleaseDoesTheFullLookupOnce() {
        val f = Fixture()
        f.type("ㄋㄧˇㄏㄠˇㄏㄠˇ")
        f.session.onBackspace()
        val lookups = f.host.proposed
        val full = f.calls
        repeat(3) { f.session.onBackspace(repeat = true) }
        assertEquals(lookups, f.host.proposed)
        assertEquals(emptyList<Candidate>(), f.host.last.candidates)
        assertNull(f.queued)
        f.session.refreshAfterHold()
        f.session.refreshAfterHold()
        assertEquals(lookups + 1, f.host.proposed)
        assertEquals(full + 1, f.calls)
        val fresh = Fixture()
        fresh.type("ㄋㄧˇㄏㄠ")
        assertEquals(fresh.host.last.preedit, f.host.last.preedit)
        assertEquals(fresh.host.last.candidates, f.host.last.candidates)
        assertTrue(f.host.last.candidates.any { it.text == "你好" })
    }

    @Test
    fun enterBeforeTheReleaseLookupStillSendsHanzi() {
        val f = Fixture()
        f.type("ㄋㄧˇㄏㄠˇㄏ")
        f.session.onBackspace()
        f.type("ㄏ")
        f.session.onBackspace(repeat = true)
        assertTrue(f.session.onEnter())
        assertEquals(listOf("你好"), f.host.sent)
    }

    @Test
    fun aHoldDropsAReorderStillRunningForTheLongerReading() {
        val f = Fixture()
        f.type("ㄋㄧˇㄏㄠˇ")
        val before = f.host.invalidated
        f.session.onBackspace(repeat = true)
        assertEquals(before + 1, f.host.invalidated)
    }

    @Test
    fun anotherDeleteReplacesTheQueuedRedo() {
        val f = Fixture()
        f.type("ㄋㄧˇㄏㄠˇ")
        f.session.onBackspace()
        val first = f.queued
        f.session.onBackspace()
        assertNotNull(f.queued)
        assertTrue(first !== f.queued)
    }
}

private class SettleHost : ZhuyinHost {
    private lateinit var selection: ChiaKeySelectionEngine
    var keyDown = false
    var proposed = 0
    var invalidated = 0
    var last = EngineSnapshot()
    val sent = ArrayList<String>()

    fun attach(engine: ChiaKeySelectionEngine) {
        selection = engine
    }

    override fun mode(): KeyboardMode = KeyboardMode.ZHUYIN
    override fun commit(text: String) {
        sent += text
    }
    override fun apply(snapshot: EngineSnapshot) {
        last = snapshot
    }
    override fun edit(block: () -> Unit) = block()
    override fun promote(candidate: Candidate) = Unit
    override fun rememberPhrase(candidate: Candidate) = Unit
    override fun savePreference() = Unit
    override fun createdMatching(reading: String): List<Candidate> = emptyList()
    override fun refreshIdleSuggestions() = Unit
    override fun propose(
        frame: ChiaKeyFrame,
        reading: List<SyllableReading>,
        rankLocked: Boolean,
    ): SelectionResult {
        proposed += 1
        return selection.propose(
            frame,
            SelectionContext(
                reading = reading,
                recentText = "",
                userPreference = CandidatePreference(),
                continuations = null,
                rankLocked = rankLocked,
            ),
        )
    }

    override fun noteKeyStarted(nanos: Long) = selection.noteKeyStarted(nanos)
    override fun resetSelection() = selection.resetHint()
    override fun invalidateSelection() {
        invalidated += 1
        selection.invalidate()
    }
    override fun noteDeleting() = selection.noteDeleting()
    override fun deleteKeyDown(): Boolean = keyDown
}

private object SettleReadyEngine : ZhuyinEngine {
    private val idle = ChiaKeyFrame.parse("")
    override val ready = true
    override fun handleAscii(key: Char) = idle
    override fun handleKey(code: Int) = idle
    override fun select(index: Int) = idle
    override fun acknowledge() = Unit
    override fun reset() = Unit
}

private object SettleNoLexicon : Lexicon {
    override fun following(before: String): List<String> = emptyList()
    override fun partialCandidates(readings: List<SyllableReading>): List<Candidate> = emptyList()
}
