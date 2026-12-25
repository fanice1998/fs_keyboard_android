package com.fskeyboard.ime.decoder

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What [NextWords] asks 會意 and what it makes of the answers, with a made-up model. */
class NextWordsTest {
    private val characters = TextVocabulary("我們一起去說吃飯好", beginning = 2, unknown = 1, gap = 12, longest = 16, before = 14, fewCharacters = 1)

    /** Goes on with 一起吃 and 說好; a sentence scores higher the earlier its first character is in [liked]. */
    private class Model(private val characters: TextVocabulary, private val liked: String) : ContinuingModel {
        val continuations = ArrayList<IntArray>()
        val scored = ArrayList<List<String>>()

        override fun score(input: TextInput): FloatArray {
            val texts = input.sentences.map { characters.text(it) }
            scored += texts
            return FloatArray(texts.size) { at -> liked.indexOf(texts[at].first()).let { if (it < 0) -100f else -it.toFloat() } }
        }

        override fun goOn(numbers: IntArray, steps: Int): List<Pair<IntArray, Float>> {
            continuations += numbers
            return listOf("一起吃", "說好").map { text -> ids(text) to -1f }
        }

        fun ids(text: String) = characters.input("", listOf(text)).sentences[0]

        override fun interrupt() {}

        override fun close() {}
    }

    private val jobs = LinkedBlockingQueue<Runnable>()

    private fun answer(next: NextWords, context: String, tables: List<String>): List<String>? {
        var answered: List<String>? = null
        next.ask(context, tables) { answered = it }
        jobs.poll(3, TimeUnit.SECONDS)?.run()
        return answered
    }

    private fun words(vararg texts: String): WordTable {
        // A pack with these words and nothing else.
        val sorted = texts.sorted()
        val records = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
        val offsets = ByteBuffer.allocate(4 * sorted.size).order(ByteOrder.LITTLE_ENDIAN)
        for ((id, text) in sorted.withIndex()) {
            offsets.putInt(id * 4, records.position())
            records.put(1).put(text.length.toByte())
            text.forEach { records.putChar(it) }
            records.put(0)
        }
        val chances = ByteBuffer.allocate(4 * sorted.size).order(ByteOrder.LITTLE_ENDIAN)
        val byText = ByteBuffer.allocate(4 * sorted.size).order(ByteOrder.LITTLE_ENDIAN)
        sorted.indices.forEach { byText.putInt(it * 4, it) }
        return WordTable(offsets, records, chances, byText)
    }

    @Test
    fun theTablesAndTheFirstWordsOfEachWayOnAreOrderedByTheText() {
        val model = Model(characters, liked = "一說去我")
        val next = NextWords(characters, words("一起", "說"), { model }, { jobs += it })
        assertEquals(listOf("一起", "說", "去", "我們"), answer(next, "今天我們", listOf("去", "我們")))
        // 會意 read [BOS] and the text, and wrote 8 ways of 4 characters, which end at the mark.
        assertEquals(listOf(5, NextWords.WAYS, NextWords.STEPS, 12, 3, 2, 1, 1, 3, 4).toList(), model.continuations.last().toList())
        // Words of one length are asked together.
        assertEquals(listOf(listOf("去", "說"), listOf("我們", "一起")), model.scored)
        next.close()
    }

    @Test
    fun wordsItCannotReadStayBehindAndNoMoreThanEightAreGiven() {
        val model = Model(characters, liked = "一說去我")
        val next = NextWords(characters, words(), { model }, { jobs += it })
        val tables = listOf("ABC", "飯", "好", "龘", "我們", "去", "說", "吃", "我")
        val answered = answer(next, "我們", tables)!!
        assertEquals(listOf("一", "說", "去", "我", "我們", "飯", "好", "吃"), answered)
        assertEquals(listOf("去", "ABC"), NextWords.rank(listOf("去" to -1f), listOf("ABC")))
        next.close()
    }

    @Test
    fun aCancelledAskAndAModelThatDoesNotOpenGiveNoAnswer() {
        val model = Model(characters, liked = "一")
        val next = NextWords(characters, words(), { model }, { jobs += it })
        var answered: List<String>? = null
        next.ask("我們", listOf("去")) { answered = it }
        next.cancel()
        jobs.poll(1, TimeUnit.SECONDS)?.run()
        assertNull(answered)

        val broken = NextWords(characters, words(), { error("no file") }, { jobs += it })
        assertNull(answer(broken, "我們", listOf("去")))
        next.close()
        broken.close()
    }

    @Test
    fun idsAreTurnedBackIntoText() {
        assertEquals("我們一起", characters.text(intArrayOf(3, 4, 5, 6, 12, 0, 1, 2)))
    }
}
