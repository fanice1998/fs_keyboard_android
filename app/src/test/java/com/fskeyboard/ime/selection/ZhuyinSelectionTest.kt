package com.fskeyboard.ime.selection

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.ZhuyinTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The row a [Decoder] answer becomes, and what the decoder is told. Any engine has to fit this. */
class ZhuyinSelectionTest {
    private val nihao = listOf(SyllableReading("ㄋㄧ", ZhuyinTone.NONE), SyllableReading("ㄏㄠ", ZhuyinTone.THIRD))
    private val words = mapOf("ㄋㄧㄏㄠˇ" to listOf("你好", "擬好"), "ㄋㄧ" to listOf("你", "妳", "你", "你們"))
    private val decoder = ScriptedDecoder { words[it].orEmpty() }

    @Test
    fun sentencesThenFrontWordsThenTheBopomofo() {
        val row = ZhuyinSelection(decoder).select(SelectionRequest(nihao))
        assertEquals(listOf("你好", "擬好", "你", "妳", "ㄋㄧㄏㄠˇ"), row.candidates.map { it.text })
        assertEquals(listOf(2, 2, 1, 1, 2), row.candidates.map { it.span })
        assertEquals(listOf("ㄋㄧㄏㄠˇ", "ㄋㄧㄏㄠˇ", "ㄋㄧ", "ㄋㄧ", "ㄋㄧㄏㄠˇ"), row.candidates.map { it.reading })
        assertEquals(listOf("ㄋㄧㄏㄠˇ"), row.candidates.filter { it.literal }.map { it.text })
        assertTrue(row.rankLocked)
    }

    @Test
    fun withoutADecoderOnlyTheBopomofoIsOffered() {
        val selection = ZhuyinSelection(null)
        val row = selection.select(SelectionRequest(nihao))
        assertFalse(selection.ready)
        assertEquals(listOf("ㄋㄧㄏㄠˇ"), row.candidates.map { it.text })
        assertFalse(row.rankLocked)
    }

    @Test
    fun aPickIsLearnedUnderTheTextBeforeItAndCanBeForgotten() {
        var saved = 0
        val picks = PickMemory()
        val selection = ZhuyinSelection(decoder, picks, onLearned = { saved += 1 }, textBefore = { "早安" })
        val picked = selection.select(SelectionRequest(nihao)).candidates[1]
        assertFalse(selection.remembers(picked))
        selection.remember(picked)
        assertTrue(selection.remembers(picked))
        selection.select(SelectionRequest(nihao))
        assertEquals(listOf(null, "擬好"), decoder.queries.map { it.learned })
        assertTrue(selection.forget(picked))
        assertFalse(selection.forget(picked))
        selection.select(SelectionRequest(nihao))
        assertNull(decoder.queries.last().learned)
        assertEquals(2, saved)
    }

    @Test
    fun aPickInAPrivateFieldIsNotLearned() {
        val picks = PickMemory()
        val selection = ZhuyinSelection(decoder, picks, onLearned = { throw AssertionError("saved") }, mayLearn = { false })
        selection.remember(selection.select(SelectionRequest(nihao)).candidates[1])
        assertEquals(0, picks.size())
    }

    @Test
    fun aDeleteDoesNotLookUpNeighbouringKeys() {
        val selection = ZhuyinSelection(decoder, neighbours = { reading -> reading.map { emptyList() } })
        selection.select(SelectionRequest(nihao))
        assertNotNull(decoder.queries.last().neighbours)
        selection.select(SelectionRequest(nihao, Cause.DELETE))
        assertNull(decoder.queries.last().neighbours)
    }

    @Test
    fun theFullLookupAfterADeleteReachesTheRowAndAClearDropsIt() {
        val timer = ManualTimer()
        val rows = ArrayList<SelectionResult>()
        val selection = ZhuyinSelection(decoder, neighbours = { null }, later = timer.later)
        selection.onUpdate = { rows += it }
        selection.select(SelectionRequest(nihao, Cause.DELETE))
        timer.fire()
        assertEquals(listOf("ㄋㄧㄏㄠˇ", "ㄋㄧㄏㄠˇ"), decoder.asked)
        assertEquals(1, rows.size)
        selection.select(SelectionRequest(nihao, Cause.DELETE))
        selection.clear()
        assertNull(timer.queued)
        timer.fire()
        assertEquals(1, rows.size)
    }

    @Test
    fun theBudgetStartsWithTheKey() {
        ZhuyinSelection(decoder, keyBudgetNs = 5L).select(SelectionRequest(nihao, startedNs = 100L))
        assertEquals(105L, decoder.queries.single().deadlineNs)
    }

    @Test
    fun aDecoderThatFailsLeavesTheBopomofo() {
        val failing = object : Decoder by decoder {
            override fun decode(query: DecodeQuery, better: (Decoded) -> Unit): Decoded = error("broken pack")
        }
        val row = ZhuyinSelection(failing).select(SelectionRequest(nihao))
        assertEquals(listOf("ㄋㄧㄏㄠˇ"), row.candidates.map { it.text })
    }

    @Test
    fun aBetterOrderKeepsTheRestOfTheRow() {
        lateinit var later: (Decoded) -> Unit
        val slow = object : Decoder by decoder {
            override fun decode(query: DecodeQuery, better: (Decoded) -> Unit): Decoded {
                later = better
                return decoder.decode(query, better)
            }
        }
        val rows = ArrayList<List<Candidate>>()
        val selection = ZhuyinSelection(slow)
        selection.onUpdate = { rows += it.candidates }
        selection.select(SelectionRequest(nihao))
        later(
            Decoded(listOf(DecodedWord("擬好", "ㄋㄧㄏㄠˇ"), DecodedWord("你好", "ㄋㄧㄏㄠˇ"))),
        )
        assertEquals(listOf("擬好", "你好", "你", "妳", "ㄋㄧㄏㄠˇ"), rows.single().map { it.text })
    }
}
