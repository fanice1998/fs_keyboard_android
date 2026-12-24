package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.selection.DecodeQuery
import com.fskeyboard.ime.selection.Decoded
import com.fskeyboard.ime.selection.DecoderContract.Word
import com.fskeyboard.ime.selection.DecoderContract.Words
import com.fskeyboard.ime.selection.SyllableAlt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateRowTest {
    private fun decoder(words: Words, boosts: List<WordRule> = emptyList()) =
        FeixueDecoder().apply { open(SentenceEngine(WordPack(packOf(words)), boosts)) }

    private fun FeixueDecoder.ask(
        reading: String,
        context: String = "",
        open: Boolean = false,
        learned: String? = null,
        neighbours: List<List<SyllableAlt>>? = null,
    ): Decoded = decode(DecodeQuery(typed(reading, open), context, learned, neighbours)) {}

    private fun Decoded.texts() = sentences.map { it.text }

    @Test
    fun everyCharacterOfOneSyllableIsOffered() {
        val characters = List(60) { ('一' + it).toString() }
        val words = Words(characters.map { Word(it, "ㄧˋ") }, characters.associateWith { 1.0 / (it[0] - '一' + 10) })
        assertEquals(characters, decoder(words).ask("ㄧˋ").texts())
    }

    @Test
    fun theWritingPeopleUseGoesFirstWhenNothingElseDecides() {
        val words = Words(listOf(Word("㐀", "ㄅㄚ"), Word("八", "ㄅㄚ"), Word("𠀀", "ㄅㄚ")), emptyMap())
        assertEquals("八", decoder(words).ask("ㄅㄚ").texts().first())
    }

    @Test
    fun aSwapThatIsMuchWorseIsNotOffered() {
        val words = Words(
            listOf(Word("氣", "ㄑㄧˋ"), Word("去", "ㄑㄩˋ"), Word("器", "ㄑㄧˋ")),
            mapOf("氣" to 0.1, "去" to 0.001, "器" to 0.05),
        )
        val swap = listOf(listOf(SyllableAlt("ㄑㄩˋ", -1.5)))
        assertEquals(listOf("氣", "器"), decoder(words).ask("ㄑㄧˋ", neighbours = swap).texts())
    }

    @Test
    fun whatCannotBeReadAsTypedIsReadWithASwap() {
        val words = Words(listOf(Word("去", "ㄑㄩˋ")), mapOf("去" to 0.001))
        val found = decoder(words).ask("ㄑㄧˋ", neighbours = listOf(listOf(SyllableAlt("ㄑㄩˋ", -3.0))))
        assertEquals(listOf("去"), found.texts())
        assertEquals("ㄑㄩˋ", found.sentences.single().reading)
    }

    @Test
    fun aLearnedWordTurnsTheNeighbouringKeysOff() {
        val words = Words(listOf(Word("氣", "ㄑㄧˋ"), Word("去", "ㄑㄩˋ")), mapOf("氣" to 0.001, "去" to 0.01))
        val swap = listOf(listOf(SyllableAlt("ㄑㄩˋ", -1.0)))
        assertEquals(listOf("氣"), decoder(words).ask("ㄑㄧˋ", learned = "氣", neighbours = swap).texts())
    }

    @Test
    fun aBoostedWordMovesUpUnderItsReading() {
        val words = Words(
            listOf(Word("一大", "ㄧ ㄉㄚˋ"), Word("醫大", "ㄧ ㄉㄚˋ"), Word("意大", "ㄧˋ ㄉㄚˋ")),
            mapOf("一大" to 0.004, "醫大" to 0.001, "意大" to 0.002),
        )
        val rules = WordRule.parse(sequenceOf("# word, reading", "醫大\tㄧ ㄉㄚˋ\tbase\tnote", "沒有\tㄇㄟˊ ㄧㄡˇ\tbase\tnote"))
        assertEquals("一大", decoder(words).ask("ㄧ ㄉㄚˋ").texts().first())
        assertEquals("醫大", decoder(words, rules).ask("ㄧ ㄉㄚˋ").texts().first())
        assertEquals("醫大", decoder(words, rules).ask("ㄧ ㄉㄚ", open = true).texts().first())
        assertEquals("意大", decoder(words, rules).ask("ㄧˋ ㄉㄚˋ").texts().first())
    }

    @Test
    fun extraWordsFillAShortRowBehindEverythingElse() {
        val words = Words(
            listOf(Word("你好", "ㄋㄧˇ ㄏㄠˇ"), Word("擬好", "ㄋㄧˇ ㄏㄠˇ", rare = true), Word("泥", "ㄋㄧˊ")),
            mapOf("你好" to 0.01),
        )
        val extra = listOf(
            ExtraWord("尼好", listOf("ㄋㄧˇ", "ㄏㄠˇ"), 0.5),
            ExtraWord("妮好", listOf("ㄋㄧˇ", "ㄏㄠˇ"), 1.0),
            ExtraWord("泥好", listOf("ㄋㄧˊ", "ㄏㄠˇ"), 1.0),
            ExtraWord("你好", listOf("ㄋㄧˇ", "ㄏㄠˇ"), 1.0),
            ExtraWord("巴", listOf("ㄅㄚ"), 1.0),
        )
        val decoder = FeixueDecoder().apply { open(SentenceEngine(WordPack(packOf(words)), extra = extra)) }
        assertEquals(listOf("你好", "擬好", "妮好", "尼好"), decoder.ask("ㄋㄧˇ ㄏㄠˇ").texts())
        assertTrue("泥好" in decoder.ask("ㄋㄧ ㄏㄠ", open = true).texts())
        assertEquals("only in the row", listOf("你好", "擬好"), decoder.words(typed("ㄋㄧˇ ㄏㄠˇ"), ""))
        assertEquals(listOf("ㄋㄧˇㄏㄠˇ"), decoder.readingsOf("妮好"))
        assertEquals(listOf("ㄋㄧˇㄏㄠˇ"), decoder.readingsOf("你好"))
        assertEquals("a syllable nobody can type", emptyList<String>(), decoder.readingsOf("巴"))
    }

    @Test
    fun theWordBeforeIsTheLongestOneKnown() {
        val words = Words(
            listOf(Word("八", "ㄅㄚ"), Word("巴", "ㄅㄚ"), Word("吧", "ㄅㄚ")),
            mapOf("八" to 0.01, "巴" to 0.01, "吧" to 0.01, "大中" to 0.01, "中" to 0.01),
            mapOf(("大中" to "巴") to 0.1, ("中" to "八") to 0.1, ("<s>" to "吧") to 0.1),
        )
        val decoder = decoder(words)
        assertEquals("巴", decoder.ask("ㄅㄚ", context = "在大中").texts().first())
        assertEquals("八", decoder.ask("ㄅㄚ", context = "小中").texts().first())
        assertEquals("吧", decoder.ask("ㄅㄚ").texts().first())
        assertEquals("a mark nobody counted starts a sentence", "吧", decoder.ask("ㄅㄚ", context = "中!").texts().first())
    }

    @Test
    fun aLongerWordIsNotGuessedFromTooManyOpenTones() {
        val words = Words(
            listOf(Word("一二三", "ㄧ ㄦˋ ㄙㄢ"), Word("一二三四", "ㄧ ㄦˋ ㄙㄢ ㄙˋ")),
            mapOf("一二三" to 0.01, "一二三四" to 0.01),
            mapOf(("<s>" to "一二三四") to 0.1),
        )
        assertEquals("四", decoder(words).ask("ㄧ ㄦˋ ㄙㄢ").completion?.tail)
        assertNull(decoder(words).ask("ㄧ ㄦ ㄙㄢ", open = true).completion)
    }
}
