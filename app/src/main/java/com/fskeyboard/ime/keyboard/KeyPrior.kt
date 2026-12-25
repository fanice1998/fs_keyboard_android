package com.fskeyboard.ime.keyboard

/**
 * Layer 2 of mistyped-key repair: how likely each zhuyin key is to be pressed next, given the
 * syllable still open. [TouchModel] multiplies it into the touch score, so a touch on the border
 * of two keys goes to the one that can continue the syllable. The keys are not redrawn.
 *
 * Over [open] (the last syllable of the chain, no tone yet; empty when there is none):
 * - a key that continues it into a legal syllable weighs the frequency of every legal syllable
 *   that continues that way;
 * - when [open] is itself a legal syllable, the keys that start the next syllable weigh the
 *   open syllable's frequency split by how common each start is, and a tone key weighs that
 *   tone's frequency, because a sentence is typed one syllable after another;
 * - every other key is [IMPOSSIBLE], for example ㄩ after ㄅ, or ㄧ after ㄍ.
 * With nothing open, a key weighs how often a syllable starts with it, and tone keys are [IMPOSSIBLE].
 *
 * Weights are scaled so the heaviest key is 1. A key that is possible never goes below
 * [RARE], so it always ranks above an impossible one.
 */
internal class KeyPrior(private val table: SyllableTable) {
    private val syllables: List<Pair<String, Double>> =
        table.tonelessSyllables.map { it to table.frequency(it, ZhuyinTone.NONE) }
    private val startMass: Map<Char, Double>
    private val startTotal: Double
    private val cache = HashMap<String, Map<String, Float>>()

    init {
        val starts = HashMap<Char, Double>()
        for ((body, frequency) in syllables) {
            val head = body.firstOrNull() ?: continue
            starts[head] = (starts[head] ?: 0.0) + frequency
        }
        startMass = starts
        startTotal = starts.values.sum()
    }

    /** Weight of every key, by its label, for the syllable [open]. The result is cached per [open]. */
    fun weights(open: String): Map<String, Float> {
        return cache.getOrPut(open) { compute(open) }
    }

    /**
     * The same for the next key after some words. [words] is how likely each glyph comes next going by them, adding
     * up to 1. They get [WORDS_SHARE] of the say, so a word nobody knows still can be typed.
     */
    fun weights(open: String, words: Map<Char, Float>): Map<String, Float> {
        val syllable = weights(open)
        val total = syllable.values.sum()
        val mixed = syllable.mapValues { (label, weight) ->
            WORDS_SHARE * (words[label[0]] ?: 0f) + (1 - WORDS_SHARE) * weight / total
        }
        val heaviest = mixed.values.max()
        return mixed.mapValues { (_, weight) -> (weight / heaviest).coerceAtLeast(UNLIKELY) }
    }

    private fun compute(open: String): Map<String, Float> {
        val mass = HashMap<Char, Double>()
        if (open.isEmpty()) {
            mass.putAll(startMass)
        } else {
            for ((body, frequency) in syllables) {
                if (body.length > open.length && body.startsWith(open)) {
                    val next = body[open.length]
                    mass[next] = (mass[next] ?: 0.0) + frequency
                }
            }
            val legal = table.frequency(open, ZhuyinTone.NONE)
            if (legal > 0.0 && startTotal > 0.0) {
                for ((head, share) in startMass) mass[head] = (mass[head] ?: 0.0) + legal * share / startTotal
                for (tone in TONES) {
                    val frequency = table.frequency(open, tone)
                    if (frequency > 0.0) mass[tone.mark[0]] = frequency
                }
            }
        }
        val heaviest = mass.values.maxOrNull() ?: 0.0
        val out = HashMap<String, Float>(KEYS.length * 2)
        for (glyph in KEYS) {
            val own = mass[glyph] ?: 0.0
            out[glyph.toString()] = if (own > 0.0 && heaviest > 0.0) {
                (own / heaviest).toFloat().coerceAtLeast(RARE)
            } else {
                IMPOSSIBLE
            }
        }
        return out
    }

    companion object {
        /** Weight of a key that cannot follow the open syllable. */
        const val IMPOSSIBLE = 0.01f

        /** Lowest weight of a key that can follow it. */
        const val RARE = 0.05f

        /** Lowest weight when the words have a say. */
        const val UNLIKELY = 0.003f

        private const val WORDS_SHARE = 0.7f

        private const val KEYS = "ㄅㄆㄇㄈㄉㄊㄋㄌㄍㄎㄏㄐㄑㄒㄓㄔㄕㄖㄗㄘㄙㄧㄨㄩㄚㄛㄜㄝㄞㄟㄠㄡㄢㄣㄤㄥㄦˊˇˋ˙"
        private val TONES = listOf(ZhuyinTone.SECOND, ZhuyinTone.THIRD, ZhuyinTone.FOURTH, ZhuyinTone.NEUTRAL)
    }
}
