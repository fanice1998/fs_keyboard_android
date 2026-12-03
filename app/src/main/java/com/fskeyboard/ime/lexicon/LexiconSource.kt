package com.fskeyboard.ime.lexicon

import com.fskeyboard.ime.candidate.BopomofoOrder
import com.fskeyboard.ime.candidate.UnigramRow
import com.fskeyboard.ime.engine.ChiaKeyUnigramScan
import java.io.File
import kotlin.math.ln

/**
 * One unigram table. [load] yields rows in that table's order and does not
 * retain them. A missing file yields an empty sequence.
 *
 * The ChiaKey scan stays read-only. Callers run [load] off the key thread.
 */
internal fun interface LexiconSource {
    fun load(): Sequence<UnigramRow>
}

/**
 * One source and the multiplier applied to its linear probability.
 *
 * Unigram scores are log scores, higher is better. The merged score is
 * `probability + ln(weight)`. [weight] must be finite and greater than 0.
 * A weight of exactly 1 leaves the score unchanged (`ln(1) == 0`).
 */
internal data class LexiconSourceSpec(
    val source: LexiconSource,
    val weight: Double = 1.0,
)

/**
 * The sources the index can merge. There is no preference key.
 * [bundled] is what [buildChiaKeyIndex] uses unless a caller passes another list.
 * That list is one source of weight 1: `ChiaKeySource.db` unigrams, then
 * `user_unigrams` when [ChiaKeyUnigramScan.userUnigramFile] exists.
 *
 * [userDb], [assetBin], and [externalTsv] are extra sources. Adding [userDb]
 * on top of [bundled] reads `user_unigrams` twice; use [table] for the asset
 * database when the user database should be its own weighted source.
 */
internal object LexiconSources {
    fun bundled(root: File, syllables: IntRange): List<LexiconSourceSpec> {
        return listOf(LexiconSourceSpec(ChiaKeyScanSource(root, syllables), weight = 1.0))
    }

    /** Asset or user sqlite table, `unigrams` or `user_unigrams`, one syllable shard. */
    fun table(file: File, table: String, syllables: IntRange, weight: Double): LexiconSourceSpec {
        return LexiconSourceSpec(ChiaKeyTableSource(file, table, syllables), weight)
    }

    fun userDb(file: File, syllables: IntRange, weight: Double): LexiconSourceSpec {
        return table(file, "user_unigrams", syllables, weight)
    }

    /** `assets/lexicon/lexicon.bin` once it is a file. Mapped, not copied. */
    fun assetBin(file: File, syllables: IntRange, weight: Double): LexiconSourceSpec {
        return LexiconSourceSpec(LexiconBinSource(file, syllables), weight)
    }

    /**
     * An `fslexicon 1` file. The same columns as [FsLexicon]:
     * `reading`, `text`, `weight`, `source`, separated by tabs.
     * `reading` is bopomofo, syllables joined or split by a space.
     * `weight` is the unigram log score. `source` is `builtin` or `user`.
     */
    fun externalTsv(file: File, weight: Double): LexiconSourceSpec {
        return LexiconSourceSpec(TsvLexiconSource(file), weight)
    }
}

/**
 * Streams [sources] into one row sequence.
 *
 * A single source whose weight is exactly 1 is that source's [LexiconSource.load]
 * sequence: no extra list and no reordering. That is the default ChiaKey scan,
 * so [com.fskeyboard.ime.candidate.PartialLexicon.Builder] still sees the rows
 * the scan emitted.
 *
 * Every other configuration walks the sources in list order. Rows are keyed by
 * text and qstring, the same key the builder uses. The first occurrence keeps
 * its place. A later row replaces the score only when its weighted score is
 * strictly higher. Each source is streamed; the deduped rows are the list kept
 * for that merge. Empty text and a non-finite score are dropped here. The
 * single-source weight-1 path does not drop them, because the builder already does.
 */
internal object LexiconMerge {
    fun rows(sources: List<LexiconSourceSpec>): Sequence<UnigramRow> {
        for (spec in sources) {
            require(spec.weight.isFinite() && spec.weight > 0.0) {
                "lexicon weight must be finite and positive"
            }
        }
        if (sources.size == 1 && sources[0].weight == 1.0) {
            return sources[0].source.load()
        }
        return sequence {
            val order = ArrayList<UnigramRow>()
            val index = HashMap<String, Int>()
            for (spec in sources) {
                val shift = ln(spec.weight)
                for (row in spec.source.load()) {
                    if (row.text.isEmpty() || !row.probability.isFinite()) continue
                    val weighted = row.probability + shift
                    if (!weighted.isFinite()) continue
                    val kept = if (shift == 0.0) row else row.copy(probability = weighted)
                    val key = kept.text + "\u0000" + kept.qstring
                    val existing = index[key]
                    if (existing == null) {
                        index[key] = order.size
                        order += kept
                    } else if (weighted > order[existing].probability) {
                        order[existing] = order[existing].copy(probability = weighted)
                    }
                }
            }
            yieldAll(order)
        }
    }
}

/** The default scan: asset unigrams, then the user database when it is present. */
internal class ChiaKeyScanSource(
    private val root: File,
    private val syllables: IntRange,
) : LexiconSource {
    override fun load(): Sequence<UnigramRow> = ChiaKeyUnigramScan.rows(root, syllables)
}

/** One sqlite table, sharded by [syllables] in the SQL length clause. */
internal class ChiaKeyTableSource(
    private val file: File,
    private val table: String,
    private val syllables: IntRange,
) : LexiconSource {
    override fun load(): Sequence<UnigramRow> = ChiaKeyUnigramScan.tableRows(file, table, syllables)
}

/**
 * External `fslexicon 1` file, one line at a time.
 * A bad line, a wrong version, or a reading that is not bopomofo is skipped.
 * A broken file yields nothing so the other sources still merge.
 */
internal class TsvLexiconSource(private val file: File) : LexiconSource {
    override fun load(): Sequence<UnigramRow> = sequence {
        try {
            for (row in FsLexicon.stream(file)) {
                val syllables = BopomofoOrder.syllables(row.reading) ?: continue
                val qstring = BopomofoOrder.qstring(syllables) ?: continue
                yield(UnigramRow(qstring, row.text, row.weight))
            }
        } catch (_: Exception) {
            // A broken file contributes no rows. The other sources still merge.
        }
    }
}
