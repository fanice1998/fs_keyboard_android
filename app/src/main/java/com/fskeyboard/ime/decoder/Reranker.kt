package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading

/**
 * Orders the sentences of a [Proposal] again with what the models say about them: the score of the tables plus
 * a share of each model's. Sentences with slips are asked under the reading they need, so
 * the two kinds can still be compared. A sentence that drops a protected word of the tables' first one
 * stands behind those that keep it.
 *
 * It asks nobody itself, see [SentenceRanking].
 */
internal class Reranker(private val vocabulary: RerankVocabulary, private val protection: WordProtection) {
    /** The sentences to ask about. */
    class Job(
        /** All with one character per typed syllable. */
        val typed: List<Sentence>,
        /** Those of one length stand together, because a run of a model takes only one. */
        val slipped: List<Sentence>,
        val syllables: Int,
        /** For the model that knows the reading, run after run. Null when a sentence has a character it does not know. */
        val input: List<RerankInput>?,
    )

    /** Null when no model has anything to say about this proposal. [context] must not end in the open reading. */
    fun job(proposal: Proposal, context: String): Job? {
        val reading = proposal.reading
        val syllables = reading.syllables.size
        if (syllables > LONGEST || syllables == 1 && context.isEmpty()) return null
        val typed = proposal.typed
        if (typed.any { it.text.length() != syllables }) return null
        val slipped = proposal.slipped.take(if (reading.glided == null) SLIPS else SentenceEngine.SENTENCES)
            .filter { RerankInput.canAsk(vocabulary, it.text, it.text.length()) }
            .groupBy { it.text.length() }
            .toSortedMap(compareBy({ it != syllables }, { it }))
        if (typed.size + slipped.values.sumOf { it.size } < 2) return null

        fun question(sentence: Sentence, syllables: List<SyllableReading>) =
            RerankQuestion(if (syllables.size > 1 && !reading.abbreviated) syllables else null, sentence.text)
        val input = if (typed.all { RerankInput.canAsk(vocabulary, it.text, syllables) }) {
            val together = typed.map { question(it, reading.syllables) } +
                slipped[syllables].orEmpty().map { question(it, it.syllables) }
            val apart = slipped.filterKeys { it != syllables }.values.map { some -> some.map { question(it, it.syllables) } }
            (listOf(together) + apart).filter { it.isNotEmpty() }.map { RerankInput.of(vocabulary, context, it) }
        } else {
            null
        }
        return Job(typed, slipped.values.flatten(), syllables, input)
    }

    /**
     * The new order. [byReading] and [byText] are the scores of the two models, null without that model:
     * one per sentence, the typed ones and then the slipped ones.
     */
    fun ranked(job: Job, byReading: FloatArray?, byText: FloatArray? = null): RankedSentences {
        val weight = if (job.syllables == 1) READING_WEIGHT_ALONE else READING_WEIGHT
        val scored = (job.typed + job.slipped).mapIndexed { at, sentence ->
            sentence.scored(sentence.score + weight * (byReading?.get(at) ?: 0f) + TEXT_WEIGHT * (byText?.get(at) ?: 0f))
        }
        val typed = scored.take(job.typed.size)
        return RankedSentences(
            typed = typed.sortedWith(
                compareBy<Sentence> { it.rare }.thenBy { !protection.allows(typed.first(), it) }.thenByDescending { it.score },
            ),
            slipped = scored.drop(job.typed.size).sortedByDescending { it.score },
            margin = when {
                byText != null -> SlipMargin.WITH_TEXT
                byReading != null -> SlipMargin.WITH_READING
                else -> SlipMargin.TABLES
            },
        )
    }

    private fun String.length(): Int = codePointCount(0, length)

    private companion object {
        const val LONGEST = 32

        /**
         * Sentences with slips that are asked about. Each has a reading of its own, so they cost
         * the most, but with 2 more of the wrong keys stay wrong.
         */
        const val SLIPS = 4

        const val READING_WEIGHT = 0.5f

        /** One syllable says little by itself, so the text before it counts more. */
        const val READING_WEIGHT_ALONE = 2f

        /** The score is a base 10 logarithm, so 2.3 would count it as much as the tables. */
        const val TEXT_WEIGHT = 2.5f
    }
}
