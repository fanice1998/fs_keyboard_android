package com.fskeyboard.ime.keyboard

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.compose.ZhuyinCompositionSession
import com.fskeyboard.ime.compose.ZhuyinHost
import com.fskeyboard.ime.engine.EngineSnapshot
import com.fskeyboard.ime.readProjectFile
import com.fskeyboard.ime.selection.DecoderContract.Word
import com.fskeyboard.ime.selection.DecoderContract.Words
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
        type("ㄍㄧㄣㄊㄧㄞㄗㄚㄋ˙ˇ")
        assertEquals("今天在哪", host.row.first().text)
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
    fun whatWasTypedRightIsLeftAlone() {
        type("ㄐㄧㄣㄊㄧㄢㄗㄞㄋㄧ")
        assertEquals("今天在你", host.row.first().text)
    }
}
