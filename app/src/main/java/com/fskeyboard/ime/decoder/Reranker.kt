package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading

/**
 * Orders the sentences of a [Proposal] again with what the models say about them: the score of the tables plus
 * a share of each model's. Sentences with a neighbouring key are asked under the reading they need, so
 * the two kinds can still be compared. A sentence that drops a protected word of the tables' first one
 * stands behind those that keep it.
 *
 * It asks nobody itself, see [SentenceRanking].
 */
internal class Reranker(private val vocabulary: RerankVocabulary, private val protection: WordProtection) {
    /** The sentences to ask about, all with one character per syllable. */
    class Job(
        val typed: List<Sentence>,
        val swapped: List<Sentence>,
        val syllables: Int,
        /** For the model that knows the reading. Null when a sentence has a character it does not know. */
        val input: RerankInput?,
    )

    /** Null when no model has anything to say about this proposal. [context] must not end in the open reading. */
    fun job(proposal: Proposal, context: String): Job? {
        val reading = proposal.reading
        val syllables = reading.syllables.size
        if (syllables > LONGEST || syllables == 1 && context.isEmpty()) return null
        val typed = proposal.typed
        if (typed.isEmpty() || typed.any { it.text.codePointCount(0, it.text.length) != syllables }) return null
        val swapped = proposal.swapped.take(SWAPS).filter { RerankInput.canAsk(vocabulary, it.text, syllables) }
        if (typed.size + swapped.size < 2) return null
        val input = if (typed.all { RerankInput.canAsk(vocabulary, it.text, syllables) }) {
            val questions = (typed + swapped).map { sentence ->
                RerankQuestion(if (syllables > 1 && !reading.abbreviated) readingOf(sentence, reading) else null, sentence.text)
            }
            RerankInput.of(vocabulary, context, questions)
        } else {
            null
        }
        return Job(typed, swapped, syllables, input)
    }

    /**
     * The new order. [byReading] and [byText] are the scores of the two models, null without that model:
     * one per sentence, the typed ones and then the swapped ones.
     */
    fun ranked(job: Job, byReading: FloatArray?, byText: FloatArray? = null): RankedSentences {
        val weight = if (job.syllables == 1) READING_WEIGHT_ALONE else READING_WEIGHT
        val scored = (job.typed + job.swapped).mapIndexed { at, sentence ->
            sentence.scored(sentence.score + weight * (byReading?.get(at) ?: 0f) + TEXT_WEIGHT * (byText?.get(at) ?: 0f))
        }
        val typed = scored.take(job.typed.size)
        return RankedSentences(
            typed = typed.sortedWith(
                compareBy<Sentence> { it.rare }.thenBy { !protection.allows(typed.first(), it) }.thenByDescending { it.score },
            ),
            swapped = scored.drop(job.typed.size).sortedByDescending { it.score },
            margin = when {
                byText != null -> SwapMargin.WITH_TEXT
                byReading != null -> SwapMargin.WITH_READING
                else -> SwapMargin.TABLES
            },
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

        const val READING_WEIGHT = 0.5f

        /** One syllable says little by itself, so the text before it counts more. */
        const val READING_WEIGHT_ALONE = 2f

        /** The score is a base 10 logarithm, so 2.3 would count it as much as the tables. */
        const val TEXT_WEIGHT = 2.5f
    }
}
