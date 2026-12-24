package com.fskeyboard.ime.lingxi

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.selection.Completion
import com.fskeyboard.ime.selection.DecodeQuery
import com.fskeyboard.ime.selection.Decoded
import com.fskeyboard.ime.selection.DecodedWord
import com.fskeyboard.ime.selection.Decoder

/**
 * The engine in [slot] as a [Decoder]. The slot is empty until the pack has loaded.
 * [post] runs a block on the thread that owns the editor; null keeps the model on the key path only.
 */
internal class LingxiDecoder(
    private val slot: LingxiSlot,
    post: ((Runnable) -> Unit)? = null,
) : Decoder {
    private val rerank: LingxiDeferredRerank? = post?.let { LingxiDeferredRerank(it) }

    override val ready: Boolean get() = slot.engine != null

    override fun decode(query: DecodeQuery, better: (Decoded) -> Unit): Decoded {
        rerank?.bump()
        val engine = slot.engine ?: return Decoded(emptyList(), note = "miss")
        val syllables = query.reading.map { it.marked }
        val first = engine.select(
            syllables,
            query.context,
            query.learned,
            query.deadlineNs,
            openTone = openTones(query.reading),
            alternatives = query.neighbours,
        )
        val typed = syllables.joinToString("")
        val job = first.deferred
        if (job != null && first.candidates.isNotEmpty()) {
            rerank?.submit(engine, job) { late ->
                if (late.candidates != first.candidates || late.completion != first.completion) {
                    better(late.decoded(typed))
                }
            }
        }
        return first.decoded(typed)
    }

    override fun words(reading: List<SyllableReading>, context: String): List<String> {
        val engine = slot.engine ?: return emptyList()
        return engine.rankedHits(reading.map { it.marked }, openTones(reading), context).map { it.surface }
    }

    override fun readingsOf(word: String): List<String> = slot.engine?.readingsOf(word).orEmpty()

    override fun isSyllable(syllable: SyllableReading): Boolean {
        val engine = slot.engine ?: return false
        return engine.exactHits(listOf(syllable.marked), openTones(listOf(syllable)), includeSupplements = false)
            .any { it.extra == 0 }
    }

    override fun cancel() {
        rerank?.bump()
    }

    override fun close() {
        rerank?.close()
    }

    private fun openTones(reading: List<SyllableReading>) = BooleanArray(reading.size) { !reading[it].tone.chosen }

    private fun LingxiResult.decoded(typed: String) = Decoded(
        sentences = candidates.map { DecodedWord(it, altReadings[it] ?: typed) },
        completion = completion?.let { Completion(it.surface, it.tail, it.reading) },
        note = reorder,
    )
}
