package com.fskeyboard.ime.selection

import com.fskeyboard.ime.candidate.PartialLexicon
import com.fskeyboard.ime.candidate.SyllableReading

/** Answers with the sentences the test wrote for a reading, and remembers what it was asked. */
internal class ScriptedDecoder(private val sentences: (String) -> List<String>) : Decoder {
    val queries = ArrayList<DecodeQuery>()
    var cancels = 0
    private var better: (Decoded) -> Unit = {}

    /** The readings asked for, tone marks included. */
    val asked: List<String> get() = queries.map { it.reading.marked() }

    override val ready = true

    override fun decode(query: DecodeQuery, better: (Decoded) -> Unit): Decoded {
        queries += query
        this.better = better
        val typed = query.reading.marked()
        return Decoded(sentences(typed).map { DecodedWord(it, typed) })
    }

    /** A slower look at the reading asked last came to another order. */
    fun improve(vararg order: String) = better(Decoded(order.map { DecodedWord(it, asked.last()) }))

    override fun words(reading: List<SyllableReading>, context: String) = sentences(reading.marked())
    override fun nextGlyphs(reading: List<SyllableReading>, context: String): Map<Char, Float>? = null
    override fun readingsOf(word: String) = emptyList<String>()
    override fun isSyllable(syllable: SyllableReading) = false
    override fun cancel() {
        cancels += 1
    }
    override fun close() = Unit
}

/** Holds the delayed job until the test says the time has passed. */
internal class ManualTimer {
    var queued: Runnable? = null
        private set
    val later = DelayedJob(
        postDelayed = { job, _ -> queued = job },
        removeCallbacks = { job -> if (queued === job) queued = null },
    )

    fun fire() {
        val job = queued ?: return
        queued = null
        job.run()
    }
}

/** A small word list, enough to type a sentence with. */
internal class WordListDecoder(private val words: PartialLexicon) : Decoder {
    override val ready = true

    override fun decode(query: DecodeQuery, better: (Decoded) -> Unit): Decoded {
        val typed = query.reading.marked()
        val found = exact(query.reading)
        val learned = query.learned
        return Decoded((listOfNotNull(learned) + found.filter { it != learned }).map { DecodedWord(it, typed) })
    }

    override fun words(reading: List<SyllableReading>, context: String) = exact(reading)
    override fun nextGlyphs(reading: List<SyllableReading>, context: String): Map<Char, Float>? = null
    override fun readingsOf(word: String) = emptyList<String>()
    override fun isSyllable(syllable: SyllableReading) = false
    override fun cancel() = Unit
    override fun close() = Unit

    private fun exact(reading: List<SyllableReading>): List<String> =
        words.candidates(reading).filter { it.span == reading.size }.map { it.text }
}

private fun List<SyllableReading>.marked() = joinToString("") { it.marked }
