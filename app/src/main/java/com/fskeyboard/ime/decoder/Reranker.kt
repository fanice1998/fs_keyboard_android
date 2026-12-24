package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading

/**
 * Orders the sentences of a [Proposal] again with the model's word on them: the score of the tables plus a
 * share of the model's. Sentences with a neighbouring key are asked under the reading they need, so
 * the two kinds can still be compared. What the tables got right for a protected word stays.
 */
internal class Reranker(private val vocabulary: RerankVocabulary, private val protection: WordProtection) {
    /** Everything one run needs, so the model can work on it on another thread. */
    class Job(val input: RerankInput, val typed: List<Sentence>, val swapped: List<Sentence>, val weight: Float)

    /** Null when the model has nothing to say about this proposal. [context] must not end in the open reading. */
    fun job(proposal: Proposal, context: String): Job? {
        val reading = proposal.reading
        val syllables = reading.syllables.size
        if (proposal.typed.isEmpty() || syllables > LONGEST) return null
        if (syllables == 1 && context.isEmpty()) return null
        if (!proposal.typed.all { RerankInput.canAsk(vocabulary, it.text, syllables) }) return null
        val swapped = proposal.swapped.take(SWAPS).filter { RerankInput.canAsk(vocabulary, it.text, syllables) }
        if (proposal.typed.size + swapped.size < 2) return null
        val questions = (proposal.typed + swapped).map { sentence ->
            RerankQuestion(if (syllables > 1 && !reading.abbreviated) readingOf(sentence, reading) else null, sentence.text)
        }
        return Job(RerankInput.of(vocabulary, context, questions), proposal.typed, swapped, if (syllables == 1) WEIGHT_ALONE else WEIGHT)
    }

    /** The new order. [scores] are the model's, one per sentence: the typed ones, then the swapped ones. */
    fun ranked(job: Job, scores: FloatArray): RankedSentences {
        val typed = job.typed.mapIndexed { at, it -> it.scored(it.score + job.weight * scores[at]) }
        val swapped = job.swapped.mapIndexed { at, it -> it.scored(it.score + job.weight * scores[typed.size + at]) }
        val order = typed.sortedWith(compareBy<Sentence> { it.rare }.thenByDescending { it.score })
        return RankedSentences(
            typed = if (protection.allows(job.typed.first(), order.first())) order else typed,
            swapped = swapped.sortedByDescending { it.score },
            swapWinsBy = SWAP_WINS_BY,
        )
    }

    private fun readingOf(sentence: Sentence, reading: TypedReading): List<SyllableReading> {
        val swaps = reading.swapsIn(sentence)
        return reading.syllables.mapIndexed { at, typed ->
            swaps[at]?.let { SyllableReading(SyllableIndex.bodyOf(it.marked), typed.tone) } ?: typed
        }
    }

    private companion object {
        const val LONGEST = 32

        /**
         * Sentences with a neighbouring key that are asked about. Each has a reading of its own, so they cost
         * the most, but with 2 more of the wrong keys stay wrong.
         */
        const val SWAPS = 4

        /**
         * Both the tables and the model speak for such a sentence, but what was typed is right far more often.
         * Swept from 4 to 10 on typed sentences with and without a wrong key.
         */
        const val SWAP_WINS_BY = 8f
        const val WEIGHT = 0.5f

        /** One syllable says little by itself, so the text before it counts more. */
        const val WEIGHT_ALONE = 2f
    }
}
