package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.selection.DecodeQuery
import com.fskeyboard.ime.selection.Decoded
import com.fskeyboard.ime.selection.Decoder
import com.fskeyboard.ime.selection.withoutOpenReading

/**
 * The 飛雪 word engine behind the keyboard's [Decoder]. It answers from the word tables at once.
 * Until [open] gives it those tables it is not [ready].
 */
internal class FeixueDecoder : Decoder {
    private var engine: SentenceEngine? = null

    override val ready: Boolean get() = engine != null

    fun open(engine: SentenceEngine) {
        this.engine = engine
    }

    override fun decode(query: DecodeQuery, better: (Decoded) -> Unit): Decoded {
        val engine = engine ?: return Decoded(emptyList())
        // With a pick of the user's own there is nothing for a neighbouring key to correct.
        val reading = engine.reading(query.reading, if (query.learned == null) query.neighbours else null)
        val proposal = engine.propose(reading, withoutOpenReading(query.context, query.reading.map { it.marked }))
        val row = CandidateRow.of(proposal, learned = query.learned)
        return Decoded(row, row.firstOrNull()?.let { engine.completion(proposal, it.text) })
    }

    override fun words(reading: List<SyllableReading>, context: String): List<String> {
        val engine = engine ?: return emptyList()
        return engine.words(engine.reading(reading), context)
    }

    override fun readingsOf(word: String): List<String> = engine?.readingsOf(word).orEmpty()

    override fun isSyllable(syllable: SyllableReading): Boolean = engine?.isSyllable(syllable) == true

    /** Every answer is whole when it is given, so nothing is left running. */
    override fun cancel() = Unit

    override fun close() {
        engine = null
    }
}
