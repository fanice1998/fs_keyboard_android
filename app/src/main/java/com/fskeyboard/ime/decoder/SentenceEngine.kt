package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.selection.KeyReadings

/** What the word tables say about one reading, before a model or the user's picks change the order. */
internal class Proposal(
    val reading: TypedReading,
    /** Sentences for what was typed, best first; those with rare words last. */
    val typed: List<Sentence>,
    /** Sentences for the same keys with slips, best first. With a glide in the reading all of them are here. */
    val slipped: List<Sentence>,
    /** Words that cover the whole reading, supplement last. */
    val whole: List<FoundWord>,
    /** All the words there are, to tell whether a character stands in one. */
    val words: WordTable,
)

/**
 * Finds sentences and words in a [WordPack]. No model, no threads: the same question gets the same
 * answer. It keeps the last lattice to go on from, so one instance belongs to one thread.
 */
internal class SentenceEngine(
    private val pack: WordPack,
    boosts: List<WordRule> = emptyList(),
    /** More supplement words than the pack has. */
    extra: List<ExtraWord> = emptyList(),
) {
    private val extra = ExtraWords(extra, pack.syllables)
    private val boosted = WordBoosts(pack, boosts)
    private val lookup = WordLookup(pack, boosted, this.extra)
    private val lattice = Lattice(pack, boosted, Lattice.Marks.NONE)
    private val withRareWords = Lattice(pack, boosted, Lattice.Marks.RARE)
    private val withSlips = Lattice(pack, boosted, Lattice.Marks.SLIPS)
    private val withGlides = Lattice(pack, boosted, Lattice.Marks.SLIPS)
    private val search = SentenceSearch(pack)
    private val next = NextGlyphs(pack, boosted)

    /** [context] must not end in the open reading. */
    fun propose(reading: TypedReading, context: String): Proposal {
        val before = lookup.wordBefore(context)
        val glided = glided(reading, before)
        if (glided.isNotEmpty()) return Proposal(reading, emptyList(), glided, lookup.whole(reading, before), pack.words)
        val common = ordered(search.best(lattice.build(reading.typed, before), Column.PLAIN, SENTENCES))
        val typed = if (common.size < SENTENCES && !reading.abbreviated) {
            common + ordered(search.best(withRareWords.build(reading.typed, before), Column.MARKED, SENTENCES - common.size))
        } else {
            common
        }
        val slipped = reading.slipped?.let { search.best(withSlips.build(it, before), Column.MARKED, SENTENCES) }.orEmpty()
            .map { if (it.syllables.size < reading.syllables.size) it.scored(it.score - LOST_SYLLABLE) else it }
        return Proposal(reading, typed.distinctBy { it.text }, ordered(slipped), lookup.whole(reading, before), pack.words)
    }

    /** Sentences for a reading with a glide in it, best first. Empty when there is none or no words fit. */
    fun glided(reading: TypedReading, context: String): List<Sentence> = glided(reading, lookup.wordBefore(context))

    private fun glided(reading: TypedReading, before: Int): List<Sentence> =
        reading.glided?.let { ordered(search.best(withGlides.build(it, before), Column.MARKED, SENTENCES)) }.orEmpty()

    fun reading(syllables: List<SyllableReading>, slips: KeyReadings? = null, glide: KeyReadings? = null): TypedReading =
        TypedReading(syllables, slips, pack.syllables, glide)

    fun words(reading: TypedReading, context: String): List<String> =
        lookup.whole(reading, lookup.wordBefore(context)).filter { !it.supplement }.map { it.text }

    /** How likely each glyph comes next. Null when the words cannot tell. */
    fun nextGlyphs(reading: List<SyllableReading>, context: String): Map<Char, Float>? =
        next.after(lookup.wordBefore(context), reading)?.let { chances -> NextGlyphs.GLYPHS.indices.associate { NextGlyphs.GLYPHS[it] to chances[it] } }

    fun readingsOf(word: String): List<String> {
        val id = pack.words.find(word)
        val listed = if (id < 0) emptyList() else pack.words.readings(id)
        return (listed.map { reading -> reading.joinToString("") { pack.syllables.marked(it) } } + extra.readingsOf(word)).distinct()
    }

    fun isSyllable(syllable: SyllableReading): Boolean = lookup.isSyllable(syllable)

    private fun ordered(sentences: List<Sentence>): List<Sentence> =
        sentences.sortedWith(compareByDescending<Sentence> { it.score }.thenBy { !isEverydayWriting(it.text) })

    companion object {
        /** Sentences found, and as many as a model orders again. */
        const val SENTENCES = 8

        /** ln cost of a syllable that was only a key too many: often it was a short word like 欸 or 一. */
        private const val LOST_SYLLABLE = 3f
    }
}
