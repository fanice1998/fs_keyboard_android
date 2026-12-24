package com.fskeyboard.ime.compose

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.engine.EngineSnapshot
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.selection.ManualTimer
import com.fskeyboard.ime.selection.ScriptedDecoder
import com.fskeyboard.ime.selection.ZhuyinSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A delete looks up the typed keys only. The neighbouring keys are looked up once deleting stops. */
class DeleteSessionTest {
    private class Fixture {
        /** How often the neighbouring keys were asked for. */
        var calls = 0
        var keyDown = false
        val timer = ManualTimer()
        val host = DeleteHost()
        val decoder = ScriptedDecoder {
            mapOf("ㄋㄧˇ" to listOf("你"), "ㄋㄧˇㄏㄠ" to listOf("你好"), "ㄋㄧˇㄏㄠˇ" to listOf("你好"), "ㄋㄧˇㄏ" to listOf("你好"))[it]
                .orEmpty()
        }
        val selection = ZhuyinSelection(
            decoder,
            neighbours = { _ ->
                calls += 1
                null
            },
            later = timer.later,
            deleteKeyDown = { keyDown },
        )
        val session = ZhuyinCompositionSession({ emptyList() }, host, selection, decoder)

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
        assertNotNull(f.timer.queued)
        f.timer.fire()
        assertEquals(before + 1, f.calls)
        // The redo does not queue another one.
        assertNull(f.timer.queued)
    }

    @Test
    fun anotherKeyBeforeTheDelayCancelsTheRedo() {
        val f = Fixture()
        f.type("ㄋㄧˇㄏㄠˇ")
        f.session.onBackspace()
        assertNotNull(f.timer.queued)
        f.type("ㄠ")
        assertNull(f.timer.queued)
    }

    @Test
    fun theFullLookupWaitsWhileTheKeyIsStillDown() {
        val f = Fixture()
        f.type("ㄋㄧˇㄏㄠˇ")
        f.keyDown = true
        f.session.onBackspace()
        val before = f.calls
        f.timer.fire()
        assertEquals(before, f.calls)
        f.keyDown = false
        f.selection.deleteReleased()
        assertEquals(before + 1, f.calls)
        f.selection.deleteReleased()
        assertEquals(before + 1, f.calls)
    }

    @Test
    fun aHeldDeleteLooksNothingUpAndTheReleaseDoesTheFullLookupOnce() {
        val f = Fixture()
        f.type("ㄋㄧˇㄏㄠˇㄏㄠˇ")
        f.session.onBackspace()
        val lookups = f.decoder.queries.size
        val full = f.calls
        repeat(3) { f.session.onBackspace(repeat = true) }
        assertEquals(lookups, f.decoder.queries.size)
        assertEquals(emptyList<Candidate>(), f.host.last.candidates)
        assertNull(f.timer.queued)
        f.session.refreshAfterHold()
        f.session.refreshAfterHold()
        assertEquals(lookups + 1, f.decoder.queries.size)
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
        val before = f.decoder.cancels
        f.session.onBackspace(repeat = true)
        assertTrue(f.decoder.cancels > before)
    }

    @Test
    fun anotherDeleteReplacesTheQueuedRedo() {
        val f = Fixture()
        f.type("ㄋㄧˇㄏㄠˇ")
        f.session.onBackspace()
        val first = f.timer.queued
        f.session.onBackspace()
        assertNotNull(f.timer.queued)
        assertTrue(first !== f.timer.queued)
    }
}

private class DeleteHost : ZhuyinHost {
    var last = EngineSnapshot()
    val sent = ArrayList<String>()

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
}
