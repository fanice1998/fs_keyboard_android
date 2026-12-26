package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.selection.DecodedWord

/**
 * When a sentence with slips counts, against the best typed one in ln score. It leads when it is
 * better by [winsBy], and is offered second unless it is worse by [losesBy]: then it is no better guess
 * than the typed sentences it would push back.
 *
 * What was typed is right far more often, so the more there is that speaks for a sentence, the more it
 * takes. [winsByLone] is for a reading with a 聲母 alone, and [winsByDoubtful] for one that has a slip for sure.
 * Each was swept on sentences typed right and on sentences with slips.
 *
 * [winsByHabit] and [winsByHabitOverWord] are for the slips this user makes often, see [HabitSlip]. Only the model
 * that reads the whole text can tell those apart well enough, so without it they count like any other.
 */
internal enum class SlipMargin(
    private val winsBy: Float,
    private val winsByLone: Float,
    private val winsByDoubtful: Float,
    val losesBy: Float,
    private val winsByHabit: Float = Float.MAX_VALUE,
    private val winsByHabitOverWord: Float = Float.MAX_VALUE,
) {
    TABLES(6f, 8f, 2f, 4f),
    WITH_READING(8f, 8f, 2f, 4f),
    WITH_TEXT(16f, 12f, 0f, 2f, winsByHabit = 4f, winsByHabitOverWord = 10f),
    ;

    fun winsBy(reading: TypedReading, habit: HabitSlip? = null): Float = when (habit) {
        null -> winsBy(reading)
        HabitSlip.MAKES_A_WORD -> minOf(winsBy(reading), winsByHabit)
        HabitSlip.OVER_A_WORD -> minOf(winsBy(reading), winsByHabitOverWord)
    }

    private fun winsBy(reading: TypedReading): Float = when {
        reading.doubtful -> winsByDoubtful
        reading.abbreviated -> winsByLone
        else -> winsBy
    }
}

/**
 * The sentences of a [Proposal] in the order to show, with the scores that gave it. [typed] and [slipped]
 * are told apart as in the proposal.
 */
internal class RankedSentences(val typed: List<Sentence>, val slipped: List<Sentence>, val margin: SlipMargin) {
    /** The order of the word tables alone. */
    constructor(proposal: Proposal) : this(proposal.typed, proposal.slipped, SlipMargin.TABLES)
}

/** Puts what was found for one reading into the order of the candidate row. */
internal object CandidateRow {
    /** So many sentences with slips may lead. */
    private const val SLIPS_IN_FRONT = 2

    /** The row for [proposal] with its sentences as [ranked]. [learned] is the word this user picks here. */
    fun of(
        proposal: Proposal,
        ranked: RankedSentences = RankedSentences(proposal),
        learned: String? = null,
    ): List<DecodedWord> {
        val typed = ranked.typed
        val reading = proposal.reading
        val rows = LinkedHashMap<String, DecodedWord>()
        fun add(text: String, under: String = reading.marked, score: Float? = null) {
            // A pick of the user's own leads whatever the scores say.
            if (text !in rows) rows[text] = DecodedWord(text, under, score.takeIf { learned == null })
        }
        fun add(sentence: Sentence) = add(sentence.text, score = sentence.score)
        fun addSlipped(sentence: Sentence) = add(sentence.text, sentence.syllables.joinToString("") { it.marked }, sentence.score)

        val best = typed.firstOrNull()
        val bestScore = typed.maxOfOrNull { it.score } ?: 0f
        val others = ranked.slipped.filter { slip -> typed.none { it.text == slip.text } }
        if (best == null) {
            others.take(SentenceEngine.SENTENCES).forEach(::addSlipped)
        } else {
            val ahead = others.filter { it.score > bestScore + ranked.margin.winsBy(reading, HabitSlip.of(it, best, reading, proposal.words)) }.take(SLIPS_IN_FRONT)
            ahead.forEach(::addSlipped)
            add(best)
            if (ahead.isEmpty()) others.firstOrNull { it.score > bestScore - ranked.margin.losesBy }?.let(::addSlipped)
            // One with a slip takes the place of the last sentence, not one more.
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
