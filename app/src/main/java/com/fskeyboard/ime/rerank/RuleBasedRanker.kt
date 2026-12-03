package com.fskeyboard.ime.rerank

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.CandidatePreference
import com.fskeyboard.ime.candidate.LengthBand

/**
 * The order shown before a model score, and the order kept when the model is
 * missing or too slow.
 *
 * Default is the phase 2 pass: [CandidatePreference.apply], then [LengthBand].
 * Candidate objects are not copied, so [Candidate.engineIndex] stays the value
 * [com.fskeyboard.ime.engine.ZhuyinEngine.select] expects (frame rows `0..n-1`,
 * synthetic rows negative).
 *
 * [bigram] is off. Turning it on moves a candidate ahead of the others in its
 * length band when [followers] of [previous] contains its text. That changes
 * the row relative to phase 2, so the keyboard does not pass `bigram = true`.
 * [previous] and [followers] are not read while [bigram] is false, so the key
 * thread does not look at the editor or the bigram table for this pass.
 */
internal class RuleBasedRanker(
    private val preference: CandidatePreference,
    private val bigram: Boolean = false,
    private val previous: () -> String = { "" },
    private val followers: (String) -> Set<String> = { emptySet() },
) {
    fun order(candidates: List<Candidate>, syllables: Int): List<Candidate> {
        val phase2 = LengthBand.order(preference.apply(candidates), syllables, preference::isCreated)
        if (!bigram) return phase2
        val next = followers(previous())
        if (next.isEmpty()) return phase2
        return promote(phase2, syllables, next)
    }

    private fun promote(items: List<Candidate>, syllables: Int, next: Set<String>): List<Candidate> {
        if (items.size < 2) return items
        if (syllables <= 1) return promoteBand(items, next)
        val sentence = ArrayList<Candidate>()
        val word = ArrayList<Candidate>()
        val character = ArrayList<Candidate>()
        for (item in items) {
            when {
                item.span >= syllables -> sentence += item
                item.span > 1 -> word += item
                else -> character += item
            }
        }
        return promoteBand(sentence, next) + promoteBand(word, next) + promoteBand(character, next)
    }

    /** Hits keep their relative order, then the rest. A band with no hit is unchanged. */
    private fun promoteBand(items: List<Candidate>, next: Set<String>): List<Candidate> {
        if (items.size < 2) return items
        val hit = ArrayList<Candidate>()
        val miss = ArrayList<Candidate>()
        for (item in items) {
            if (item.text in next) hit += item else miss += item
        }
        if (hit.isEmpty() || miss.isEmpty()) return items
        return hit + miss
    }
}
