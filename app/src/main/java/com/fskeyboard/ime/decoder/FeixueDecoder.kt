package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.selection.DecodeQuery
import com.fskeyboard.ime.selection.Decoded
import com.fskeyboard.ime.selection.Decoder
import com.fskeyboard.ime.selection.withoutOpenReading

/**
 * The 飛雪 word engine behind the keyboard's [Decoder]. The word tables answer at once. The model then
 * orders the first sentences again, in time or in a second answer.
 *
 * Until [open] gives it the tables it is not [ready], and until [rerankWith] it answers from them alone.
 * Everything here runs on the editor's thread; [ModelRunner] has the only other one.
 */
internal class FeixueDecoder : Decoder {
    private var engine: SentenceEngine? = null
    private var reranker: Reranker? = null
    private var runner: ModelRunner? = null
    private var closed = false

    override val ready: Boolean get() = engine != null

    fun open(engine: SentenceEngine) {
        if (!closed) this.engine = engine
    }

    /** From here on [runner] belongs to the decoder, which closes it. */
    fun rerankWith(reranker: Reranker, runner: ModelRunner) {
        this.runner?.close()
        this.runner = runner
        this.reranker = reranker
        if (closed) close()
    }

    override fun decode(query: DecodeQuery, better: (Decoded) -> Unit): Decoded {
        cancel()
        val engine = engine ?: return Decoded(emptyList())
        val context = withoutOpenReading(query.context, query.reading.map { it.marked })
        // With a pick of the user's own there is nothing for a neighbouring key or the model to correct.
        val picked = query.learned != null
        val proposal = engine.propose(engine.reading(query.reading, if (picked) null else query.neighbours), context)

        fun answer(ranked: RankedSentences, note: String): Decoded {
            val row = CandidateRow.of(proposal, ranked, query.learned)
            return Decoded(row, row.firstOrNull()?.let { engine.completion(proposal, it.text) }, note)
        }

        val byTables = RankedSentences(proposal)
        val reranker = reranker
        val job = if (picked) null else reranker?.job(proposal, context)
        if (reranker == null || job == null) return answer(byTables, NOTE_TABLES)

        var first: Decoded? = null
        // A 聲母 alone is mostly followed by the next one at once, so the model waits for a pause.
        val delay = if (proposal.reading.abbreviated && query.deadlineNs != Long.MAX_VALUE) PAUSE_MS else 0
        val scores = runner?.score(job.input, query.deadlineNs, delay) { late ->
            val second = try {
                answer(reranker.ranked(job, late), NOTE_LATE)
            } catch (_: OutOfMemoryError) {
                // Nobody is above this call to catch it. The first answer stays.
                null
            }
            if (second != null && second.sentences != first?.sentences) better(second)
        }
        if (scores != null) return answer(reranker.ranked(job, scores), NOTE_MODEL)
        return answer(byTables, NOTE_WAITING).also { first = it }
    }

    override fun words(reading: List<SyllableReading>, context: String): List<String> {
        val engine = engine ?: return emptyList()
        return engine.words(engine.reading(reading), context)
    }

    override fun readingsOf(word: String): List<String> = engine?.readingsOf(word).orEmpty()

    override fun isSyllable(syllable: SyllableReading): Boolean = engine?.isSyllable(syllable) == true

    override fun cancel() {
        runner?.cancel()
    }

    override fun close() {
        closed = true
        runner?.close()
        runner = null
        reranker = null
        engine = null
    }

    private companion object {
        const val PAUSE_MS = 150L

        // For the latency log.
        const val NOTE_TABLES = "tables"
        const val NOTE_MODEL = "model"
        const val NOTE_WAITING = "waiting"
        const val NOTE_LATE = "late"
    }
}
