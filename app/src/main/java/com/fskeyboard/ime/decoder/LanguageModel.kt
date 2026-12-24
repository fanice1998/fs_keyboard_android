package com.fskeyboard.ime.decoder

import kotlin.math.ln

/**
 * How likely a word is after the one before it: mostly how often the two were seen together, and a
 * little how common the word is, so that a pair nobody saw is still possible.
 */
internal object LanguageModel {
    /** Swept on 804 public sentences. */
    private const val PAIR_SHARE = 0.9f

    fun pair(pairChance: Float, chance: Float): Float = ln(PAIR_SHARE * pairChance + (1 - PAIR_SHARE) * chance)

    fun unseenPair(chance: Float): Float = ln((1 - PAIR_SHARE) * chance)
}
