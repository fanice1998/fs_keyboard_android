package com.fskeyboard.ime.decoder

import kotlin.math.ln

/**
 * Words a person asked to put further up, by reading: `assets/word-rules/word-boost.tsv`. A tone that
 * was typed has to be the one in the table, because only then does the lattice find the word. The words of the
 * trades in use come on top.
 */
internal class WordBoosts(pack: WordPack, rows: List<WordRule>) {
    private val entries: IntArray = rows.map { it.entry(pack) }.toIntArray().apply { sort() }

    private val trades = pack.trades

    /** What a word gets (ln) under [entry]. A trade counts for less when the keys were not quite its reading. */
    fun of(entry: Int, slipped: Boolean = false): Float {
        val asked = if (entries.binarySearch(entry) >= 0) BOOST else 0f
        val trade = trades.gain(entry)
        return if (trade == 0f) asked else asked + if (slipped) SLIPPED_SHARE * trade else trade
    }

    companion object {
        val BOOST = ln(10f)
        const val SLIPPED_SHARE = 0.5f
    }
}

/** A word under one reading, as the rule tables list it. */
internal data class WordRule(val word: String, val reading: List<String>) {
    /** The lexicon's entry for it, or -1. */
    fun entry(pack: WordPack): Int {
        val id = pack.words.find(word)
        return if (id < 0) -1 else pack.readings.entry(id, reading)
    }

    companion object {
        /** Rows of `word, reading, …` with tabs between, a space between syllables and `#` in front of comments. */
        fun parse(lines: Sequence<String>): List<WordRule> = lines
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { it.split('\t') }
            .filter { it.size >= 2 }
            .map { WordRule(it[0], it[1].split(' ')) }
            .toList()
    }
}
