package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.ZhuyinTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyllableIndexTest {
    private val index = SyllableIndex(
        listOf("ㄅㄨ", "ㄅㄨˋ", "ㄅㄨㄟˋ", "ㄋㄧㄢˊ", "ㄋㄧㄤˊ", "ㄋㄧㄢˋ", "ㄕ", "ㄕˊ", "ㄕㄢ", "ㄉㄜ˙").sortedWith(SyllableIndex.ORDER),
    )

    private fun matches(body: String, tone: ZhuyinTone, initialOnly: Boolean = false): List<String> {
        val pattern = index.pattern(SyllableReading(body, tone), initialOnly)
        return (0 until 10).filter { index.cost(it, pattern) != null }.map { index.marked(it) }
    }

    @Test
    fun aWholeSyllableStandsForItsTonesOnly() {
        assertEquals(listOf("ㄅㄨ", "ㄅㄨˋ"), matches("ㄅㄨ", ZhuyinTone.NONE))
        assertEquals(listOf("ㄅㄨ"), matches("ㄅㄨ", ZhuyinTone.LEVEL))
        assertEquals(listOf("ㄅㄨˋ"), matches("ㄅㄨ", ZhuyinTone.FOURTH))
        assertEquals(emptyList<String>(), matches("ㄅㄨ", ZhuyinTone.THIRD))
    }

    @Test
    fun aHalfTypedSyllableStandsForWhatItCouldBecome() {
        assertEquals(listOf("ㄋㄧㄢˊ", "ㄋㄧㄢˋ", "ㄋㄧㄤˊ"), matches("ㄋㄧ", ZhuyinTone.NONE))
        assertEquals(listOf("ㄋㄧㄢˋ"), matches("ㄋㄧ", ZhuyinTone.FOURTH))
        val pattern = index.pattern(SyllableReading("ㄋㄧ", ZhuyinTone.NONE), initialOnly = false)
        assertEquals("one glyph is missing", -SyllablePattern.MISSING_GLYPH, index.cost(index.find("ㄋㄧㄢˊ"), pattern))
    }

    @Test
    fun aLoneInitialStandsForEverySyllableThatStartsWithIt() {
        assertEquals(listOf("ㄕ", "ㄕˊ"), matches("ㄕ", ZhuyinTone.NONE))
        assertEquals(listOf("ㄕ", "ㄕˊ", "ㄕㄢ"), matches("ㄕ", ZhuyinTone.NONE, initialOnly = true))
    }

    @Test
    fun aSyllableIsKnownUnderItsTone() {
        assertTrue(index.has(SyllableReading("ㄉㄜ", ZhuyinTone.NEUTRAL)))
        assertTrue(index.has(SyllableReading("ㄉㄜ", ZhuyinTone.NONE)))
        assertFalse(index.has(SyllableReading("ㄉㄜ", ZhuyinTone.LEVEL)))
        assertFalse(index.has(SyllableReading("ㄋㄧ", ZhuyinTone.NONE)))
        assertEquals("ㄉㄜ˙", index.marked(index.find("ㄉㄜ˙")))
        assertEquals(-1, index.find("ㄋㄧˇ"))
    }
}
