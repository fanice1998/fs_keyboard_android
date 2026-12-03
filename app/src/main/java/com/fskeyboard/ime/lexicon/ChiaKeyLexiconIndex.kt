package com.fskeyboard.ime.lexicon

import com.fskeyboard.ime.candidate.PartialLexicon
import com.fskeyboard.ime.engine.ChiaKeyIndexPlan
import java.io.File

/** One syllable-length shard: the scan that filled the builder, then [PartialLexicon.Builder.build]. */
internal class ChiaKeyIndexSlice(
    val scanNanos: Long,
    val buildNanos: Long,
    val lexicon: PartialLexicon,
)

/**
 * Builds the partial lexicon from [ChiaKeyIndexPlan].
 * Each range is one shard. Its sources are streamed into a new builder.
 * The caller publishes the last slice. With the current plan that slice is
 * the whole `1..4` index.
 *
 * This does not start a thread and does not touch [com.fskeyboard.ime.engine.ChiaKeyRuntime].
 * [com.fskeyboard.ime.FsKeyboardService] and the phase 0 harness call it from the
 * unigram thread, not from the key thread.
 * The default source list is [LexiconSources.bundled]: one source, weight 1.
 */
internal fun buildChiaKeyIndex(
    root: File,
    sourcesFor: (IntRange) -> List<LexiconSourceSpec> = { range ->
        LexiconSources.bundled(root, range)
    },
): List<ChiaKeyIndexSlice> {
    val slices = ArrayList<ChiaKeyIndexSlice>()
    for (syllables in ChiaKeyIndexPlan.ranges()) {
        val builder = PartialLexicon.Builder()
        val scanStart = System.nanoTime()
        for (row in LexiconMerge.rows(sourcesFor(syllables))) {
            builder.add(row)
        }
        val scanNanos = System.nanoTime() - scanStart
        val buildStart = System.nanoTime()
        val lexicon = builder.build()
        val buildNanos = System.nanoTime() - buildStart
        slices += ChiaKeyIndexSlice(scanNanos, buildNanos, lexicon)
    }
    return slices
}
