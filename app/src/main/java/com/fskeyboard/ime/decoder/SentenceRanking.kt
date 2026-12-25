package com.fskeyboard.ime.decoder

/** 會意 with its characters. It runs on a thread of its own at low priority, because no key waits for it. */
internal class TextJudge(private val vocabulary: TextVocabulary, val runner: ModelRunner<List<TextInput>>) {
    /**
     * Null for one syllable, where a character more or less says nothing. Sentences with slips are
     * apart, so the order of the typed ones is the same with and without them.
     */
    fun input(job: Reranker.Job, context: String): List<TextInput>? {
        if (job.syllables < 2) return null
        val alike = listOf(job.typed) + job.slipped.groupBy { it.text.codePointCount(0, it.text.length) }.values
        return alike.filter { it.isNotEmpty() }.map { some -> vocabulary.input(context, some.map { it.text }) }
    }

    companion object {
        /** What Android calls background, as a Java priority. */
        const val PRIORITY = 4
    }
}

/**
 * Asks the models about a [Proposal] one after the other: first the reranker, which a key may wait for, then
 * [text], which it never waits for and which takes over the reranker's scores.
 *
 * So the first answer has the tables' or the reranker's order and there is at most one more, when every
 * model that is there has answered. All methods are for the editor's thread.
 */
internal class SentenceRanking(private val reranker: Reranker, private val reading: ModelRunner<List<RerankInput>>) {
    private var text: TextJudge? = null

    /** An order to show. [note] says who made it. */
    class Ranking(val sentences: RankedSentences, val note: String)

    /** From here on [judge] belongs to this and is closed with it. */
    fun askAlso(judge: TextJudge) {
        text?.runner?.close()
        text = judge
    }

    /**
     * The best order there is by [deadlineNs]; with [Long.MAX_VALUE] the final one. Otherwise [later] gets
     * the final one, unless something newer was asked. The reranker starts after [delayMs].
     */
    fun rank(proposal: Proposal, context: String, deadlineNs: Long, delayMs: Long, later: (Ranking) -> Unit): Ranking {
        cancel()
        val byTables = Ranking(RankedSentences(proposal), "tables")
        val job = reranker.job(proposal, context) ?: return byTables
        val whole = deadlineNs == Long.MAX_VALUE
        val judge = text?.takeIf { whole || it.runner.isOpen }
        val question = judge?.input(job, context)

        fun final(byReading: ModelRunner.Answer, byText: ModelRunner.Answer?) =
            Ranking(reranker.ranked(job, byReading.scores, byText?.scores), if (byText?.scores != null) "text" else "model")

        /** The last step, now that the reranker is through. Null when it is still going on. */
        fun askText(byReading: ModelRunner.Answer): Ranking? {
            if (judge == null || question == null) return final(byReading, null)
            val answer = judge.runner.score(question, if (whole) Long.MAX_VALUE else null) { later(final(byReading, it)) }
            return answer?.let { final(byReading, it) }
        }

        val first = if (job.input == null) {
            ModelRunner.Answer(null)
        } else {
            reading.score(job.input, deadlineNs, if (whole) 0 else delayMs) { late -> askText(late)?.let(later) }
        }
        if (first == null) return Ranking(byTables.sentences, "waiting")
        return askText(first) ?: final(first, null)
    }

    /** Stops whatever still runs. Its answer does not arrive any more. */
    fun cancel() {
        reading.cancel()
        text?.runner?.cancel()
    }

    fun close() {
        reading.close()
        text?.runner?.close()
    }
}
