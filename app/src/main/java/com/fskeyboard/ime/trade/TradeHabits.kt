package com.fskeyboard.ime.trade

import com.fskeyboard.ime.decoder.ReadingTrie
import com.fskeyboard.ime.decoder.TradeWord
import com.fskeyboard.ime.decoder.WordTable
import java.io.File

/** A word that tells of a trade was typed. [word] is a number made from it, the word itself is not kept. */
internal data class TradeSign(val trade: Trade, val word: Int)

/**
 * The words that tell which work somebody does: in the list of one trade alone, not common elsewhere, and far more
 * common in the trade. A word like 模型 is in several lists, 檔案 is typed by everybody, and 翻身 is no more common in
 * a hospital, so none of them says anything.
 */
internal class TradeSigns(lists: Map<Trade, Collection<TradeWord>>, private val everyday: WordTable) {
    private val trades = HashMap<Int, Trade>()

    init {
        val seen = HashSet<Int>()
        for ((trade, words) in lists) {
            for (word in words) {
                val number = word.text.hashCode()
                if (!seen.add(number)) trades.remove(number) else if (isTelling(word)) trades[number] = trade
            }
        }
    }

    private fun isTelling(word: TradeWord): Boolean {
        val id = everyday.find(word.text)
        if (id < 0) return true
        val chance = everyday.chance(id)
        return chance < COMMON && word.chance >= chance * TIMES
    }

    /** The telling words in [text], read from left to right, always the longest word there is. */
    fun find(text: String): List<TradeSign> {
        val found = ArrayList<TradeSign>()
        var at = 0
        while (at < text.length) {
            var length = minOf(ReadingTrie.MAX_DEPTH, text.length - at)
            while (length > 1) {
                val word = text.substring(at, at + length)
                val trade = trades[word.hashCode()]
                if (trade != null) found += TradeSign(trade, word.hashCode())
                if (trade != null || everyday.find(word) >= 0) break
                length--
            }
            at += maxOf(1, length)
        }
        return found
    }

    companion object {
        /** From this P(word) on a word is everybody's: once in 100,000 words. */
        const val COMMON = 1e-5f

        /** A word tells when it is so many times as common in the trade as elsewhere. */
        const val TIMES = 10f
    }
}

/**
 * Which words that tell of a trade were typed on which day. It forgets after [DAYS] days and never leaves the phone.
 * It belongs to one thread at a time.
 *
 * The file has a row per word and day: the day since 1970, the trade and the word's number.
 */
internal class TradeHabits(private val file: File) {
    private class Row(val day: Long, val sign: TradeSign)

    private val rows = LinkedHashMap<Pair<Long, TradeSign>, Row>()

    init {
        val lines = if (file.isFile) runCatching { file.readLines() }.getOrDefault(emptyList()) else emptyList()
        for (line in lines) {
            val columns = line.split('\t')
            val day = columns[0].toLongOrNull() ?: continue
            val trade = Trade.entries.firstOrNull { it.id == columns.getOrNull(1) } ?: continue
            put(day, TradeSign(trade, columns.getOrNull(2)?.toIntOrNull() ?: continue))
        }
    }

    private fun put(day: Long, sign: TradeSign) {
        rows[day to sign] = Row(day, sign)
    }

    /** Adds what was typed [today], without the trades in [but]: those need no asking any more. */
    fun add(signs: List<TradeSign>, today: Long, but: Set<Trade>) {
        rows.values.removeAll { today - it.day !in 0 until DAYS || it.sign.trade in but }
        for (sign in signs) if (sign.trade !in but && rows.size < MOST_ROWS) put(today, sign)
    }

    /** The trade with the most different words, if there are enough of them on enough days. */
    fun often(): Trade? = rows.values.groupBy { it.sign.trade }
        .filterValues { typed -> typed.distinctBy { it.day }.size >= MIN_DAYS }
        .mapValues { (_, typed) -> typed.distinctBy { it.sign }.size }
        .filterValues { it >= MIN_WORDS }
        .maxByOrNull { it.value }?.key

    fun save() {
        file.parentFile?.mkdirs()
        file.writeText(rows.values.joinToString("") { "${it.day}\t${it.sign.trade.id}\t${it.sign.word}\n" })
    }

    companion object {
        const val DAYS = 14L
        const val MIN_DAYS = 3
        const val MIN_WORDS = 10
        private const val MOST_ROWS = 2000
    }
}
