package com.fskeyboard.ime.decoder

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RerankInputTest {
    // 今 8, 天 9, 金 10, 田 11, 吧 12
    private val vocabulary = RerankVocabulary(listOf("今", "天", "金", "田", "吧"), listOf("ㄐㄧㄣ", "ㄊㄧㄢ", "ㄅㄚ"))
    private val reading = typed("ㄐㄧㄣ ㄊㄧㄢ")

    private fun input(vararg texts: String, context: String = "") =
        RerankInput.of(vocabulary, context, texts.map { RerankQuestion(reading, it) })

    /** The tokens [token] sees. */
    private fun RerankInput.seen(token: Int): List<Int> = (0 until length).filter { mask()[token * length + it] == 1.toByte() }

    @Test
    fun answersShareTheReadingAndTheirCommonStart() {
        val input = input("今天", "今田", "金天", context = "吧?")
        // BOS 吧 ? SEP ㄐㄧㄣ ㄊㄧㄢ OUT 今 金
        assertArrayEquals(longArrayOf(1, 12, 4, 2, 0, 0, 3, 8, 10), input.ids)
        assertArrayEquals(longArrayOf(0, 0, 0, 0, 2, 3, 0, 0, 0), input.bases)
        assertArrayEquals(longArrayOf(0, 0, 0, 0, 1, 1, 0, 0, 0), input.tones)
        assertArrayEquals(longArrayOf(0, 0, 0, 0, 1, 1, 0, 2, 2), input.types)
        assertArrayEquals(longArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 7), input.positions)
        assertEquals((0..7).toList(), input.seen(7))
        assertEquals("not the other start", (0..6).toList() + 8, input.seen(8))
        assertArrayEquals(longArrayOf(6, 7, 8), input.asked)
        assertArrayEquals(arrayOf(longArrayOf(0, 1), longArrayOf(0, 1), longArrayOf(0, 2)), input.askedAt)
        assertArrayEquals(arrayOf(longArrayOf(2, 3), longArrayOf(2, 5), longArrayOf(4, 3)), input.answers)
    }

    @Test
    fun aToneNobodyTypedIsZeroAndAQuestionMayLeaveTheReadingOut() {
        val open = RerankInput.of(vocabulary, "", listOf(RerankQuestion(typed("ㄐㄧㄣ ㄊㄧㄢˊ", open = true), "今天")))
        assertArrayEquals(longArrayOf(0, 0, 0, 2, 0, 0), open.tones)
        val without = RerankInput.of(vocabulary, "", listOf(RerankQuestion(null, "今天")))
        assertArrayEquals(longArrayOf(1, 2, 3, 8), without.ids)
    }

    @Test
    fun anotherReadingBranchesOffWhereItDiffers() {
        val input = RerankInput.of(vocabulary, "", listOf(RerankQuestion(reading, "今天"), RerankQuestion(typed("ㄐㄧㄣ ㄅㄚ˙"), "今吧")))
        // BOS SEP ㄐㄧㄣ ㄊㄧㄢ OUT 今 | ㄅㄚ˙ OUT 今
        assertArrayEquals(longArrayOf(0, 1, 2, 3, 4, 5, 3, 4, 5), input.positions)
        assertEquals(listOf(0, 1, 2, 6, 7, 8), input.seen(8))
        assertArrayEquals(longArrayOf(4, 5, 7, 8), input.asked)
        assertArrayEquals(longArrayOf(2, 3), input.askedAt[1])
    }

    @Test
    fun aLastSyllableThatMayBeAParticleIsAlsoReadNeutral() {
        val input = RerankInput.of(vocabulary, "", listOf("今吧", "金吧").map { RerankQuestion(typed("ㄐㄧㄣ ㄅㄚ"), it) })
        assertEquals(4, input.answers.size)
        assertEquals(setOf(1L, 5L), input.tones.filter { it > 0 }.toSet())
        // Each question has its rows next to each other, and the better one counts.
        assertArrayEquals(floatArrayOf(-1f, -2f), input.perQuestion(floatArrayOf(-3f, -1f, -2f, -9f)), 0f)
        assertEquals(1, RerankInput.of(vocabulary, "", listOf(RerankQuestion(typed("ㄐㄧㄣ ㄅㄚ˙"), "今吧"))).answers.size)
    }

    @Test
    fun onlyTheEndOfALongTextIsRead() {
        val input = input("今天", context = "天".repeat(99) + "金")
        assertEquals(64, input.ids.drop(1).takeWhile { it != RerankVocabulary.SEP }.size)
        assertEquals(10L, input.ids[64])
    }

    @Test
    fun aQuestionNeedsKnownCharactersOnePerSyllable() {
        assertTrue(RerankInput.canAsk(vocabulary, "今天", 2))
        assertFalse(RerankInput.canAsk(vocabulary, "今天", 3))
        assertFalse(RerankInput.canAsk(vocabulary, "今夭", 2))
    }
}
