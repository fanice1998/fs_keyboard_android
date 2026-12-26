package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.decoder.TradeWord.Companion.UNRATED
import java.util.BitSet
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * A row of a trade's word list: a word, its reading with one marked syllable each, and how often it comes up
 * where people write about that trade, on the scale of P(word). See docs/trade-words.md.
 */
internal class TradeWord(val text: String, val reading: List<String>, val chance: Float) {
    companion object {
        /** The chance of a word nobody counted, like one from the user's own list. */
        const val UNRATED = 0f

        /** Rows of `word, reading, chance` with tabs between and a space between syllables. `#` starts a comment. */
        fun parse(lines: Sequence<String>): List<TradeWord> = lines
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { it.split('\t') }
            .filter { it.size >= 2 && it[0].isNotEmpty() && it[1].isNotEmpty() }
            .map { TradeWord(it[0], it[1].split(' '), it.getOrNull(2)?.toFloatOrNull()?.takeIf { chance -> chance > 0f } ?: UNRATED) }
            .toList()
    }
}

/** The words of one trade and how much they count: 1 is as measured, less leaves more to everyday words. */
internal class TradeList(val words: List<TradeWord>, val strength: Float = 1f)

/**
 * What the trades in use change about a pack: words it has count for more, words it does not have are [added].
 * Everyday words keep their chance, so with nothing in use the pack says exactly what it said before.
 *
 * Nothing changes after [of], so any thread may use it.
 */
internal class TradeWords private constructor(
    /** One row per reading. They become part of the tables in [AddedWords]. */
    val added: List<AddedWord>,
    /** Entries of the pack by rising number, and what each gets. */
    private val raised: IntArray,
    private val gains: FloatArray,
) {
    private val isRaised = BitSet().apply { raised.forEach(::set) }

    /** What to add (ln) to an [entry] of the pack. */
    fun gain(entry: Int): Float = if (isRaised[entry]) gains[raised.binarySearch(entry)] else 0f

    companion object {
        /** A word somebody counted never gets more than this (ln) over its everyday chance. */
        const val MOST = 4f

        /** What a word nobody counted gets: this many times its everyday chance more, and at least this chance. */
        const val UNRATED_MORE = 9f
        const val UNRATED_CHANCE = 5e-5f

        val NONE = TradeWords(emptyList(), IntArray(0), FloatArray(0))

        /** What [lists] change about [pack], which has no added words itself. A word in several lists goes by the one that helps it most. */
        fun of(pack: WordPack, lists: List<TradeList>): TradeWords {
            val gains = java.util.TreeMap<Int, Float>()
            val added = LinkedHashMap<String, Added>()
            for (list in lists) {
                for (word in list.words) {
                    val entries = everydayEntries(pack, word.text)
                    if (entries.isNotEmpty()) {
                        val gain = gain(word.chance, pack.words.chance(pack.words.find(word.text)), list.strength)
                        if (gain > 0f) entries.forEach { gains.merge(it, gain) { a, b -> max(a, b) } }
                        continue
                    }
                    if (!canBeTyped(pack, word.reading)) continue
                    val chance = list.strength * if (word.chance == UNRATED) UNRATED_CHANCE else word.chance
                    val row = added.getOrPut(word.text) { Added() }
                    row.chance = max(row.chance, min(chance, 1f))
                    row.readings += word.reading
                }
            }
            if (gains.isEmpty() && added.isEmpty()) return NONE
            val rows = added.flatMap { (text, word) -> word.readings.map { AddedWord(text, it, word.chance, trade = true) } }
            return TradeWords(rows, gains.keys.toIntArray(), gains.values.toFloatArray())
        }

        private fun gain(chance: Float, everyday: Float, strength: Float): Float {
            // A rare word the user asked for gets as far as one the pack does not have.
            if (chance == UNRATED) return ln(1 + strength * max(UNRATED_MORE, UNRATED_CHANCE / everyday - 1))
            return min(MOST, ln(1 + strength * max(0f, chance / everyday - 1)))
        }

        /** The entries of [text] that typing finds. A rare writing stays where it is. */
        private fun everydayEntries(pack: WordPack, text: String): List<Int> {
            val id = pack.words.find(text)
            if (id < 0) return emptyList()
            return pack.words.readings(id).map { pack.readings.entry(id, it) }
                .filter { it >= 0 && !pack.readings.isSupplement(it) && !pack.readings.isRare(it) }
        }

        private fun canBeTyped(pack: WordPack, reading: List<String>): Boolean =
            reading.size in 1..ReadingTrie.MAX_DEPTH && reading.all { pack.syllables.find(it) >= 0 }
    }

    private class Added {
        var chance = 0f
        val readings = LinkedHashSet<List<String>>(2)
    }
}
