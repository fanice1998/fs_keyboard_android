package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.selection.DecodeQuery
import com.fskeyboard.ime.selection.Decoded
import com.fskeyboard.ime.selection.Decoder
import com.fskeyboard.ime.selection.withoutOpenReading

/**
 * The 飛雪 word engine behind the keyboard's [Decoder]. The word tables answer at once. The models then
 * order the first sentences again, in time or in a second answer.
 *
 * Until [open] gives it the tables it is not [ready], and until [rankWith] it answers from them alone.
 * Everything here runs on the editor's thread; each [ModelRunner] behind [SentenceRanking] has one of its own.
 */
internal class FeixueDecoder : Decoder {
    private var engine: SentenceEngine? = null
    private var ranking: SentenceRanking? = null
    private var closed = false

    override val ready: Boolean get() = engine != null

    fun open(engine: SentenceEngine) {
        if (!closed) this.engine = engine
    }

    /** From here on [ranking] belongs to the decoder, which closes it. */
    fun rankWith(ranking: SentenceRanking) {
        this.ranking?.close()
        this.ranking = ranking
        if (closed) close()
    }

    /** Asks [judge] too, once [rankWith] is done. It belongs to the decoder from here on. */
    fun rankAlsoWith(judge: TextJudge) {
        ranking?.askAlso(judge) ?: judge.runner.close()
    }

    override fun decode(query: DecodeQuery, better: (Decoded) -> Unit): Decoded {
        // First of all, so an older model run does not take time from this key.
        cancel()
        val engine = engine ?: return Decoded(emptyList())
        val context = withoutOpenReading(query.context, query.reading.map { it.marked })
        // With a pick of the user's own there is nothing for a neighbouring key or a model to correct.
        val picked = query.learned != null
        val proposal = engine.propose(engine.reading(query.reading, if (picked) null else query.neighbours), context)

        fun answer(order: SentenceRanking.Ranking): Decoded {
            val row = CandidateRow.of(proposal, order.sentences, query.learned)
            return Decoded(row, row.firstOrNull()?.let { engine.completion(proposal, it.text) }, order.note)
        }

        val ranking = ranking
        if (picked || ranking == null) return answer(SentenceRanking.Ranking(RankedSentences(proposal), "tables"))

        var first: Decoded? = null
        // A 聲母 alone is mostly followed by the next one at once, so the models wait for a pause.
        val delay = if (proposal.reading.abbreviated) PAUSE_MS else 0
        val order = ranking.rank(proposal, context, query.deadlineNs, delay) { final ->
            val second = try {
                answer(final)
            } catch (_: OutOfMemoryError) {
                // Nobody is above this call to catch it. The first answer stays.
                null
            }
            if (second != null && !same(second, first)) better(second)
        }
        return answer(order).also { first = it }
    }

    private fun same(a: Decoded, b: Decoded?): Boolean = a.sentences == b?.sentences && a.completion == b.completion

    override fun words(reading: List<SyllableReading>, context: String): List<String> {
        val engine = engine ?: return emptyList()
        return engine.words(engine.reading(reading), context)
    }

    override fun readingsOf(word: String): List<String> = engine?.readingsOf(word).orEmpty()

    override fun isSyllable(syllable: SyllableReading): Boolean = engine?.isSyllable(syllable) == true

    override fun cancel() {
        ranking?.cancel()
    }

    override fun close() {
        closed = true
        ranking?.close()
        ranking = null
        engine = null
    }

    private companion object {
        const val PAUSE_MS = 150L
    }
}
