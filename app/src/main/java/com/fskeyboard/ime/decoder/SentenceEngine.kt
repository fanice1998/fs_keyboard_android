package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.selection.Completion
import com.fskeyboard.ime.selection.SyllableAlt

/** What the word tables say about one reading, before a model or the user's picks change the order. */
internal class Proposal(
    val reading: TypedReading,
    /** The word in front, see [WordLookup.wordBefore]. */
    val before: Int,
    /** Sentences for what was typed, best first; those with rare words last. */
    val typed: List<Sentence>,
    /** Sentences that need a neighbouring key, best first. */
    val swapped: List<Sentence>,
    /** Words that cover the whole reading, supplement last. */
    val whole: List<FoundWord>,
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
    private val lattice = Lattice(pack, boosted, Lattice.Marks.SWAPS)
    private val withRareWords = Lattice(pack, boosted, Lattice.Marks.RARE)
    private val search = SentenceSearch(pack)

    /** [context] must not end in the open reading. */
    fun propose(reading: TypedReading, context: String): Proposal {
        val before = lookup.wordBefore(context)
        val columns = lattice.build(reading, before)
        val common = ordered(search.best(columns, Column.PLAIN, SENTENCES))
        val typed = if (common.size < SENTENCES && !reading.abbreviated) {
            common + ordered(search.best(withRareWords.build(reading, before), Column.MARKED, SENTENCES - common.size))
        } else {
            common
        }
        val swapped = if (reading.hasSwaps) ordered(search.best(columns, Column.MARKED, SENTENCES)) else emptyList()
        return Proposal(reading, before, typed.distinctBy { it.text }, swapped, lookup.whole(reading, before))
    }

    fun reading(syllables: List<SyllableReading>, neighbours: List<List<SyllableAlt>>? = null): TypedReading =
        TypedReading(syllables, neighbours, pack.syllables)

    fun words(reading: TypedReading, context: String): List<String> =
        lookup.whole(reading, lookup.wordBefore(context)).filter { !it.supplement }.map { it.text }

    fun completion(proposal: Proposal, sentence: String): Completion? =
        lookup.completion(proposal.reading, sentence, proposal.before)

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
    }
}
