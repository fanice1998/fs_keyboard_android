package com.fskeyboard.ime.keyboard

import com.fskeyboard.ime.readProjectFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyPriorTest {
    private val table = SyllableTable.parse(readProjectFile("src/main/assets/zhuyin/syllables.tsv").lineSequence())
    private val prior = KeyPrior(table)

    private fun weights(open: String): Map<String, Float> = prior.weights(open)

    private fun Map<String, Float>.of(label: String): Float = getValue(label)

    @Test
    fun afterBNothingFitsYu() {
        val w = weights("ㄅ")
        assertEquals(KeyPrior.IMPOSSIBLE, w.of("ㄩ"), 0f)
        for (key in listOf("ㄨ", "ㄧ", "ㄚ")) assertTrue(key, w.of(key) > w.of("ㄩ"))
    }

    @Test
    fun afterGNothingFitsI() {
        val w = weights("ㄍ")
        assertEquals(KeyPrior.IMPOSSIBLE, w.of("ㄧ"), 0f)
        assertTrue(w.of("ㄨ") > w.of("ㄧ"))
    }

    @Test
    fun afterXNothingFitsU() {
        val w = weights("ㄒ")
        assertEquals(KeyPrior.IMPOSSIBLE, w.of("ㄨ"), 0f)
        assertTrue(w.of("ㄧ") > w.of("ㄨ"))
        assertTrue(w.of("ㄩ") > w.of("ㄨ"))
    }

    @Test
    fun withNothingOpenTheToneKeysAreLowest() {
        val w = weights("")
        for (tone in listOf("ˊ", "ˇ", "ˋ", "˙")) {
            assertEquals(tone, KeyPrior.IMPOSSIBLE, w.of(tone), 0f)
        }
        assertTrue(w.of("ㄅ") > KeyPrior.IMPOSSIBLE)
        assertTrue(w.of("ㄚ") > KeyPrior.IMPOSSIBLE)
    }

    @Test
    fun aLegalSyllableMayBeFollowedByAToneOrTheNextSyllable() {
        val w = weights("ㄏㄠ")
        assertTrue(w.of("ˊ") > KeyPrior.IMPOSSIBLE)
        assertTrue(w.of("ㄋ") > KeyPrior.IMPOSSIBLE)
    }

    @Test
    fun anIllegalOpenSyllableTakesNoTone() {
        assertEquals(KeyPrior.IMPOSSIBLE, weights("ㄅ").of("ˋ"), 0f)
    }

    @Test
    fun wordsDecideBetweenKeysThatBothFitTheSyllable() {
        val plain = weights("ㄗ")
        val withWords = prior.weights("ㄗ", mapOf('ㄞ' to 0.9f, 'ㄠ' to 0.1f))
        assertEquals(1f, withWords.of("ㄞ"), 0f)
        assertTrue(withWords.of("ㄞ") / withWords.of("ㄨ") > plain.of("ㄞ") / plain.of("ㄨ"))
        assertTrue("what no word goes on with can still be typed", withWords.of("ㄨ") > withWords.of("ㄆ"))
        assertTrue(withWords.values.all { it in KeyPrior.UNLIKELY..1f })
        assertEquals(plain.keys, withWords.keys)
    }

    @Test
    fun everyWeightStaysInRange() {
        for (open in listOf("", "ㄅ", "ㄍ", "ㄒ", "ㄏㄠ", "ㄋㄧ")) {
            for ((label, value) in weights(open)) {
                assertTrue("$open $label", value in KeyPrior.IMPOSSIBLE..1f)
            }
        }
    }
}
