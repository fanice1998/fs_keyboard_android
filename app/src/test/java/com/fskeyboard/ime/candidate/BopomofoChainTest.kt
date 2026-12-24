package com.fskeyboard.ime.candidate

import com.fskeyboard.ime.keyboard.ZhuyinTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How typed bopomofo is cut into syllables, and what tone and delete do to the last one. */
class BopomofoChainTest {
    @Test
    fun aLeadingToneIsIgnoredAndALaterToneReplacesTheOpenOne() {
        val chain = BopomofoChain()
        assertFalse(chain.append('ˋ'))
        assertTrue(chain.isEmpty)
        chain.append('ㄚ')
        chain.append('ˋ')
        chain.append('ˊ')
        assertEquals(listOf("ㄚˊ"), syllables(chain))
    }

    @Test
    fun syllablesChainWhenTheNextInitialCannotExtendTheCurrentOne() {
        assertEquals(listOf("ㄅㄚ", "ㄅㄚ"), syllables(type("ㄅㄚㄅㄚ")))
        assertEquals(listOf("ㄓㄨㄥ", "ㄍㄨㄛ"), syllables(type("ㄓㄨㄥㄍㄨㄛ")))
        assertEquals(listOf("ㄅㄚˋ", "ㄅㄚ"), syllables(type("ㄅㄚˋㄅㄚ")))
        assertEquals("ㄅㄚˋㄅㄚ", type("ㄅㄚˋㄅㄚ").text)
    }

    @Test
    fun anIllegalInitialMedialPairStartsTheNextSyllable() {
        for (pair in listOf("ㄍㄧ", "ㄐㄨ", "ㄓㄧ", "ㄅㄩ", "ㄈㄧ")) {
            assertEquals(pair.map { it.toString() }, syllables(type(pair)))
        }
        for (pair in listOf("ㄐㄧ", "ㄍㄨ", "ㄓㄨ")) assertEquals(listOf(pair), syllables(type(pair)))
    }

    @Test
    fun medialThenFinalStaysTogetherAndFinalThenMedialSplits() {
        for (whole in listOf("ㄧㄚ", "ㄐㄧㄤ", "ㄩㄝ", "ㄨㄛˇ")) assertEquals(listOf(whole), syllables(type(whole)))
        assertEquals(listOf("ㄚ", "ㄧ"), syllables(type("ㄚㄧ")))
    }

    @Test
    fun levelToneAddsNoGlyphAndClosesTheSyllable() {
        val chain = type("ㄍㄨㄥ")
        assertFalse(chain.lastToneChosen())
        assertTrue(chain.markLevel())
        assertTrue(chain.lastToneChosen())
        assertEquals("ㄍㄨㄥ", chain.text)
        chain.append('ㄨ')
        assertEquals(listOf(ZhuyinTone.LEVEL, ZhuyinTone.NONE), chain.readings().map { it.tone })
        assertFalse(BopomofoChain().markLevel())
    }

    @Test
    fun backspaceDropsTheToneThenTheGlyphsThenTheSyllable() {
        val chain = type("ㄅㄚˋ")
        chain.backspace()
        assertEquals(listOf(SyllableReading("ㄅㄚ", ZhuyinTone.NONE)), chain.readings())
        chain.backspace()
        assertEquals("ㄅ", chain.text)
        chain.backspace()
        assertTrue(chain.isEmpty)
        chain.backspace()
        assertTrue(chain.isEmpty)
    }

    @Test
    fun droppedFrontSyllablesCanBePutBack() {
        val chain = type("ㄐㄧㄣㄊㄧㄢˋ")
        val front = chain.readings().take(1)
        chain.dropFront(1)
        assertEquals(listOf("ㄊㄧㄢˋ"), syllables(chain))
        chain.insertFront(front)
        assertEquals(listOf("ㄐㄧㄣ", "ㄊㄧㄢˋ"), syllables(chain))
    }

    private fun type(glyphs: String) = BopomofoChain().also { chain -> glyphs.forEach { chain.append(it) } }

    private fun syllables(chain: BopomofoChain) = chain.readings().map { it.body + it.tone.mark }

    private fun BopomofoChain.keys() = readings().map { reading -> reading.keys.joinToString("") { it.glyph.toString() } }

    @Test
    fun everyKeyIsRememberedAlsoAToneThatWasReplaced() {
        val chain = type("ㄋ˙ˇㄏㄠ")
        chain.markLevel()
        assertEquals(listOf("ㄋˇ", "ㄏㄠ"), syllables(chain))
        assertEquals(listOf("ㄋ˙ˇ", "ㄏㄠ "), chain.keys())
        chain.backspace()
        chain.backspace()
        assertEquals(listOf("ㄋ˙ˇ", "ㄏ"), chain.keys())
        chain.backspace()
        chain.backspace()
        assertEquals("a delete takes back both tones", listOf("ㄋ"), chain.keys())
    }

    @Test
    fun aRepairedReadingStillKnowsItsKeys() {
        val chain = type("ㄍㄧㄣ")
        val repaired = chain.readings().reduce(SyllableReading::joined).withBody("ㄐㄧㄣ")
        chain.clear()
        chain.insertFront(listOf(repaired))
        chain.append('ㄊ')
        assertEquals(listOf("ㄐㄧㄣ", "ㄊ"), syllables(chain))
        assertEquals(listOf("ㄍㄧㄣ", "ㄊ"), chain.keys())
        chain.dropFront(1)
        assertEquals(listOf("ㄊ"), chain.keys())
    }
}
