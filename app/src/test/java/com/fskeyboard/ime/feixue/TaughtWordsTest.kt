package com.fskeyboard.ime.feixue

import com.fskeyboard.ime.candidate.BopomofoOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaughtWordsTest {
    @Test
    fun aRowOfTheOldFileKeepsItsWordAndReading() {
        val word = TaughtWords.word(BopomofoOrder.qstring(listOf("ㄈㄟ", "ㄒㄩㄝˇ"))!!, "飛雪", -2.0)!!
        assertEquals("飛雪", word.text)
        assertEquals(listOf("ㄈㄟ", "ㄒㄩㄝˇ"), word.reading)
        assertEquals(0.135, word.chance, 0.001)
    }

    @Test
    fun theChanceStaysOneTheEngineCanUse() {
        val reading = BopomofoOrder.qstring(listOf("ㄈㄟ"))!!
        assertEquals(1.0, TaughtWords.word(reading, "飛", 3.0)!!.chance, 0.0)
        assertEquals(1e-6, TaughtWords.word(reading, "飛", -99.0)!!.chance, 0.0)
    }

    @Test
    fun aRowThatSaysNothingIsLeftOut() {
        assertNull(TaughtWords.word("?", "飛", -2.0))
        assertNull(TaughtWords.word(BopomofoOrder.qstring(listOf("ㄈㄟ"))!!, " ", -2.0))
    }
}
