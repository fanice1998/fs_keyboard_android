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
     * the one still running, and [better] is not called when it would repeat the first answer, scores included.
     */
    fun decode(query: DecodeQuery, better: (Decoded) -> Unit): Decoded

    /** The words that have exactly these syllables, most likely first after [context]. */
    fun words(reading: List<SyllableReading>, context: String): List<String>

    /**
     * How likely each glyph is to be typed after [reading], which may be empty, behind [context]. The chances add
     * up to 1. Null when the words cannot tell. [context] must not end in the reading.
     */
    fun nextGlyphs(reading: List<SyllableReading>, context: String): Map<Char, Float>?

    /** The readings of [word], tone marks included. Empty when the lexicon does not have it. */
    fun readingsOf(word: String): List<String>

    /** Whether the lexicon has a word that is this one syllable. */
    fun isSyllable(syllable: SyllableReading): Boolean

    /** Reads glides beside this decoder, on a thread of the caller's. Null when it has no words to do it with. */
    fun glideWords(): GlideWords? = null

    /**
     * The words to offer after [context] once nothing is being typed, best first: [tables] in another order, maybe
     * with other words. [answer] comes later on the editor's thread, or never when [cancel] or another ask comes
     * first. A decoder that cannot do better never answers, and [tables] stay.
     */
    fun nextWords(context: String, tables: List<String>, answer: (List<String>) -> Unit) {}

    /** The reading changed or is gone, so a [decode] or [nextWords] still running is stale. */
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
    /** What the same keys could mean when some of them were slips. Null looks up the typed reading only. */
    val slips: KeyReadings? = null,
    /**
     * What the glides in the reading can stand for, or null when it was all typed. The syllables of a glide in
     * [reading] are only the first guess, so the others count as much as their cost says. A syllable that no span
     * covers was typed.
     */
    val glide: KeyReadings? = null,
    val deadlineNs: Long = Long.MAX_VALUE,
)

/** One answer. [sentences] cover every syllable, best first. */
internal class Decoded(
    val sentences: List<DecodedWord>,
    /** How the order was decided, for the latency log. */
    val note: String = "skip",
)

/**
 * [reading] is what [text] is learned under. It differs from the typed one after a neighbour key.
 * [score] is how good the decoder thinks it is, in ln, to compare with the others of the same answer. Null when
 * something else decided its place, as a pick of the user's own does.
 */
internal data class DecodedWord(val text: String, val reading: String, val score: Float? = null)

/**
 * Other syllables the pressed keys can stand for. The keys are numbered from 0 through the whole reading,
 * tone keys included. [ends] says after which key each typed syllable ends, so its last value is the number of keys.
 * [habits] are the slips this user makes again and again.
 */
internal class KeyReadings(val ends: IntArray, val spans: List<KeySpan>, val habits: Set<KeySwap> = emptySet())

/** The key [typed] in place of its neighbour [meant]. */
internal data class KeySwap(val meant: Char, val typed: Char)

/** What the keys from [from] until [until] can stand for together as one syllable. */
internal data class KeySpan(val from: Int, val until: Int, val syllables: List<SyllableAlt>)

/** One syllable some keys can stand for, and how unlikely the slips are that it takes: ln, below 0. */
internal data class SyllableAlt(val syllable: SyllableReading, val log: Double)

/** Finds the words of a glide while the finger still moves. One instance belongs to one thread, which need not be the editor's. */
internal interface GlideWords {
    /**
     * Sentences for the syllables [front], which are open and stay as they are, and a glide behind them, best first.
     * The spans of [glide] count their places from its start.
     */
    fun read(front: List<SyllableReading>, glide: KeyReadings, context: String): List<GlideSentence>
}

/** [text] is the whole sentence, [syllables] what the glide alone was read as. */
internal class GlideSentence(val text: String, val syllables: List<SyllableReading>)

/**
 * Drops the open bopomofo from the end of the editor text. The cursor sits inside
 * that underline, so the text before it includes the reading. Chosen Hanzi in front
 * of the reading stays. The editor can still be one key behind the syllable just typed.
 */
internal fun withoutOpenReading(context: String, syllables: List<SyllableReading>): String {
    if (context.isEmpty() || syllables.isEmpty()) return context
    val reading = syllables.joinToString("") { it.shown }
    val limit = minOf(reading.length, context.length)
    for (cut in limit downTo 1) {
        if (context.regionMatches(context.length - cut, reading, 0, cut)) return context.dropLast(cut)
    }
    return context
}
