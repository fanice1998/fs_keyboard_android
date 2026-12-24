package com.fskeyboard.ime.selection

import com.fskeyboard.ime.candidate.SyllableReading

/**
 * Turns typed bopomofo into words. The only thing the keyboard knows about a word engine, so another
 * engine can take its place without the composition, the learned words or the row changing.
 *
 * Every method except the worker inside [decode] runs on the thread that owns the editor.
 */
internal interface Decoder {
    /** False until the lexicon is resident. Nothing else is asked before that. */
    val ready: Boolean

    /**
     * The words for [query]. A decoder that needs longer than [DecodeQuery.deadlineNs] answers with
     * what it has and calls [better] later, on the editor's thread. A new [decode] or [cancel] drops
     * the one still running, and [better] is not called when it would repeat the first answer.
     */
    fun decode(query: DecodeQuery, better: (Decoded) -> Unit): Decoded

    /** The words that have exactly these syllables, most likely first after [context]. */
    fun words(reading: List<SyllableReading>, context: String): List<String>

    /** The readings of [word], tone marks included. Empty when the lexicon does not have it. */
    fun readingsOf(word: String): List<String>

    /** Whether the lexicon has a word that is this one syllable. */
    fun isSyllable(syllable: SyllableReading): Boolean

    /** The reading changed or is gone, so a [decode] still running is stale. */
    fun cancel()

    /** The keyboard is stopping. */
    fun close()
}

internal class DecodeQuery(
    val reading: List<SyllableReading>,
    /** Text before the caret. It may end in the open bopomofo, which sits in the editor too. */
    val context: String,
    /** The word this user picks for this reading here. It leads the answer. */
    val learned: String? = null,
    /** Per syllable, the readings a neighbouring key would give. Null looks up the typed keys only. */
    val neighbours: List<List<SyllableAlt>>? = null,
    val deadlineNs: Long = Long.MAX_VALUE,
)

/** One answer. [sentences] cover every syllable, best first. */
internal class Decoded(
    val sentences: List<DecodedWord>,
    /** A longer word that starts with the first sentence. */
    val completion: Completion? = null,
    /** How the order was decided, for the latency log. */
    val note: String = "skip",
)

/** [reading] is what [text] is learned under. It differs from the typed one after a neighbour key. */
internal data class DecodedWord(val text: String, val reading: String)

/** [tail] is the part of [text] past the typed syllables, [reading] the reading of all of it. */
internal data class Completion(val text: String, val tail: String, val reading: String)

/** A replacement for one typed syllable (tone mark included) and its log confusion score; the typed one scores 0. */
internal class SyllableAlt(val syllable: String, val log: Double)

/**
 * Drops the open bopomofo from the end of the editor text. The cursor sits inside
 * that underline, so the text before it includes the reading. Chosen Hanzi in front
 * of the reading stays. The editor can still be one key behind the syllable just typed.
 */
internal fun withoutOpenReading(context: String, syllables: List<String>): String {
    if (context.isEmpty() || syllables.isEmpty()) return context
    val reading = syllables.joinToString("")
    val limit = minOf(reading.length, context.length)
    for (cut in limit downTo 1) {
        if (context.regionMatches(context.length - cut, reading, 0, cut)) return context.dropLast(cut)
    }
    return context
}
