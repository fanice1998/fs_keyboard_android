package com.fskeyboard.ime.selection

import com.fskeyboard.ime.candidate.BopomofoChain
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.ZhuyinTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What any [Decoder] has to do, on a lexicon small enough to read. An engine extends this and builds
 * itself from [Words]. No model is involved: the order comes from the lexicon and the word pairs.
 */
internal abstract class DecoderContract {
    /** [prior] is P(reading | word). A [rare] word is an unusual one, a [supplement] comes from a second list. */
    class Word(
        val text: String,
        val reading: String,
        val prior: Double = 1.0,
        val rare: Boolean = false,
        val supplement: Boolean = false,
    )

    /** [single] is P(word), [pairs] P(second | first). `<s>` stands in front of a sentence. */
    class Words(val words: List<Word>, val single: Map<String, Double>, val pairs: Map<Pair<String, String>, Double> = emptyMap())

    abstract fun decoder(words: Words): Decoder

    /** Reads marked bopomofo with a space between syllables. `-` after a syllable marks 平聲, nothing leaves the tone open. */
    protected fun read(text: String): List<SyllableReading> = text.split(' ').map { syllable ->
        if (syllable.endsWith('-')) {
            SyllableReading(syllable.dropLast(1), ZhuyinTone.LEVEL)
        } else {
            BopomofoChain().also { chain -> syllable.forEach { chain.append(it) } }.readings().single()
        }
    }

    protected fun Decoder.ask(
        reading: String,
        context: String = "",
        learned: String? = null,
        neighbours: List<List<SyllableAlt>>? = null,
    ): Decoded = decode(DecodeQuery(read(reading), context, learned, neighbours)) {}

    private fun Decoded.texts() = sentences.map { it.text }

    private val small = Words(
        listOf(
            Word("今天", "ㄐㄧㄣ ㄊㄧㄢ"),
            Word("金", "ㄐㄧㄣ"),
            Word("今", "ㄐㄧㄣ"),
            Word("近", "ㄐㄧㄣˋ"),
            Word("天", "ㄊㄧㄢ"),
            Word("甜", "ㄊㄧㄢˊ"),
            Word("天氣", "ㄊㄧㄢ ㄑㄧˋ"),
            Word("天氣預報", "ㄊㄧㄢ ㄑㄧˋ ㄩˋ ㄅㄠˋ"),
            Word("氣", "ㄑㄧˋ"),
            Word("去", "ㄑㄩˋ"),
            Word("器", "ㄑㄧˋ"),
            Word("你好", "ㄋㄧˇ ㄏㄠˇ"),
            Word("你", "ㄋㄧˇ"),
            Word("妳", "ㄋㄧˇ"),
            Word("擬", "ㄋㄧˇ", rare = true),
            Word("好", "ㄏㄠˇ"),
            Word("號", "ㄏㄠˋ"),
            Word("旎好", "ㄋㄧˇ ㄏㄠˇ", supplement = true, rare = true),
        ),
        mapOf(
            "<s>" to 0.1, "今天" to 0.01, "金" to 0.002, "今" to 0.001, "近" to 0.0005, "天" to 0.002, "甜" to 0.001,
            "天氣" to 0.005, "天氣預報" to 0.0005, "氣" to 0.001, "去" to 0.004, "器" to 0.0005, "你好" to 0.004, "你" to 0.02,
            "妳" to 0.004, "擬" to 0.0001, "好" to 0.01, "號" to 0.001,
        ),
        mapOf(("今天" to "天氣") to 0.05, ("今天" to "天氣預報") to 0.02, ("買" to "金") to 0.001, ("很" to "甜") to 0.05),
    )

    @Test
    fun everySentenceCoversTheWholeReadingBestFirst() {
        val decoder = decoder(small)
        assertTrue(decoder.ready)
        val found = decoder.ask("ㄐㄧㄣ- ㄊㄧㄢ- ㄊㄧㄢ- ㄑㄧˋ")
        assertEquals("今天天氣", found.texts().first())
        assertTrue(found.texts().toString(), found.texts().size in 2..8)
        assertTrue(found.texts().all { it.length == 4 })
        assertEquals(found.texts().distinct(), found.texts())
        assertTrue(found.sentences.all { it.reading == "ㄐㄧㄣㄊㄧㄢㄊㄧㄢㄑㄧˋ" })
    }

    @Test
    fun aChosenToneIsKeptAndAnOpenToneMatchesEveryTone() {
        val decoder = decoder(small)
        assertEquals(setOf("天"), decoder.ask("ㄊㄧㄢ-").texts().toSet())
        assertEquals(setOf("甜"), decoder.ask("ㄊㄧㄢˊ").texts().toSet())
        assertEquals(listOf("天", "甜"), decoder.ask("ㄊㄧㄢ").texts())
        assertEquals("今天天氣", decoder.ask("ㄐㄧㄣ ㄊㄧㄢ ㄊㄧㄢ ㄑㄧ").texts().first())
    }

    @Test
    fun theWordBeforeTheCaretDecidesBetweenHomophones() {
        val decoder = decoder(small)
        assertEquals("天", decoder.ask("ㄊㄧㄢ").texts().first())
        assertEquals("甜", decoder.ask("ㄊㄧㄢ", context = "很").texts().first())
    }

    @Test
    fun theOpenBopomofoAtTheEndOfTheContextIsNotAWord() {
        assertEquals("甜", decoder(small).ask("ㄊㄧㄢ", context = "很ㄊㄧㄢ").texts().first())
    }

    @Test
    fun aRareWordStandsBehindTheOthers() {
        assertEquals(listOf("你", "妳", "擬"), decoder(small).ask("ㄋㄧˇ").texts())
    }

    @Test
    fun aSupplementOnlyFillsUpTheRow() {
        val texts = decoder(small).ask("ㄋㄧˇ ㄏㄠˇ").texts()
        assertEquals("你好", texts.first())
        assertEquals("旎好", texts.last())
    }

    @Test
    fun theLearnedWordLeadsWhenTheReadingHasIt() {
        val decoder = decoder(small)
        val plain = decoder.ask("ㄋㄧˇ").texts()
        assertEquals(listOf("妳") + plain.filter { it != "妳" }, decoder.ask("ㄋㄧˇ", learned = "妳").texts())
        assertEquals(plain, decoder.ask("ㄋㄧˇ", learned = "天").texts())
    }

    @Test
    fun aLongerWordIsPredictedOnlyWhenTheContextKnowsIt() {
        val decoder = decoder(small)
        val found = decoder.ask("ㄊㄧㄢ- ㄑㄧˋ", context = "今天")
        assertEquals(Completion("天氣預報", "預報", "ㄊㄧㄢㄑㄧˋㄩˋㄅㄠˋ"), found.completion)
        assertFalse("天氣預報" in found.texts())
        assertNull(decoder.ask("ㄊㄧㄢ- ㄑㄧˋ").completion)
    }

    @Test
    fun loneInitialsStandForWords() {
        val decoder = decoder(small)
        assertEquals("你好", decoder.ask("ㄋ ㄏ").texts().first())
        assertTrue(decoder.ask("ㄋ").texts().containsAll(listOf("你", "妳")))
        assertEquals("今天", decoder.ask("ㄐ ㄊ").texts().first())
        // ㄊㄧㄢ is finished, so only the 聲母 behind it is open.
        assertEquals("天氣", decoder.ask("ㄊㄧㄢ ㄑ").texts().first())
    }

    @Test
    fun anUnfinishedSyllableMatchesWhatItCouldBecome() {
        val lexicon = Words(
            listOf(Word("年", "ㄋㄧㄢˊ"), Word("娘", "ㄋㄧㄤˊ"), Word("老", "ㄌㄠˇ"), Word("ㄧ老", "ㄌㄠˇ ㄌㄠˇ")),
            mapOf("年" to 0.01, "娘" to 0.001, "老" to 0.01),
        )
        // ㄋㄧ is no syllable of this lexicon.
        assertEquals(listOf("年", "娘"), decoder(lexicon).ask("ㄋㄧ").texts())
    }

    @Test
    fun aNeighbouringKeyAddsASentenceAndKeepsTheTypedOne() {
        val decoder = decoder(small)
        val swap = listOf(listOf(SyllableAlt("ㄑㄩˋ", -1.5)))
        val typed = decoder.ask("ㄑㄧˋ").texts().first()
        val found = decoder.ask("ㄑㄧˋ", neighbours = swap)
        assertEquals("a small gain does not beat what was typed", typed, found.texts().first())
        val other = found.sentences.single { it.text == "去" }
        assertEquals("ㄑㄩˋ", other.reading)
        assertEquals(1, found.texts().indexOf("去"))
        assertEquals("ㄑㄧˋ", found.sentences.first().reading)
    }

    @Test
    fun aNeighbouringKeyLeadsWhenTheTypedKeysMakeAlmostNoSense() {
        val lexicon = Words(
            listOf(Word("氣", "ㄑㄧˋ", prior = 1e-6), Word("去", "ㄑㄩˋ")),
            mapOf("氣" to 1e-6, "去" to 0.05),
        )
        val found = decoder(lexicon).ask("ㄑㄧˋ", neighbours = listOf(listOf(SyllableAlt("ㄑㄩˋ", -1.5))))
        assertEquals(listOf("去", "氣"), found.texts())
    }

    @Test
    fun wordsAreExactlyTheseSyllablesMostLikelyFirst() {
        val decoder = decoder(small)
        assertEquals(listOf("你", "妳", "擬"), decoder.words(read("ㄋㄧˇ"), ""))
        assertEquals(listOf("天", "甜"), decoder.words(read("ㄊㄧㄢ"), ""))
        assertEquals("甜", decoder.words(read("ㄊㄧㄢ"), "很").first())
        assertEquals(listOf("你好"), decoder.words(read("ㄋㄧˇ ㄏㄠˇ"), ""))
        assertEquals(emptyList<String>(), decoder.words(read("ㄅㄚ"), ""))
    }

    @Test
    fun theLexiconAnswersForAWordAndASyllable() {
        val decoder = decoder(small)
        assertEquals(listOf("ㄊㄧㄢㄑㄧˋ"), decoder.readingsOf("天氣"))
        assertEquals(emptyList<String>(), decoder.readingsOf("天器"))
        assertTrue(decoder.isSyllable(read("ㄊㄧㄢ").single()))
        assertTrue(decoder.isSyllable(read("ㄊㄧㄢˊ").single()))
        assertFalse(decoder.isSyllable(read("ㄊㄧㄢˇ").single()))
        assertFalse(decoder.isSyllable(SyllableReading("ㄚㄧ", ZhuyinTone.NONE)))
    }

    @Test
    fun aReadingTheLexiconCannotReadGivesNothing() {
        val decoder = decoder(small)
        assertEquals(emptyList<String>(), decoder.ask("ㄅㄚ- ㄅㄚ-").texts())
        assertNotEquals(emptyList<String>(), decoder.ask("ㄋㄧˇ").texts())
        decoder.close()
    }
}
