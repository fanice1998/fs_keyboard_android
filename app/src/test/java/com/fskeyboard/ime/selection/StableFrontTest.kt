package com.fskeyboard.ime.selection

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.CandidateSource
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.ZhuyinTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rule on its own, with rows written by hand: no engine, no timer. */
class StableFrontTest {
    private val front = StableFront()

    private fun reading(text: String) = text.split(' ').map { SyllableReading(it, ZhuyinTone.NONE) }

    private fun row(size: Int, vararg texts: String, more: List<Candidate> = emptyList()) =
        SelectionResult(texts.map { sentence(it, size) } + more, rankLocked = true)

    private fun sentence(text: String, size: Int) =
        Candidate(text = text, decoded = true, source = CandidateSource.SYNTHETIC, span = size, reading = "engine")

    private fun type(syllables: String, vararg texts: String): List<String> {
        val next = reading(syllables)
        return front.typed(next, row(next.size, *texts)).candidates.map { it.text }
    }

    @Test
    fun oneOrTwoSyllablesAreNeverTouched() {
        val one = row(1, "他")
        assertSame(one, front.typed(reading("ㄊㄚ"), one))
        val two = row(2, "塌在", "他在")
        assertSame(two, front.typed(reading("ㄊㄚ ㄗㄞ"), two))
    }

    @Test
    fun theFrontStaysAndTheLastTwoFollowTheEngine() {
        type("ㄊㄚ ㄗㄞ", "他在")
        type("ㄊㄚ ㄗㄞ ㄍㄨㄥ", "他在公")
        // A half-typed syllable makes the engine read another word in front.
        assertEquals("他在公寓", type("ㄊㄚ ㄗㄞ ㄍㄨㄥ ㄩ", "它在公寓", "他在公寓")[0])
        assertEquals("他在公園", type("ㄊㄚ ㄗㄞ ㄍㄨㄥ ㄩㄢ", "他在公園")[0])
    }

    @Test
    fun aFrontNoRowHasIsWrittenOverTheBestRow() {
        type("ㄊㄚ ㄗㄞ", "他在")
        type("ㄊㄚ ㄗㄞ ㄍㄨㄥ", "他在公")
        val next = reading("ㄊㄚ ㄗㄞ ㄍㄨㄥ ㄩ")
        val rows = front.typed(next, row(4, "它再公寓")).candidates
        assertEquals(listOf("他在公寓", "它再公寓"), rows.map { it.text })
        // The learned pick is stored under what was typed.
        assertEquals("ㄊㄚㄗㄞㄍㄨㄥㄩ", rows[0].reading)
        assertEquals(4, rows[0].span)
    }

    @Test
    fun oneSyllableThatDisagreesDoesNotMoveTheFront() {
        type("甲 乙 丙", "一二三")
        type("甲 乙 丙 丁", "九二三四")
        // 丁 is finished and wanted 九, but 丙 had said 一.
        assertEquals("一二三四五", type("甲 乙 丙 丁 戊", "一二三四五")[0])
        assertEquals("一二三四五六", type("甲 乙 丙 丁 戊 己", "九二三四五六")[0])
    }

    @Test
    fun twoFinishedSyllablesThatAgreeMoveTheFront() {
        type("甲 乙 丙", "一二三")
        assertEquals("一二三四", type("甲 乙 丙 丁", "九二三四")[0])
        assertEquals("一二三四五", type("甲 乙 丙 丁 戊", "九二三四五")[0])
        // 丁 and 戊 are both finished now, and both answers began with 九.
        assertEquals("九二三四五六", type("甲 乙 丙 丁 戊 己", "九二三四五六")[0])
    }

    @Test
    fun keysInsideOneSyllableDoNotCountAsAgreement() {
        type("甲 乙 丙", "一二三")
        type("甲 乙 丙 ㄅ", "九二三四")
        type("甲 乙 丙 ㄅㄧ", "九二三四")
        assertEquals("一二三四", type("甲 乙 丙 ㄅㄧㄢ", "九二三四")[0])
        assertEquals("一二三四五", type("甲 乙 丙 ㄅㄧㄢ 戊", "九二三四五")[0])
    }

    @Test
    fun aPauseShowsTheEngineRowWithTheHeldSentenceSecond() {
        type("甲 乙 丙", "一二三")
        type("甲 乙 丙 丁", "九二三四", "九二三死", "九二三寺")
        val rows = front.settle()!!.candidates.map { it.text }
        assertEquals(listOf("九二三四", "一二三四", "九二三死", "九二三寺"), rows)
        assertNull(front.settle())
        // Typing on keeps what the pause showed.
        assertEquals("九二三四五", type("甲 乙 丙 丁 戊", "一二三四五", "九二三四五")[0])
    }

    @Test
    fun aPauseWithNothingToCorrectIsSilent() {
        type("甲 乙 丙", "一二三")
        type("甲 乙 丙 丁", "一二三四")
        assertNull(front.settle())
    }

    @Test
    fun aBackgroundReorderKeepsTheFrontUntilThePause() {
        type("甲 乙 丙", "一二三")
        type("甲 乙 丙 丁", "一二三四")
        val late = front.reordered(row(4, "九二三肆"))
        assertEquals("一二三肆", late!!.candidates[0].text)
        assertEquals("九二三肆", front.settle()!!.candidates[0].text)
    }

    @Test
    fun aBackgroundReorderAfterThePauseIsShownAsItIs() {
        type("甲 乙 丙", "一二三")
        type("甲 乙 丙 丁", "九二三四")
        assertNotNull(front.settle())
        assertEquals("八二三四", front.reordered(row(4, "八二三四"))!!.candidates[0].text)
    }

    @Test
    fun aBackgroundReorderThatChangesNothingIsSilent() {
        type("甲 乙 丙", "一二三")
        type("甲 乙 丙 丁", "一二三四", "九二三四")
        assertNull(front.reordered(row(4, "九二三四", "一二三四")))
    }

    @Test
    fun deletingKeepsWhatIsLeft() {
        type("甲 乙 丙", "一二三")
        type("甲 乙 丙 丁", "一二三四")
        type("甲 乙 丙 丁 戊", "一二三四五")
        assertEquals("一二三四", type("甲 乙 丙 丁", "九八三四")[0])
        // Asking again for the same reading is the redo after the last delete.
        assertEquals("九八三四", type("甲 乙 丙 丁", "九八三四")[0])
    }

    @Test
    fun aPickStartsFresh() {
        type("甲 乙 丙", "一二三")
        type("甲 乙 丙 丁", "一二三四")
        front.clear()
        assertEquals("九二三四", type("甲 乙 丙 丁", "九二三四")[0])
    }

    @Test
    fun wordsTypedByTheirInitialsAreNotHeld() {
        type("ㄅ ㄇ ㄉ", "爸媽的")
        assertEquals("不明對話", type("ㄅ ㄇ ㄉ ㄏ", "不明對話")[0])
    }

    @Test
    fun theWordsForTheFrontStayBehindTheSentences() {
        type("甲 乙 丙", "一二三")
        val held = front.typed(reading("甲 乙 丙 丁"), row(4, "九二三四", more = listOf(sentence("九", 1))))
        assertEquals(listOf("一二三四", "九二三四", "九"), held.candidates.map { it.text })
    }

    @Test
    fun aCharacterOutsideTheBasicPlaneCountsAsOne() {
        type("甲 乙 丙", "𠮷二三")
        assertEquals("𠮷二三四", type("甲 乙 丙 丁", "九二三四")[0])
        assertTrue(front.settle()!!.candidates[1].text == "𠮷二三四")
    }

    @Test
    fun aSentenceWithAnotherNumberOfCharactersIsShownAsItIs() {
        type("ㄊㄚ ㄗㄞ", "他在")
        type("ㄊㄚ ㄗㄞ ㄍㄨㄥ", "他在公")
        // The engine takes ㄛ for a key too many.
        assertEquals(listOf("它在公", "他在公喔"), type("ㄊㄚ ㄗㄞ ㄍㄨㄥ ㄛ", "它在公", "他在公喔"))
        assertNull(front.settle())
        assertEquals("它在公喔園", type("ㄊㄚ ㄗㄞ ㄍㄨㄥ ㄛ ㄩㄢ", "它在公喔園")[0])
    }
}
