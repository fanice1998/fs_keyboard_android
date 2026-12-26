package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.selection.DecoderContract.Word
import com.fskeyboard.ime.selection.DecoderContract.Words
import com.fskeyboard.ime.selection.KeyReadings
import com.fskeyboard.ime.selection.KeySwap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A slip this user makes often leads sooner, but only when the words agree. */
class HabitSlipTest {
    private val pack = WordPack(
        packOf(
            Words(
                listOf(Word("不", "ㄅㄨˋ"), Word("都", "ㄉㄡ"), Word("能", "ㄋㄥˊ"), Word("都能", "ㄉㄡ ㄋㄥˊ")),
                mapOf("不" to 0.01, "都" to 0.01, "能" to 0.01, "都能" to 0.001, "行" to 0.01),
            ),
        ),
    )
    private val habit = KeySwap(meant = 'ㄅ', typed = 'ㄉ')

    private fun reading(marked: String, vararg habits: KeySwap): TypedReading {
        val syllables = typed(marked, open = true)
        val ends = syllables.runningFold(0) { end, syllable -> end + syllable.keys.size }.drop(1).toIntArray()
        return TypedReading(syllables, KeyReadings(ends, emptyList(), habits.toSet()), pack.syllables)
    }

    /** Words as `text:reading`. */
    private fun sentence(score: Float, vararg words: String): Sentence {
        var start = 0
        return Sentence(
            words.map { word ->
                val (text, marked) = word.split(':')
                val syllables = typed(marked, open = true)
                SentenceWord(entry = 0, start = start, text = text, syllables = syllables).also { start += syllables.size }
            },
            score,
        )
    }

    private val badly = sentence(-30f, "都:ㄉㄨ", "形成:ㄒㄧㄥ ㄔㄥ")
    private val well = sentence(-24f, "不行:ㄅㄨ ㄒㄧㄥ", "成:ㄔㄥ")
    private val keys = "ㄉㄨ ㄒㄧㄥ ㄔㄥ"

    @Test
    fun theChangedSyllableHasToMakeAWord() {
        assertEquals(HabitSlip.MAKES_A_WORD, HabitSlip.of(well, badly, reading(keys, habit), pack.words))
        val alone = sentence(-24f, "不:ㄅㄨ", "形成:ㄒㄧㄥ ㄔㄥ")
        assertNull("a character by itself says nothing", HabitSlip.of(alone, badly, reading(keys, habit), pack.words))
        val word = sentence(-30f, "獨行:ㄉㄨ ㄒㄧㄥ", "成:ㄔㄥ")
        assertEquals("what was typed is a word as well", HabitSlip.OVER_A_WORD, HabitSlip.of(well, word, reading(keys, habit), pack.words))
    }

    @Test
    fun aWordCountsHoweverTheSentenceWasCut() {
        val typed = sentence(-30f, "都:ㄉㄨ", "能:ㄋㄥ")
        val other = sentence(-24f, "不能:ㄅㄨ ㄋㄥ")
        assertEquals("都能 is in the table", HabitSlip.OVER_A_WORD, HabitSlip.of(other, typed, reading("ㄉㄨ ㄋㄥ", habit), pack.words))
    }

    @Test
    fun onlyOneSlipAndOnlyAHabit() {
        assertNull(HabitSlip.of(well, badly, reading(keys), pack.words))
        assertNull("the other way round", HabitSlip.of(well, badly, reading(keys, KeySwap(meant = 'ㄉ', typed = 'ㄅ')), pack.words))
        assertNull("two slips", HabitSlip.of(well, badly, reading("ㄉㄨ ㄒㄧㄥ ㄕㄥ", habit), pack.words))
        assertNull("a key is missing", HabitSlip.of(well, badly, reading("ㄉㄨ ㄒㄧㄥ ㄥ", habit), pack.words))
        assertNull("a key too many", HabitSlip.of(well, badly, reading("ㄉㄨ ㄒㄧㄥ ㄔㄨㄥ", habit), pack.words))
    }

    private fun first(typed: Sentence, vararg habits: KeySwap, margin: SlipMargin = SlipMargin.WITH_TEXT): String {
        val proposal = Proposal(reading(keys, *habits), listOf(typed), listOf(well), emptyList(), pack.words)
        return CandidateRow.of(proposal, RankedSentences(listOf(typed), listOf(well), margin)).first().text
    }

    @Test
    fun aHabitThatMakesAWordLeadsWithLess() {
        assertEquals("6 better is not enough for just any slip", badly.text, first(badly))
        assertEquals(well.text, first(badly, habit))
        val word = sentence(-30f, "獨行:ㄉㄨ ㄒㄧㄥ", "成:ㄔㄥ")
        assertEquals("a word that was typed stays", word.text, first(word, habit))
        assertEquals("until the other is much better", well.text, first(word.scored(-35f), habit))
        assertEquals("without the text model a habit counts like any slip", first(badly, margin = SlipMargin.WITH_READING), first(badly, habit, margin = SlipMargin.WITH_READING))
    }
}
