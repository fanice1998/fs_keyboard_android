package com.fskeyboard.ime.decoder

import kotlin.math.ln

/** A word from outside the pack. [reading] has one marked syllable each, [chance] is P(reading | word). */
internal class ExtraWord(val text: String, val reading: List<String>, val chance: Double)

/**
 * Words given at the start and kept in memory. They only fill up a short row, like the pack's own supplement.
 * A word with a syllable the lexicon does not have is left out: it could never be typed.
 */
internal class ExtraWords(words: List<ExtraWord>, private val index: SyllableIndex) {
    private class Row(val word: ExtraWord, val syllables: List<Int>)

    private val rows: Map<Int, List<Row>> = words
        .map { word -> Row(word, word.reading.map { index.find(it) }) }
        .filter { row -> row.syllables.isNotEmpty() && row.syllables.all { it >= 0 } && row.word.chance > 0 }
        .groupBy { it.syllables.size }

    /** The words read exactly like [reading], each with ln P(reading | word) and the cost of its untyped glyphs. */
    fun matching(reading: TypedReading): List<Pair<String, Float>> = rows[reading.patterns.size].orEmpty().mapNotNull { row ->
        var own = ln(row.word.chance).toFloat()
        row.syllables.forEachIndexed { at, syllable -> own += index.cost(syllable, reading.patterns[at]) ?: return@mapNotNull null }
        row.word.text to own
    }

    fun readingsOf(text: String): List<String> =
        rows.values.flatten().filter { it.word.text == text }.map { it.word.reading.joinToString("") }
}
