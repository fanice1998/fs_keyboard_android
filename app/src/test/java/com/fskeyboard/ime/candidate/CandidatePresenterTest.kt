package com.fskeyboard.ime.candidate

import com.fskeyboard.ime.engine.EngineSnapshot
import com.fskeyboard.ime.keyboard.KeyboardMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** The order the bar shows. */
class CandidatePresenterTest {
    @Test
    fun theUsersRankStepsReorderAnUnrankedRow() {
        val preference = CandidatePreference()
        preference.load(listOf("ㄘˋㄕˋ\t詞語\t1\t0", "ㄗˋ\t字\t0\t1"))
        val items = listOf(
            Candidate("字", reading = "ㄗˋ"),
            Candidate("造", reading = "ㄗˋ"),
            Candidate("詞語", span = 2, reading = "ㄘˋㄕˋ"),
        )
        val shown = present(items, preference = preference)
        assertEquals(listOf("詞語", "造"), shown.map { it.text })
        assertSame(items[2], shown[0])
    }

    @Test
    fun aRowTheEngineRankedIsShownAsItIs() {
        val items = listOf(
            Candidate("字", source = CandidateSource.SYNTHETIC, span = 1),
            Candidate("詞語", source = CandidateSource.SYNTHETIC, span = 2),
        )
        assertEquals(items, present(items, rankLocked = true))
    }

    @Test
    fun nothingIsShownAfterClose() {
        val rows = ArrayList<List<Candidate>>()
        presenter(CandidatePreference(), rows, closed = true)
            .publish(EngineSnapshot(candidates = listOf(Candidate("字"))), KeyboardMode.ZHUYIN, KeyboardMode.ZHUYIN)
        assertEquals(emptyList<List<Candidate>>(), rows)
    }

    private fun present(
        items: List<Candidate>,
        preference: CandidatePreference = CandidatePreference(),
        rankLocked: Boolean = false,
    ): List<Candidate> {
        val rows = ArrayList<List<Candidate>>()
        val snapshot = EngineSnapshot(
            preedit = "ㄘˋㄕˋ",
            composingPreview = "ㄘˋㄕˋ",
            candidates = items,
            rankLocked = rankLocked,
        )
        presenter(preference, rows).publish(snapshot, KeyboardMode.ZHUYIN, KeyboardMode.ZHUYIN)
        return rows.single()
    }

    private fun presenter(
        preference: CandidatePreference,
        rows: MutableList<List<Candidate>>,
        closed: Boolean = false,
    ) = CandidatePresenter(
        preference = preference,
        closed = { closed },
        dropUnusedHabits = { false },
        savePreference = {},
        onPresented = { rows += it },
    )
}
