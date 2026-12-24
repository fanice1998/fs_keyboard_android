package com.fskeyboard.ime.selection

import com.fskeyboard.ime.candidate.PartialLexicon
import com.fskeyboard.ime.candidate.SyllableReading

/** Answers with the sentences the test wrote for a reading, and remembers what it was asked. */
internal class ScriptedDecoder(private val sentences: (String) -> List<String>) : Decoder {
    val queries = ArrayList<DecodeQuery>()
    var cancels = 0

    /** The readings asked for, tone marks included. */
    val asked: List<String> get() = queries.map { it.reading.marked() }

    override val ready = true

    override fun decode(query: DecodeQuery, better: (Decoded) -> Unit): Decoded {
        queries += query
        val typed = query.reading.marked()
        return Decoded(sentences(typed).map { DecodedWord(it, typed) })
    }

    override fun words(reading: List<SyllableReading>, context: String) = sentences(reading.marked())
    override fun readingsOf(word: String) = emptyList<String>()
    override fun isSyllable(syllable: SyllableReading) = false
    override fun cancel() {
        cancels += 1
    }
    override fun close() = Unit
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
    override fun readingsOf(word: String) = emptyList<String>()
    override fun isSyllable(syllable: SyllableReading) = false
    override fun cancel() = Unit
    override fun close() = Unit

    private fun exact(reading: List<SyllableReading>): List<String> =
        words.candidates(reading).filter { it.span == reading.size }.map { it.text }
}

private fun List<SyllableReading>.marked() = joinToString("") { it.marked }
