package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.selection.DecoderContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddedWordsTest {
    private val words = DecoderContract.Words(
        words = listOf(
            DecoderContract.Word("黃", "ㄏㄨㄤˊ"),
            DecoderContract.Word("仁", "ㄖㄣˊ"),
            DecoderContract.Word("人", "ㄖㄣˊ"),
            DecoderContract.Word("訓", "ㄒㄩㄣˋ"),
            DecoderContract.Word("勳", "ㄒㄩㄣ"),
            DecoderContract.Word("來", "ㄌㄞˊ"),
            DecoderContract.Word("來人", "ㄌㄞˊ ㄖㄣˊ"),
        ),
        single = mapOf("黃" to 1e-4, "仁" to 1e-5, "人" to 1e-3, "訓" to 1e-5, "勳" to 1e-6, "來" to 1e-3, "來人" to 1e-5),
    )
    private val name = AddedWord("黃仁勳", listOf("ㄏㄨㄤˊ", "ㄖㄣˊ", "ㄒㄩㄣ"), 1e-6f)

    private fun engine(vararg added: AddedWord) = SentenceEngine(WordPack(packOf(words), added.toList()))

    private fun SentenceEngine.first(reading: String) = propose(reading(typed(reading, open = true)), "").typed.first().text

    @Test
    fun aNewWordIsFoundAloneAndInASentence() {
        val without = engine()
        val with = engine(name)
        assertEquals("黃人訓", without.first("ㄏㄨㄤˊ ㄖㄣˊ ㄒㄩㄣ"))
        assertEquals("黃仁勳", with.first("ㄏㄨㄤˊ ㄖㄣˊ ㄒㄩㄣ"))
        assertEquals("黃仁勳來", with.first("ㄏㄨㄤˊ ㄖㄣˊ ㄒㄩㄣ ㄌㄞˊ"))
        assertEquals("來黃仁勳", with.first("ㄌㄞˊ ㄏㄨㄤˊ ㄖㄣˊ ㄒㄩㄣ"))
        assertEquals(listOf("黃仁勳"), with.words(with.reading(typed("ㄏㄨㄤˊ ㄖㄣˊ ㄒㄩㄣ", open = true)), ""))
        assertEquals(listOf("ㄏㄨㄤˊㄖㄣˊㄒㄩㄣ"), with.readingsOf("黃仁勳"))
    }

    @Test
    fun theOtherWordsStayAsTheyAre() {
        for (reading in listOf("ㄌㄞˊ ㄖㄣˊ", "ㄖㄣˊ ㄌㄞˊ", "ㄏㄨㄤˊ")) {
            fun rows(engine: SentenceEngine) = engine.propose(engine.reading(typed(reading)), "").typed.map { it.text to it.score }
            assertEquals(rows(engine()), rows(engine(name)))
        }
    }

    @Test
    fun aWordCanHaveMoreThanOneReading() {
        val with = engine(name.copy(share = 0.6f), name.copy(reading = listOf("ㄏㄨㄤˊ", "ㄖㄣˊ", "ㄒㄩㄣˋ"), share = 0.4f))
        assertEquals("黃仁勳", with.first("ㄏㄨㄤˊ ㄖㄣˊ ㄒㄩㄣˋ"))
        assertEquals(2, with.readingsOf("黃仁勳").size)
    }

    @Test
    fun whatThePackHasAndWhatCannotBeTypedIsLeftOut() {
        val pack = WordPack(
            packOf(words),
            listOf(
                AddedWord("來人", listOf("ㄌㄞˊ", "ㄖㄣˊ"), 1e-2f),
                AddedWord("來啵", listOf("ㄌㄞˊ", "ㄅㄛ"), 1e-6f),
                AddedWord("來黃", listOf("ㄌㄞˊ", "ㄏㄨㄤˊ"), 0f),
            ),
        )
        assertEquals(pack.words.size, pack.words.count)
        assertEquals(-1, pack.words.find("來啵"))
    }

    @Test
    fun idsGoOnBehindThePack() {
        val pack = WordPack(packOf(words), listOf(name))
        val id = pack.words.find("黃仁勳")
        assertEquals(pack.words.size, id)
        assertEquals("黃仁勳", pack.words.text(id))
        assertFalse(pack.words.isKnown(id))
        assertTrue(pack.words.find("來人") in 0 until pack.words.size)
        assertEquals(0, pack.pairs.find(id, intArrayOf(0, id), 2, IntArray(2), ByteArray(2)))
    }
}
