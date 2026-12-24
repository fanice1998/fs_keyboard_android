package com.fskeyboard.ime.selection

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.selection.DecoderContract.Word
import com.fskeyboard.ime.selection.DecoderContract.Words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Four syllables or more list at most 3 whole sentences; two or three keep the full list. */
class LongSentenceLimitTest {
    private val eight = listOf("天地玄黃", "天地玄皇", "天地懸黃", "天底玄黃", "添地玄黃", "天地炫黃", "天地絢黃", "天地選黃")
    private val four = readings("ㄅㄚ", "ㄆㄚ", "ㄇㄚ", "ㄈㄚ")

    private fun readings(vararg bodies: String) = bodies.map { SyllableReading(it, ZhuyinTone.THIRD) }

    private fun sentences(candidates: List<Candidate>, span: Int): List<String> =
        candidates.filter { it.span == span && !it.completion && !it.literal }.map { it.text }

    @Test
    fun fourSyllablesListOnlyTheFirstThreeSentences() {
        val row = ZhuyinSelection(ScriptedDecoder { eight }).select(SelectionRequest(four)).candidates
        assertEquals(eight.take(3), sentences(row, 4))
        assertTrue(row.any { it.literal })
    }

    @Test
    fun threeSyllablesAreNotCut() {
        val three = eight.map { it.take(3) }.distinct()
        val row = ZhuyinSelection(ScriptedDecoder { three }).select(SelectionRequest(four.take(3))).candidates
        assertEquals(three, sentences(row, 3))
    }

    @Test
    fun shorterWordsStayWithTheShortList() {
        val decoder = ScriptedDecoder { typed ->
            when (typed) {
                "ㄅㄚˇㄆㄚˇㄇㄚˇㄈㄚˇ" -> eight
                "ㄅㄚˇㄆㄚˇ" -> listOf("天地")
                "ㄅㄚˇ" -> listOf("天", "添")
                else -> emptyList()
            }
        }
        val row = ZhuyinSelection(decoder).select(SelectionRequest(four)).candidates
        assertEquals(listOf("天地"), sentences(row, 2))
        assertEquals(listOf("天", "添"), sentences(row, 1))
    }

    @Test
    fun aLaterOrderIsCutAfterAllEightWereSorted() {
        val decoder = ScriptedDecoder { eight }
        val published = ArrayList<SelectionResult>()
        val selection = ZhuyinSelection(decoder).also { it.onUpdate = { row -> published += row } }
        selection.select(SelectionRequest(four))
        decoder.improve(*(listOf(eight[5]) + (eight - eight[5])).toTypedArray())
        assertEquals(listOf(eight[5], eight[0], eight[1]), sentences(published.single().candidates, 4))
    }

    /** ㄇㄚˇ could have been ㄋㄚˇ, and four strong sentences need that. */
    @Test
    fun theFirstChoiceForWhatWasTypedIsAmongTheThree() {
        val typed = eight.take(4).mapIndexed { at, it -> Word(it, "ㄅㄚˇ ㄆㄚˇ ㄇㄚˇ ㄈㄚˇ", prior = 0.4 - at * 0.1) }
        val swapped = listOf("八爬拿發", "八爬那發", "八爬哪發", "八爬娜發").map { Word(it, "ㄅㄚˇ ㄆㄚˇ ㄋㄚˇ ㄈㄚˇ", prior = 0.25) }
        val decoder = feixueOf(Words(typed + swapped, eight.take(4).associateWith { 1e-7 } + swapped.associate { it.text to 0.1 }))
        val neighbours = { reading: List<SyllableReading> ->
            List(reading.size) { if (it == 2) listOf(SyllableAlt("ㄋㄚˇ", -1.5)) else emptyList() }
        }
        val row = ZhuyinSelection(decoder, neighbours = neighbours).select(SelectionRequest(four)).candidates
        val shown = sentences(row, 4)
        assertEquals(3, shown.size)
        assertTrue("$shown", shown.first() !in eight)
        assertTrue("$shown", eight[0] in shown)
    }
}
