package com.fskeyboard.ime.decoder

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TextInputTest {
    // 一 3, 二 4, 三 5, 四 6, 五 7, 〇 8, 𠀀 9; 1 is any other character, 90 a gap, 2 the beginning.
    private fun vocabulary(longest: Int = 64, before: Int = 62) =
        TextVocabulary("一二三四五〇𠀀", beginning = 2, unknown = 1, gap = 90, longest = longest, before = before, fewCharacters = 4)

    private fun before(context: String, vocabulary: TextVocabulary = vocabulary(), sentence: String = "一二") =
        vocabulary.input(context, listOf(sentence)).before

    @Test
    fun aSentenceIsItsCharacters() {
        val input = vocabulary().input("", listOf("一二", "𠀀龘"))
        assertArrayEquals(intArrayOf(2), input.before)
        assertArrayEquals(intArrayOf(3, 4), input.sentences[0])
        assertArrayEquals(intArrayOf(9, 1), input.sentences[1])
        assertArrayEquals("for the network", intArrayOf(1, 2, 2, 2, 3, 4, 9, 1), input.numbers())
    }

    @Test
    fun whateverIsNoCharacterIsOneGapAndNeverInFront() {
        assertArrayEquals(intArrayOf(2, 3, 4, 90, 5, 1, 8, 90), before("「OK! 一二,abc 123三龘〇。\n"))
    }

    @Test
    fun withFewCharactersOnlyThoseAtTheCaretCount() {
        assertArrayEquals(intArrayOf(2, 4, 5), before("一二三"))
        assertArrayEquals(intArrayOf(2, 5), before("一二，三"))
        assertArrayEquals(intArrayOf(2), before("一二三，"))
        assertArrayEquals(intArrayOf(2, 3, 4, 90, 5, 6), before("一二，三四"))
    }

    @Test
    fun aLongTextLosesItsStart() {
        val long = "二".repeat(80) + "一"
        assertEquals("the beginning and 62 characters, less the sentence", 62, before(long).size)
        assertEquals(3, before(long).last())
        // The gap that now stands in front goes too.
        assertArrayEquals(intArrayOf(2, 3, 4, 5, 6), before("五，一二三四", vocabulary(longest = 8)))
        // The limit in characters counts marks as well.
        assertArrayEquals(intArrayOf(2, 3, 4, 5, 6), before("五！！！一二三四", vocabulary(before = 6)))
    }

    /** Scores with the first character, and calls [during] in every run. */
    private class Counting(private val during: () -> Unit = {}) : SentenceModel<TextInput> {
        var runs = 0
        override fun score(input: TextInput): FloatArray {
            runs++
            during()
            return FloatArray(input.sentences.size) { input.sentences[it][0].toFloat() }
        }
        override fun interrupt() = Unit
        override fun close() = Unit
    }

    private val two = listOf(vocabulary().input("", listOf("一", "二")), vocabulary().input("", listOf("三")))

    @Test
    fun everyInputIsARunOfItsOwn() {
        val network = Counting()
        assertArrayEquals(floatArrayOf(3f, 4f, 5f), SeveralInputs(network).score(two), 0f)
        assertEquals(2, network.runs)
    }

    @Test
    fun aStopBetweenTwoRunsHoldsTheSecond() {
        lateinit var model: SeveralInputs<TextInput>
        val network = Counting { model.interrupt() }
        model = SeveralInputs(network)
        assertThrows(IllegalStateException::class.java) { model.score(two) }
        assertEquals(1, network.runs)
    }
}
