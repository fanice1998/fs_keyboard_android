package com.fskeyboard.ime.trade

import com.fskeyboard.ime.decoder.TradeWord
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TradeSoundsTest {
    private val sounds = TradeSounds(
        TradeWord.parse(sequenceOf("黃疸\tㄏㄨㄤˊ ㄉㄢˇ\t1e-5", "了結\t˙ㄌㄜ ㄐㄧㄝˊ\t1e-5")),
    )

    private fun meets(typed: String) = sounds.meets(typed.split(' '))

    @Test
    fun aWordIsFoundAnywhereInWhatIsTyped() {
        assertTrue(meets("ㄏㄨㄤ ㄉㄢ"))
        assertTrue(meets("ㄧㄡ ㄏㄨㄤ ㄉㄢ ㄇㄚ"))
        assertTrue(meets("ㄌㄜ ㄐㄧㄝ"))
        assertFalse(meets("ㄉㄢ ㄏㄨㄤ"))
        assertFalse(meets("ㄇㄚ"))
    }

    @Test
    fun onlyTheLastSyllableMayBeOpen() {
        assertTrue(meets("ㄧㄡ ㄏㄨㄤ ㄉ"))
        assertFalse(meets("ㄏㄨㄤ ㄉ ㄇㄚ"))
    }
}
