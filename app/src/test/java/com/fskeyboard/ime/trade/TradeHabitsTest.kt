package com.fskeyboard.ime.trade

import com.fskeyboard.ime.decoder.TradeWord
import com.fskeyboard.ime.decoder.WordPack
import com.fskeyboard.ime.decoder.packOf
import com.fskeyboard.ime.selection.DecoderContract.Word
import com.fskeyboard.ime.selection.DecoderContract.Words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TradeHabitsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val everyday = WordPack(
        packOf(
            Words(
                listOf(
                    Word("檔案", "ㄉㄤˇ ㄢˋ"), Word("機會", "ㄐㄧ ㄏㄨㄟˋ"), Word("計算", "ㄐㄧˋ ㄙㄨㄢˋ"), Word("攤銷", "ㄊㄢ ㄒㄧㄠ"),
                    Word("翻身", "ㄈㄢ ㄕㄣ"),
                ),
                mapOf("檔案" to 7e-5, "機會" to 1e-4, "計算" to 5e-5, "攤銷" to 1e-7, "翻身" to 1e-6),
            ),
        ),
    ).words
    private val signs = TradeSigns(
        mapOf(
            Trade.IT to listOf("檔案", "負載平衡", "模型", "平衡").map(::word),
            Trade.FINANCE to listOf("攤銷", "會計", "模型").map(::word) + word("翻身", 5e-6f),
        ),
        everyday,
    )

    private fun word(text: String, chance: Float = 1e-3f) = TradeWord(text, listOf("ㄚ"), chance)

    private fun words(count: Int, trade: Trade = Trade.IT, from: Int = 0) = List(count) { TradeSign(trade, from + it) }

    private fun habits(name: String = "habits") = TradeHabits(folder.root.resolve(name))

    @Test
    fun onlyWordsOfOneTradeThatAreNotEverybodysTell() {
        assertEquals(listOf(TradeSign(Trade.IT, "負載平衡".hashCode())), signs.find("看一下負載平衡的檔案和模型"))
        assertEquals(listOf(Trade.FINANCE, Trade.FINANCE), signs.find("會計說要攤銷").map { it.trade })
        assertEquals(emptyList<TradeSign>(), signs.find(""))
        assertEquals("hardly more common there", emptyList<TradeSign>(), signs.find("翻身"))
    }

    @Test
    fun aWordAcrossTwoOthersIsNone() {
        assertEquals(emptyList<TradeSign>(), signs.find("有機會計算"))
    }

    @Test
    fun tenWordsOnThreeDaysAreOften() {
        val habits = habits()
        habits.add(words(9), 100, emptySet())
        habits.add(words(9), 101, emptySet())
        habits.add(words(9), 102, emptySet())
        assertNull("the same nine words", habits.often())
        habits.add(words(1, from = 50), 102, emptySet())
        assertEquals(Trade.IT, habits.often())
    }

    @Test
    fun manyWordsOnOneDayAreNot() {
        val habits = habits()
        habits.add(words(40), 100, emptySet())
        habits.add(words(40, from = 40), 101, emptySet())
        assertNull(habits.often())
    }

    @Test
    fun afterTwoWeeksADayIsForgotten() {
        val habits = habits()
        for (day in 100L..102L) habits.add(words(5, from = day.toInt() * 10), day, emptySet())
        habits.add(emptyList(), 113, emptySet())
        assertEquals(Trade.IT, habits.often())
        habits.add(emptyList(), 114, emptySet())
        assertNull(habits.often())
    }

    @Test
    fun theOneWithTheMostWordsComesFirst() {
        val habits = habits()
        for (day in 100L..102L) habits.add(words(12) + words(15, Trade.SALES), day, emptySet())
        assertEquals(Trade.SALES, habits.often())
        habits.add(emptyList(), 102, but = setOf(Trade.SALES))
        assertEquals(Trade.IT, habits.often())
    }

    @Test
    fun theFileHasNumbersAndNoText() {
        val habits = habits()
        for (day in 100L..102L) habits.add(signs.find("負載平衡") + words(12), day, emptySet())
        habits.save()
        val text = folder.root.resolve("habits").readText()
        assertTrue(text.isNotEmpty())
        assertFalse(text.any { Character.isIdeographic(it.code) })
        assertEquals(Trade.IT, habits().often())
    }

    @Test
    fun aBrokenFileIsReadAsFarAsItGoes() {
        folder.root.resolve("odd").writeText("x\n100\tnone\t1\n100\tit\n\n100\tit\t7\n")
        val habits = habits("odd")
        habits.save()
        assertEquals("100\tit\t7\n", folder.root.resolve("odd").readText())
    }
}
