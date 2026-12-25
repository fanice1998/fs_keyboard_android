package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.selection.DecodeQuery
import com.fskeyboard.ime.selection.Decoded
import com.fskeyboard.ime.selection.Decoder
import com.fskeyboard.ime.selection.GlideWords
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
    private var following: NextWords? = null

    /** Opens the tables once more for the thread that reads glides, because an engine belongs to one thread. */
    private var secondEngine: (() -> SentenceEngine)? = null

    override val ready: Boolean get() = engine != null

    fun open(engine: SentenceEngine, another: (() -> SentenceEngine)? = null) {
        if (closed) return
        this.engine = engine
        secondEngine = another
    }

    override fun glideWords(): GlideWords? = secondEngine?.let(::GlideFinder)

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

    /** Words after a finished text, see [nextWords]. It belongs to the decoder from here on. */
    fun followWith(next: NextWords) {
        following?.close()
        following = next
        if (closed) close()
    }

    override fun nextWords(context: String, tables: List<String>, answer: (List<String>) -> Unit) {
        following?.ask(context, tables, answer)
    }

    override fun decode(query: DecodeQuery, better: (Decoded) -> Unit): Decoded {
        // First of all, so an older model run does not take time from this key.
        cancel()
        val engine = engine ?: return Decoded(emptyList())
        val context = withoutOpenReading(query.context, query.reading)
        // With a pick of the user's own there is nothing for a slip or a model to correct.
        val picked = query.learned != null
        val proposal = engine.propose(engine.reading(query.reading, if (picked) null else query.slips, query.glide), context)

        fun answer(order: SentenceRanking.Ranking) =
            Decoded(CandidateRow.of(proposal, order.sentences, query.learned), order.note)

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
            if (second != null && second.sentences != first?.sentences) better(second)
        }
        return answer(order).also { first = it }
    }

    override fun words(reading: List<SyllableReading>, context: String): List<String> {
        val engine = engine ?: return emptyList()
        return engine.words(engine.reading(reading), context)
    }

    override fun nextGlyphs(reading: List<SyllableReading>, context: String): Map<Char, Float>? =
        engine?.nextGlyphs(reading, context)

    override fun readingsOf(word: String): List<String> = engine?.readingsOf(word).orEmpty()

    override fun isSyllable(syllable: SyllableReading): Boolean = engine?.isSyllable(syllable) == true

    override fun cancel() {
        ranking?.cancel()
        following?.cancel()
    }

    override fun close() {
        closed = true
        ranking?.close()
        following?.close()
        ranking = null
        engine = null
        secondEngine = null
    }

    private companion object {
        const val PAUSE_MS = 150L
    }
}
