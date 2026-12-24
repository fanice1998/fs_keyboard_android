package com.fskeyboard.ime.candidate

import com.fskeyboard.ime.engine.EngineSnapshot
import com.fskeyboard.ime.keyboard.KeyboardMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** The order the bar shows. */
class CandidatePresenterTest {
    @Test
    fun preferenceThenLengthOrderTheRowAndKeepTheObjects() {
        val preference = CandidatePreference()
        preference.load(listOf("ㄘˋㄕˋ\t詞語\t1\t0", "ㄗˋ\t字\t0\t1"))
        val items = listOf(
            Candidate("字", engineIndex = 0, span = 1, reading = "ㄗˋ", extra = 1),
            Candidate("詞語", engineIndex = 1, span = 2, reading = "ㄘˋㄕˋ"),
            Candidate("造", engineIndex = -1, source = CandidateSource.SYNTHETIC, span = 1, reading = "ㄗˋ"),
        )
        val shown = present(items, preference = preference)
        assertEquals(listOf(1, -1), shown.map { it.engineIndex })
        assertSame(items[1], shown[0])
        assertSame(items[2], shown[1])
    }

    @Test
    fun aLongerWordMovesAhead() {
        val items = listOf(
            Candidate("字", engineIndex = -1, span = 1),
            Candidate("詞語", engineIndex = -1, span = 2),
            Candidate("造句", engineIndex = -1, span = 2),
        )
        val shown = present(items)
        assertEquals(listOf("詞語", "造句", "字"), shown.map { it.text })
        assertSame(items[1], shown[0])
    }

    @Test
    fun aRowTheEngineRankedIsShownAsItIs() {
        val items = listOf(
            Candidate("字", engineIndex = -1, source = CandidateSource.SYNTHETIC, span = 1),
            Candidate("詞語", engineIndex = -1, source = CandidateSource.SYNTHETIC, span = 2),
        )
        assertEquals(items, present(items, rankLocked = true))
    }

    @Test
    fun nothingIsShownAfterClose() {
        val rows = ArrayList<List<Candidate>>()
        presenter(CandidatePreference(), rows, closed = true)
            .publish(EngineSnapshot(candidates = listOf(Candidate("字", engineIndex = 0))), KeyboardMode.ZHUYIN, KeyboardMode.ZHUYIN)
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
            readingSyllables = 2,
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
