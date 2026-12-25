package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.selection.DecoderContract.Word
import com.fskeyboard.ime.selection.DecoderContract.Words
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NextGlyphsTest {
    private val engine = SentenceEngine(
        WordPack(
            packOf(
                Words(
                    listOf(
                        Word("今天", "ㄐㄧㄣ ㄊㄧㄢ"), Word("金", "ㄐㄧㄣ"), Word("在", "ㄗㄞˋ"), Word("載", "ㄗㄞˇ"), Word("早", "ㄗㄠˇ"),
                        Word("哪", "ㄋㄚˇ"), Word("家", "ㄐㄧㄚ"),
                    ),
                    mapOf("今天" to 0.01, "金" to 0.001, "在" to 0.02, "載" to 1e-5, "早" to 0.002, "哪" to 0.005, "家" to 0.005, "<s>" to 0.01),
                    mapOf(("今天" to "在") to 0.2, ("在" to "哪") to 0.05, ("在" to "家") to 0.1, ("<s>" to "今天") to 0.1),
                ),
            ),
        ),
    )

    private fun after(reading: String, context: String = "", open: Boolean = true): Map<Char, Float>? =
        engine.nextGlyphs(if (reading.isEmpty()) emptyList() else typed(reading, open), context)

    private fun Map<Char, Float>.likeliest(): Char = maxBy { it.value }.key

    @Test
    fun theWordInFrontDecidesWhatStartsNext() {
        assertEquals('ㄗ', after("", "今天")!!.likeliest())
        assertEquals('ㄐ', after("", "在")!!.likeliest())
        assertEquals("the start of a sentence", 'ㄐ', after("")!!.likeliest())
    }

    @Test
    fun anOpenSyllableGoesOnLikeTheLikeliestWord() {
        val next = after("ㄐㄧㄣ ㄊㄧㄢ ㄗ")!!
        assertEquals('ㄞ', next.likeliest())
        assertTrue("早 is possible too", next.getValue('ㄠ') > 0f)
        assertEquals(0f, next.getValue('ㄧ'))
    }

    @Test
    fun aFinishedSyllableGoesOnWithTheSameWordOrTheNext() {
        assertEquals("今天", 'ㄊ', after("ㄐㄧㄣ")!!.likeliest())
        assertEquals("在家, 在哪", 'ㄐ', after("ㄐㄧㄣ ㄊㄧㄢ ㄗㄞ")!!.likeliest())
    }

    @Test
    fun aToneKeyIsLikelyOnlyForSomeoneWhoMarksTones() {
        val without = after("ㄐㄧㄣ ㄊㄧㄢ ㄗㄞ")!!
        val with = after("ㄋㄚˇ ㄗㄞ")!!
        assertTrue(without.getValue('ˋ') < without.getValue('ㄐ'))
        assertEquals('ˋ', with.likeliest())
        assertEquals("a tone that is there needs no other", 0f, after("ㄋㄚˇ ㄗㄞˋ")!!.getValue('ˋ'))
    }

    @Test
    fun theChancesAddUpToOne() {
        for (reading in listOf("", "ㄐ", "ㄐㄧㄣ", "ㄐㄧㄣ ㄊㄧㄢ ㄗㄞˋ")) {
            assertEquals(reading, 1f, after(reading)!!.values.sum(), 1e-3f)
        }
    }

    @Test
    fun itSaysNothingWhenTheWordsCannotTell() {
        assertNull("no such word", after("ㄆ"))
        assertNull("nothing was seen after it", after("", "哪"))
        assertNull("聲母 for whole syllables", after("ㄐ ㄊ"))
        assertNotNull("the 聲母 of an open syllable", after("ㄐ"))
    }

    @Test
    fun theCommonWordsOfARowAreTheFirstOnes() {
        val words = 500
        val random = Random(3)
        val followers = (1 until words).filter { random.nextInt(3) > 0 }
        val names = List(words) { "字$it" }
        val pack = WordPack(
            packOf(
                Words(
                    listOf(Word("字0", "ㄗˋ")),
                    names.withIndex().associate { (at, name) -> name to 0.5 / (at + 1) },
                    followers.associate { (names[0] to names[it]) to 0.01 },
                ),
            ),
        )
        val expected = followers.map { pack.words.find(names[it]) }.sorted()
        val all = ArrayList<Int>()
        pack.pairs.forCommonAfter(pack.words.find(names[0]), Int.MAX_VALUE) { word, _ -> all += word }
        assertEquals(expected, all)
        val few = ArrayList<Int>()
        pack.pairs.forCommonAfter(pack.words.find(names[0]), 70) { word, _ -> few += word }
        assertEquals(expected.take(70), few)
        pack.pairs.forCommonAfter(pack.words.find(names[1]), 70) { _, _ -> error("nothing was seen after it") }
        pack.pairs.forCommonAfter(-1, 70) { _, _ -> error("nobody knows it") }
    }
}
