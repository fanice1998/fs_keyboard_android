package com.fskeyboard.ime.candidate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BopomofoOrderTest {
    @Test
    fun aReadingSurvivesTheStoredForm() {
        val readings = listOf(
            listOf("ㄓㄨˋ"),
            listOf("ㄓㄨˇ"),
            listOf("ㄓㄨㄥ"),
            listOf("ㄋㄧˇ", "ㄏㄠˇ"),
            listOf("ㄓㄨㄥ", "ㄍㄨㄛ"),
            listOf("ㄇㄚ˙"),
        )
        for (syllables in readings) {
            val stored = checkNotNull(BopomofoOrder.qstring(syllables))
            val decoded = checkNotNull(BopomofoOrder.decode(stored)).map { it.body + it.tone.mark }
            assertEquals(syllables, decoded)
        }
        assertNull(BopomofoOrder.decode("\u0001"))
    }

    @Test
    fun joinedSyllablesAreSplitAgain() {
        assertEquals(listOf("ㄋㄧˇ", "ㄏㄠˇ"), BopomofoOrder.syllables("ㄋㄧˇㄏㄠˇ"))
        assertEquals(listOf("ㄋㄧˇ", "ㄏㄠˇ"), BopomofoOrder.syllables("ㄋㄧˇ ㄏㄠˇ"))
        assertNull(BopomofoOrder.syllables(""))
        assertNull(BopomofoOrder.syllables("ˋㄓ"))
        assertNull(BopomofoOrder.syllables("abc"))
    }
}
