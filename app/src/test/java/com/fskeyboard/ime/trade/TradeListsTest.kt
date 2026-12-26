package com.fskeyboard.ime.trade

import com.fskeyboard.ime.candidate.EnglishWord
import com.fskeyboard.ime.decoder.TradeWord
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.SyllableTable
import com.fskeyboard.ime.projectFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The packaged lists of docs/trade-words.md. */
class TradeListsTest {
    private val lists = Trade.entries.associateWith { trade ->
        projectFile("src/main/assets/${trade.asset}").useLines { TradeWord.parse(it) }
    }
    private val english = Trade.entries.associateWith { trade ->
        projectFile("src/main/assets/${trade.englishAsset}").useLines { EnglishWord.parse(it) }
    }

    @Test
    fun everyRowCanBeTyped() {
        val known = projectFile("src/main/assets/${SyllableTable.ASSET}").inputStream().use { SyllableTable.read(it) }.tonelessSyllables
        for ((trade, words) in lists) for (word in words) {
            assertEquals("$trade ${word.text}", word.text.codePointCount(0, word.text.length), word.reading.size)
            assertTrue("$trade ${word.text}", word.reading.size in 2..8)
            for (syllable in word.reading) assertTrue("$trade ${word.text} $syllable", syllable.filterNot { it in "ˊˇˋ˙" } in known)
            assertTrue("$trade ${word.text}", word.chance > 0f && word.chance < 0.05f)
        }
    }

    @Test
    fun noWordIsThereTwiceAndCommonOnesComeFirst() {
        for ((trade, words) in lists) {
            assertEquals(trade.name, words.size, words.map { it.text }.toSet().size)
            assertEquals(trade.name, words.map { it.chance }.sortedDescending(), words.map { it.chance })
        }
    }

    @Test
    fun theSettingsSayHowManyThereAre() {
        for (trade in Trade.entries) {
            val size = lists.getValue(trade).size + english.getValue(trade).size
            assertTrue("$trade has $size", abs(size - trade.words) <= 100)
        }
    }

    @Test
    fun everyEnglishWordIsThereOnceAndCommonOnesComeFirst() {
        for ((trade, words) in english) {
            val rows = projectFile("src/main/assets/${trade.englishAsset}").useLines { lines -> lines.count { it.isNotBlank() && !it.startsWith("#") } }
            assertEquals(trade.name, rows, words.size)
            assertEquals(trade.name, words.size, words.map { it.text.lowercase() }.toSet().size)
            assertEquals(trade.name, words.map { it.chance }.sortedDescending(), words.map { it.chance })
            assertTrue(trade.name, words.all { it.chance < 0.01 })
        }
        assertTrue(english.getValue(Trade.IT).map { it.text }.containsAll(listOf("GitHub", "Kubernetes", "PostgreSQL", "API")))
    }

    @Test
    fun theListsHoldWhatTheyAreNamedFor() {
        val some = mapOf(
            Trade.IT to listOf("快取", "閘道", "過濾", "負載平衡", "正規表示式"),
            Trade.FINANCE to listOf("會計", "攤銷", "授信", "應收帳款", "損益表"),
            Trade.SALES to listOf("甄選", "面談", "轉換率", "目標受眾", "競品分析"),
            Trade.COMPANIES to listOf("思科", "台積電", "聯發科技", "台達電子"),
        )
        for ((trade, wanted) in some) {
            val there = lists.getValue(trade).map { it.text }.toSet()
            assertEquals(trade.name, emptyList<String>(), wanted - there)
        }
    }

    @Test
    fun anExampleIsTypedKeyByKeyIntoAnEmptyReading() {
        val done = ArrayList<String>()
        val later = ArrayDeque<Runnable>()
        val typing = ExampleTyping({ job, _ -> later += job }, { done += "drop" }, { key: KeyAction.Bopomofo -> done += key.label })
        fun run() {
            while (later.isNotEmpty()) later.removeFirst().run()
        }
        typing.play("ㄎㄨㄞㄐㄧ")
        run()
        assertEquals(listOf("drop", "ㄎ", "ㄨ", "ㄞ", "ㄐ", "ㄧ"), done)

        done.clear()
        typing.play("ㄅㄆㄇ")
        repeat(2) { later.removeFirst().run() }
        typing.play("ㄑㄧ")
        run()
        assertEquals("the second example ends the first", listOf("drop", "ㄅ", "ㄆ", "drop", "ㄑ", "ㄧ"), done)
        done.clear()
        typing.play("ㄅ")
        typing.stop()
        run()
        assertEquals(emptyList<String>(), done)
    }
}
