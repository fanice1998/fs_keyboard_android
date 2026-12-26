package com.fskeyboard.ime.keyboard

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.compose.ZhuyinCompositionSession
import com.fskeyboard.ime.compose.ZhuyinHost
import com.fskeyboard.ime.engine.EngineSnapshot
import com.fskeyboard.ime.readProjectFile
import com.fskeyboard.ime.selection.DecoderContract.Word
import com.fskeyboard.ime.selection.DecoderContract.Words
import com.fskeyboard.ime.selection.KeySwap
import com.fskeyboard.ime.selection.ZhuyinSelection
import com.fskeyboard.ime.selection.feixueOf
import org.junit.Assert.assertEquals
import org.junit.Test

/** From the keys to the row, with a few words: whole words typed with several slips. */
class SlipSessionTest {
    private val table = SyllableTable.parse(readProjectFile("src/main/assets/zhuyin/syllables.tsv").lineSequence())
    private val areas = ZhuyinLayout.rows.flatMapIndexed { row, line ->
        line.mapIndexed { column, key -> KeyArea(key.label, column + listOf(0f, 1f / 3, 2f / 3, 0f)[row] + 0.5f, row + 0.5f, 1f, 1f) }
    }
    private val decoder = feixueOf(
        Words(
            listOf(
                Word("今天", "ㄐㄧㄣ ㄊㄧㄢ"), Word("在", "ㄗㄞˋ"), Word("砸", "ㄗㄚˊ"), Word("哪", "ㄋㄚˇ"), Word("你", "ㄋㄧˇ"),
                Word("哪裡", "ㄋㄚˇ ㄌㄧˇ"), Word("裡", "ㄌㄧˇ"),
            ),
            mapOf("今天" to 0.01, "在" to 0.02, "砸" to 1e-6, "哪" to 0.005, "你" to 0.01, "哪裡" to 0.005, "裡" to 0.001),
            mapOf(("今天" to "在") to 0.2, ("在" to "哪") to 0.2, ("在" to "哪裡") to 0.2),
        ),
    )

    private class Host : ZhuyinHost {
        var row: List<Candidate> = emptyList()
        var sent = ""
        override fun mode() = KeyboardMode.ZHUYIN
        override fun recentCommitted() = sent
        override fun commit(text: String) {
            sent += text
        }
        override fun apply(snapshot: EngineSnapshot) {
            row = snapshot.candidates
        }
        override fun edit(block: () -> Unit) = block()
        override fun promote(candidate: Candidate) = Unit
        override fun rememberPhrase(candidate: Candidate) = Unit
        override fun savePreference() = Unit
        override fun createdMatching(reading: String): List<Candidate> = emptyList()
        override fun refreshIdleSuggestions() = Unit
    }

    private val host = Host()

    private fun type(keys: String): ZhuyinCompositionSession {
        val slips = KeySlips(table)
        val model = ConfusionModel(areas)
        val session = ZhuyinCompositionSession(
            { emptyList() }, host, ZhuyinSelection(decoder, slips = { slips.read(it, model) }), decoder, corrector = ZhuyinCorrector(table),
            keyPrior = KeyPrior(table),
        )
        for (glyph in keys) {
            val label = glyph.toString()
            val nearby = TouchModel.withAdjacent(listOf(NearbyKey(label, 1f)), label, areas)
            session.onKey(KeyAction.Bopomofo(label, ZhuyinLayout.keys.first { it.label == label }.key, nearby))
        }
        return session
    }

    @Test
    fun everySyllableMayHaveASlip() {
        type("ㄍㄧㄣㄊㄧㄞ")
        assertEquals("今天", host.row.first().text)
        val session = type("ㄍㄧㄣㄊㄧㄞㄗㄚㄋ˙ˇ")
        assertEquals("今天在哪", host.row.first().text)
        assertEquals("only the last tone counts, the rest is as typed", "ㄍㄧㄣㄊㄧㄞㄗㄚㄋˇ", session.previewReading)
        assertEquals("the chip with the bopomofo too", session.previewReading, host.row.first { it.literal }.text)
    }

    @Test
    fun aWordPickedForTheFrontLeavesTheRestAsTyped() {
        val session = type("ㄍㄧㄣㄊㄧㄞㄗㄞ")
        session.acceptCandidate(host.row.first { it.text == "今天" })
        assertEquals("今天", session.previewComposing)
        assertEquals("ㄗㄞ", session.previewReading)
        session.onBackspace()
        assertEquals("delete brings back what was typed, not the repair", "ㄍㄧㄣㄊㄧㄞㄗㄞ", session.previewReading)
        assertEquals("今天在", host.row.first().text)
    }

    @Test
    fun aKeyTooManyOrInTheWrongOrderLeavesTheWordWhole() {
        type("ㄐㄧㄣㄧㄊㄢㄗㄞ")
        assertEquals("今天在", host.row.first().text)
        type("ㄐㄧㄣㄊㄧㄢㄗㄞㄋㄚㄞㄌㄧ")
        assertEquals("今天在哪裡", host.row.first().text)
    }

    @Test
    fun enterSendsACorrectedSentenceWithAnotherNumberOfSyllables() {
        val session = type("ㄐㄧㄣㄊㄧㄢㄗㄞㄋㄚㄞㄌㄧ")
        session.onEnter()
        assertEquals("今天在哪裡", host.sent)
        assertEquals(false, session.hasComposition)
    }

    @Test
    fun aTouchBetweenTwoKeysGoesByTheWordsInFront() {
        val session = type("ㄐㄧㄣㄊㄧㄢㄗㄞ")
        assertEquals("在哪, 在哪裡", "ㄋ", between("ㄋ", "ㄊ", session.nextTouchPrior()))
        assertEquals("the syllable alone says 他 before 哪", "ㄊ", between("ㄋ", "ㄊ", session.nextKeyPrior()))
        assertEquals("the middle of a key is safe", "ㄊ", at("ㄊ", session.nextTouchPrior()))
        session.dropChain()
        host.sent = "今天"
        assertEquals("with nothing open the text sent before counts", 1f, session.nextTouchPrior()!!.getValue("ㄗ"))
        host.sent = "哪"
        assertEquals("nothing was seen after 哪", session.nextKeyPrior(), session.nextTouchPrior())
    }

    private fun area(label: String) = areas.first { it.label == label }

    private fun at(label: String, prior: Map<String, Float>?) = TouchModel.sense(area(label).centerX, area(label).centerY, areas, prior = prior)

    private fun between(one: String, other: String, prior: Map<String, Float>?): String? {
        val a = area(one)
        val b = area(other)
        return TouchModel.sense((a.centerX + b.centerX) / 2, (a.centerY + b.centerY) / 2, areas, prior = prior)
    }

    /** A keyboard that keeps the touch record: type, send, delete what was sent, type again. */
    private inner class Recorded {
        val log = TouchLog(null).apply { recording = true }
        val session = ZhuyinCompositionSession({ emptyList() }, host, ZhuyinSelection(decoder), decoder, touchLog = log)
        val habits get() = ConfusionModel(areas, log.snapshot()).habits

        fun press(keys: String) {
            for (glyph in keys) {
                val label = glyph.toString()
                log.record(label, 0f, 0f)
                session.onKey(KeyAction.Bopomofo(label, ZhuyinLayout.keys.first { it.label == label }.key))
            }
        }

        fun send(keys: String) {
            press(keys)
            session.onEnter()
        }

        fun delete(times: Int) = repeat(times) { if (!session.onBackspace()) host.sent = host.sent.dropLast(1) }
    }

    private val lies = KeySwap(meant = 'ㄋ', typed = 'ㄌ')

    @Test
    fun deletingAKeyAndPressingItsNeighbourTeachesASlip() {
        // ㄌ sits under ㄋ.
        val keyboard = Recorded()
        repeat(3) {
            keyboard.press("ㄗㄞˋㄌ")
            keyboard.delete(1)
            keyboard.send("ㄋㄚˇ")
        }
        assertEquals("在哪在哪在哪", host.sent)
        assertEquals(setOf(lies), keyboard.habits)
    }

    @Test
    fun deletingASentWordAndTypingItAgainTeachesASlip() {
        val keyboard = Recorded()
        repeat(3) {
            keyboard.send("ㄗㄞˋㄌㄧˇ")
            assertEquals("在裡", host.sent.takeLast(2))
            keyboard.delete(1)
            keyboard.send("ㄋㄧˇ")
        }
        assertEquals("在你在你在你", host.sent)
        assertEquals(setOf(lies), keyboard.habits)
    }

    @Test
    fun aSentWordThatWasNotDeletedTeachesNothing() {
        val keyboard = Recorded()
        repeat(3) {
            keyboard.send("ㄌㄧˇ")
            keyboard.send("ㄋㄧˇ")
            keyboard.delete(1)
            keyboard.session.dropFixable()
            keyboard.send("ㄌㄧˇ")
        }
        assertEquals(emptySet<KeySwap>(), keyboard.habits)
    }

    @Test
    fun whatWasTypedRightIsLeftAlone() {
        type("ㄐㄧㄣㄊㄧㄢㄗㄞㄋㄧ")
        assertEquals("今天在你", host.row.first().text)
    }
}
