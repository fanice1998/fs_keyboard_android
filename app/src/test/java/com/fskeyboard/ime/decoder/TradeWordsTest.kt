package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.selection.DecodeQuery
import com.fskeyboard.ime.selection.DecoderContract.Word
import com.fskeyboard.ime.selection.DecoderContract.Words
import com.fskeyboard.ime.selection.slip
import com.fskeyboard.ime.selection.slipsPerSyllable
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TradeWordsTest {
    private val everyday = Words(
        listOf(
            Word("塊", "ㄎㄨㄞˋ"), Word("雞", "ㄐㄧ"), Word("塊雞", "ㄎㄨㄞˋ ㄐㄧ"), Word("會計", "ㄎㄨㄞˋ ㄐㄧˋ"),
            Word("負", "ㄈㄨˋ"), Word("在", "ㄗㄞˋ"), Word("載", "ㄗㄞˋ"), Word("平衡", "ㄆㄧㄥˊ ㄏㄥˊ"),
            Word("閘道", "ㄓㄚˊ ㄉㄠˋ", supplement = true), Word("到", "ㄉㄠˋ"), Word("炸", "ㄓㄚˊ"),
        ),
        mapOf(
            "塊" to 1e-3, "雞" to 1e-3, "塊雞" to 2e-5, "會計" to 1e-5, "負" to 1e-3, "在" to 1e-2, "載" to 1e-4,
            "平衡" to 1e-4, "到" to 1e-2, "炸" to 1e-4,
        ),
        mapOf(("負" to "在") to 1e-2),
    )
    private val base = WordPack(packOf(everyday))

    private fun trades(vararg words: TradeWord, strength: Float = 1f) = TradeWords.of(base, listOf(TradeList(words.toList(), strength)))

    private fun word(text: String, reading: String, chance: Float) = TradeWord(text, reading.split(' '), chance)

    private fun with(trades: TradeWords, vararg new: AddedWord) = WordPack(packOf(everyday), new.toList(), trades)

    private fun first(trades: TradeWords, reading: String): String? {
        val engine = SentenceEngine(with(trades))
        return engine.propose(engine.reading(typed(reading, open = true)), "").typed.firstOrNull()?.text
    }

    @Test
    fun aRowHasAWordItsReadingAndItsChance() {
        val rows = TradeWord.parse(sequenceOf("# 註解", "", "會計\tㄎㄨㄞˋ ㄐㄧˋ\t0.00014", "公司用詞\tㄍㄨㄥ ㄙ ㄩㄥˋ ㄘˊ", "沒有注音", "\tㄍㄨㄥ\t1"))
        assertEquals(listOf("會計", "公司用詞"), rows.map { it.text })
        assertEquals(listOf("ㄎㄨㄞˋ", "ㄐㄧˋ"), rows[0].reading)
        assertEquals(1.4e-4f, rows[0].chance)
        assertEquals(TradeWord.UNRATED, rows[1].chance)
    }

    @Test
    fun withNothingInUseThePackIsAsItWas() {
        assertSame(TradeWords.NONE, TradeWords.of(base, emptyList()))
        assertArrayEquals(intArrayOf(ReadingTrie.ROOT), base.readings.roots)
        assertEquals("塊雞", first(TradeWords.NONE, "ㄎㄨㄞ ㄐㄧ"))
    }

    @Test
    fun aWordOfTheTradeComesForward() {
        assertEquals("會計", first(trades(word("會計", "ㄎㄨㄞˋ ㄐㄧˋ", 4e-4f)), "ㄎㄨㄞ ㄐㄧ"))
    }

    @Test
    fun howFarFollowsTheStrength() {
        val entry = base.readings.entry(base.words.find("會計"), listOf("ㄎㄨㄞˋ", "ㄐㄧˋ"))
        val gains = listOf(0.4f, 1f, 2.5f, 1000f).map { trades(word("會計", "ㄎㄨㄞˋ ㄐㄧˋ", 1e-4f), strength = it).gain(entry) }
        assertEquals(gains.sorted(), gains)
        assertEquals("nine times its everyday chance more", kotlin.math.ln(10f), gains[1], 1e-3f)
        assertEquals(TradeWords.MOST, gains.last())
    }

    @Test
    fun aRareWordFromTheUsersOwnListGetsAsFarAsOneThePackLacks() {
        val entry = base.readings.entry(base.words.find("會計"), listOf("ㄎㄨㄞˋ", "ㄐㄧˋ"))
        val everyday = base.words.chance(base.words.find("會計"))
        val gain = trades(word("會計", "ㄎㄨㄞˋ ㄐㄧˋ", TradeWord.UNRATED)).gain(entry)
        assertEquals(maxOf(everyday * 10, TradeWords.UNRATED_CHANCE), everyday * kotlin.math.exp(gain), 1e-6f)
        val common = base.readings.entry(base.words.find("平衡"), listOf("ㄆㄧㄥˊ", "ㄏㄥˊ"))
        assertEquals(kotlin.math.ln(10f), trades(word("平衡", "ㄆㄧㄥˊ ㄏㄥˊ", TradeWord.UNRATED)).gain(common), 1e-3f)
    }

    @Test
    fun aWordThatIsNoMoreCommonThereStaysWhereItIs() {
        assertSame(TradeWords.NONE, trades(word("會計", "ㄎㄨㄞˋ ㄐㄧˋ", 1e-6f)))
    }

    @Test
    fun aWordThePackDoesNotHaveIsAdded() {
        val added = trades(word("負載平衡", "ㄈㄨˋ ㄗㄞˋ ㄆㄧㄥˊ ㄏㄥˊ", 1e-5f))
        assertEquals("負在平衡", first(TradeWords.NONE, "ㄈㄨ ㄗㄞ ㄆㄧㄥ ㄏㄥ"))
        assertEquals("負載平衡", first(added, "ㄈㄨ ㄗㄞ ㄆㄧㄥ ㄏㄥ"))

        val pack = with(added)
        val id = pack.words.find("負載平衡")
        assertEquals(base.words.size, id)
        assertEquals("負載平衡", pack.words.text(id))
        assertEquals(1e-5f, pack.words.chance(id))
        assertTrue(pack.words.isKnown(id))
        assertEquals("ㄈㄨˋ", pack.syllables.marked(pack.words.firstSyllable(id)))
        assertEquals(base.words.find("會計"), pack.words.find("會計"))
        assertEquals("nothing was seen after it", 0, pack.pairs.find(id, intArrayOf(0), 1, IntArray(1), ByteArray(1)))
        pack.pairs.forCommonAfter(id, 10) { _, _ -> error("nothing was seen after it") }
        assertEquals(listOf("ㄈㄨˋㄗㄞˋㄆㄧㄥˊㄏㄥˊ"), SentenceEngine(pack).readingsOf("負載平衡"))
    }

    @Test
    fun aWordThePackOnlyFillsUpWithCanLead() {
        assertEquals("炸到", first(TradeWords.NONE, "ㄓㄚ ㄉㄠ"))
        assertEquals("閘道", first(trades(word("閘道", "ㄓㄚˊ ㄉㄠˋ", 1e-4f)), "ㄓㄚ ㄉㄠ"))
    }

    @Test
    fun anAddedWordStandsInFrontOfTheNext() {
        val added = trades(word("負載", "ㄈㄨˋ ㄗㄞˋ", 1e-3f))
        val engine = SentenceEngine(with(added))
        assertEquals("平衡", engine.propose(engine.reading(typed("ㄆㄧㄥ ㄏㄥ", open = true)), "負載").typed.first().text)
        assertEquals("負載平衡", first(added, "ㄈㄨ ㄗㄞ ㄆㄧㄥ ㄏㄥ"))
        engine.nextGlyphs(typed("ㄈㄨ ㄗㄞ", open = true), "")
        engine.nextGlyphs(emptyList(), "負載")
    }

    @Test
    fun aWordOfATradeThatIsAlsoNewGoesByTheTrade() {
        val new = AddedWord("負載", listOf("ㄈㄨˋ", "ㄗㄞˋ"), 1e-6f)
        val other = AddedWord("在雞", listOf("ㄗㄞˋ", "ㄐㄧ"), 1e-6f)
        val pack = with(trades(word("負載", "ㄈㄨˋ ㄗㄞˋ", 1e-3f)), new, other)
        val id = pack.words.find("負載")
        assertEquals(1e-3f, pack.words.chance(id))
        assertTrue(pack.words.isKnown(id))
        assertEquals(1, pack.words.readings(id).size)
        assertFalse("nothing is known about it", pack.words.isKnown(pack.words.find("在雞")))
        assertEquals(2, pack.words.count - pack.words.size)
    }

    @Test
    fun severalTradesShareOneTree() {
        val words = listOf("甲乙" to "ㄐㄧ ㄐㄧ", "甲乙丙" to "ㄐㄧ ㄐㄧ ㄉㄠˋ", "丁" to "ㄐㄧ", "戊" to "ㄉㄠˋ ㄗㄞˋ")
        val made = TradeWords.of(base, words.map { (text, reading) -> TradeList(listOf(word(text, reading, 1e-5f))) })
        val pack = with(made)
        for ((text, reading) in words) {
            val engine = SentenceEngine(pack)
            assertTrue(text, text in engine.words(engine.reading(typed(reading)), ""))
        }
        val everywhere = everyday.words.filter { !it.supplement }
        for (known in everywhere) {
            val engine = SentenceEngine(pack)
            assertTrue(known.text, known.text in engine.words(engine.reading(typed(known.reading)), ""))
        }
    }

    @Test
    fun theMostHelpfulOfSeveralListsCounts() {
        val rows = { chance: Float -> TradeList(listOf(word("新詞", "ㄐㄧ ㄉㄠˋ", chance), word("會計", "ㄎㄨㄞˋ ㄐㄧˋ", chance))) }
        val pack = with(TradeWords.of(base, listOf(rows(1e-4f), rows(3e-4f), rows(2e-4f))))
        assertEquals(3e-4f, pack.words.chance(pack.words.find("新詞")))
        val entry = pack.readings.entry(pack.words.find("會計"), listOf("ㄎㄨㄞˋ", "ㄐㄧˋ"))
        assertEquals(kotlin.math.ln(30f), pack.trades.gain(entry), 1e-3f)
    }

    @Test
    fun whatCannotBeTypedIsLeftOut() {
        val long = List(ReadingTrie.MAX_DEPTH + 1) { "ㄐㄧ" }.joinToString(" ")
        assertSame(TradeWords.NONE, trades(word("外星", "ㄅㄆㄇ ㄐㄧ", 1e-4f), word("很長", long, 1e-4f)))
    }

    @Test
    fun aSlipGetsHalfOfIt() {
        val pack = with(trades(word("會計", "ㄎㄨㄞˋ ㄐㄧˋ", 4e-4f)))
        val boosts = WordBoosts(pack, emptyList())
        val entry = pack.readings.entry(pack.words.find("會計"), listOf("ㄎㄨㄞˋ", "ㄐㄧˋ"))
        assertEquals(boosts.of(entry) / 2, boosts.of(entry, slipped = true), 1e-5f)
        assertTrue(boosts.of(entry) > 0f)
    }

    @Test
    fun turningATradeOnChangesTheAnswerOfTheSameDecoder() {
        val decoder = FeixueDecoder()
        var lists = emptyList<TradeList>()
        val jobs = java.util.concurrent.LinkedBlockingQueue<Runnable>()
        val data = object : DecoderData {
            override fun pack() = packOf(everyday)
            override fun boosts() = emptyList<WordRule>()
            override fun protections() = emptyList<WordRule>()
            override fun vocabulary() = throw java.io.IOException("no models here")
            override fun readingNetwork() = throw java.io.IOException()
            override fun textVocabulary() = throw java.io.IOException()
            override fun textNetwork() = throw java.io.IOException()
            override fun trades() = lists
        }
        fun runNext() = checkNotNull(jobs.poll(20, java.util.concurrent.TimeUnit.SECONDS)).run()
        fun lead() = decoder.decode(DecodeQuery(typed("ㄎㄨㄞ ㄐㄧ", open = true), "")) {}.sentences.first().text
        // The missing models fail after everything else, so then the loader is through.
        val through = java.util.concurrent.CountDownLatch(1)
        val loader = DecoderLoader(data, { jobs += it }, { through.countDown() })
        var told = 0
        loader.load(decoder) { told++ }
        assertTrue(through.await(20, java.util.concurrent.TimeUnit.SECONDS))
        runNext()
        assertEquals("塊雞", lead())

        lists = listOf(TradeList(listOf(word("會計", "ㄎㄨㄞˋ ㄐㄧˋ", 4e-4f))))
        loader.reloadWords(decoder) { told++ }
        runNext()
        assertEquals("會計", lead())
        assertEquals(2, told)

        lists = emptyList()
        loader.reloadWords(decoder) { told++ }
        runNext()
        assertEquals("塊雞", lead())

        loader.reloadWords(decoder) { told++ }
        assertNull("nothing was on and nothing is, so nothing is opened", jobs.poll(300, java.util.concurrent.TimeUnit.MILLISECONDS))
        assertFalse(told != 3)
    }
}
