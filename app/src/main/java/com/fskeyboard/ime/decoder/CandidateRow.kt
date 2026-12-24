package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.selection.DecodedWord

/**
 * The sentences of a [Proposal] in the order to show, with the scores that gave it. [typed] and [swapped]
 * are told apart as in the proposal. One of [swapped] leads only when it is better by [swapWinsBy].
 */
internal class RankedSentences(val typed: List<Sentence>, val swapped: List<Sentence>, val swapWinsBy: Float) {
    /** The order of the word tables alone. */
    constructor(proposal: Proposal) : this(proposal.typed, proposal.swapped, SWAP_WINS_BY)

    private companion object {
        const val SWAP_WINS_BY = 6f
    }
}

/** Puts what was found for one reading into the order of the candidate row. */
internal object CandidateRow {
    /** So many sentences with a neighbouring key may lead. */
    private const val SWAPS_IN_FRONT = 2

    /** One this much worse is no better guess than the typed sentences, so it does not push them back. */
    private const val SWAP_LOSES_BY = 4f

    /** The row for [proposal] with its sentences as [ranked]. [learned] is the word this user picks here. */
    fun of(
        proposal: Proposal,
        ranked: RankedSentences = RankedSentences(proposal),
        learned: String? = null,
    ): List<DecodedWord> {
        val typed = ranked.typed
        val reading = proposal.reading
        val rows = LinkedHashMap<String, DecodedWord>()
        fun add(text: String, under: String = reading.marked) {
            if (text !in rows) rows[text] = DecodedWord(text, under)
        }
        fun add(sentence: Sentence) = add(sentence.text, reading.markedFor(sentence))

        val best = typed.firstOrNull()
        val bestScore = typed.maxOfOrNull { it.score } ?: 0f
        val others = ranked.swapped.filter { swap -> typed.none { it.text == swap.text } }
        if (best == null) {
            others.take(SentenceEngine.SENTENCES).forEach(::add)
        } else {
            val ahead = others.filter { it.score > bestScore + ranked.swapWinsBy }.take(SWAPS_IN_FRONT)
            ahead.forEach(::add)
            add(best)
            if (ahead.isEmpty()) others.firstOrNull { it.score > bestScore - SWAP_LOSES_BY }?.let(::add)
            // A swap takes the place of the last sentence, not one more.
            typed.drop(1).take(maxOf(0, SentenceEngine.SENTENCES - rows.size)).forEach(::add)
        }
        for (word in proposal.whole) {
            if (!word.supplement || rows.size < SentenceEngine.SENTENCES) add(word.text)
        }
        val row = rows.values.toList()
        val first = row.firstOrNull { it.text == learned } ?: return row
        return listOf(first) + (row - first)
    }
}
