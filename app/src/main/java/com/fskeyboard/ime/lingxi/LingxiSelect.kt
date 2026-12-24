package com.fskeyboard.ime.lingxi

import com.fskeyboard.ime.engine.ChiaKeyUnigramScan
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.math.ln

/** How many sentences are handed to the model to reorder. Long readings show fewer on screen. */
internal const val LINGXI_N_BEST = 8

/** Candidate index that is not a ChiaKey row. Accept stores the reading under this index. */
internal const val LINGXI_CANDIDATE = -2

/**
 * Bigram share of the arc score; the rest is unigram. 804 bopomola sentences (飛雪 pack, Dec 16 2026),
 * statistical top-1 with tones / without: 0.7 618/514, 0.8 622/519, 0.9 629/532, 0.95 631/532, 1.0 624/505.
 */
private const val MU = 0.9
private const val MAX_WORD = 8
private const val BEAM = 32
internal const val LINGXI_CONTEXT_RUNES = 64
internal const val LINGXI_KEY_BUDGET_NS = 25_000_000L

/**
 * Weight λ of the log confusion score against the language model score. Raise it to trust the typed keys more.
 * A var only so the opt-in sweep in SelectionBenchmarkTest can try values; nothing else writes it.
 */
@Volatile
internal var altLambda = 1.5

/**
 * A replacement reading leads only when its path beats the typed reading's best row by this much.
 * 6.0 with λ 1.5 is the lowest margin where neither bopomola total drops below its baseline
 * (sweep in SelectionBenchmarkTest, Dec 12 2026). Lower margins rescue more typos but turn
 * correct input such as 超燒 or 咳了 into a nearby reading.
 */
@Volatile
internal var altWin = 6.0

/**
 * When any syllable was typed without a tone, the model replaces the statistical first row only when its
 * fused score wins by this much. The model was trained on toned readings and is unsure with tone 0.
 * 804 bopomola sentences with every tone removed (飛雪 pack, Dec 12 2026): statistical 514, model with
 * margin 0 473, 2 509, 5 527, 8 524. With every second tone removed: statistical 565, margin 5 592.
 * Dec 16 2026, after MU 0.9 and the model weight scaled by [LINGXI_READING_WEIGHT_SCALE], margin 0 is
 * best: without tones 559 (margin 5 537, 8 544), with tones 663.
 * A var only so a benchmark can try values; nothing else writes it.
 */
@Volatile
internal var openToneMargin = 0.0

/** Most replacement rows added to the list, and most replacements kept per syllable. */
internal const val ALT_MAX_ROWS = 2
internal const val ALT_PER_SYLLABLE = 6

/**
 * A replacement whose log confusion score is at or below this is not tried.
 *
 * Measured Dec 16 2026 (full lexicon + model, JVM; 225 typo sentences with tone):
 * 3 per syllable / -2.0 rescued 83 (111 ms avg, 266 p95); 6 / -2.0 rescued 94;
 * 6 / -4.0 rescued 120 (141 ms avg, 328 p95); all 12 neighbours / -9.0 rescued 124
 * (210 ms avg, 517 p95). The 804 correct sentences are unchanged (672 / 570).
 */
internal const val ALT_MIN_LOG = -4.0

/** Most common words kept per span when a word is typed by its 聲母. More rows did not raise top-1 or top-8. */
private const val ABBREVIATION_KEEP = 24

/** Single characters listed for one lone 聲母 behind the sentences. */
private const val ABBREVIATION_CHARACTERS = 48

/** Weight of the model's text-only score when a 聲母 stands for a word; 0.25 to 1.0 measured the same. */
private const val ABBREVIATION_TEXT_WEIGHT = 0.5

/**
 * Drops the open bopomofo from the end of the editor text. The cursor sits inside
 * that underline, so the text before it includes the reading. Chosen Hanzi in front
 * of the reading stays. The editor can still be one key behind the syllable just typed.
 */
internal fun withoutOpenReading(context: String, syllables: List<String>): String {
    if (context.isEmpty() || syllables.isEmpty()) return context
    val reading = buildString(syllables.sumOf { it.length }) { for (syllable in syllables) append(syllable) }
    if (reading.isEmpty()) return context
    val limit = minOf(reading.length, context.length)
    for (cut in limit downTo 1) {
        if (context.regionMatches(context.length - cut, reading, 0, cut)) return context.dropLast(cut)
    }
    return context
}

/** A finished score past [deadlineNs] is a miss, including when the row was discarded. */
internal fun lingxiReorderLabel(reordered: List<String>?, deadlineNs: Long, now: Long): String {
    if (deadlineNs != Long.MAX_VALUE && now > deadlineNs) return "miss"
    if (reordered == null) return "skip"
    return "ok"
}

internal data class LingxiCompletion(
    val surface: String,
    val tail: String,
    val reading: String,
)

internal data class LingxiResult(
    val candidates: List<String>,
    /** `ok` when the model reordered, `miss` when it ran past the budget or failed, `skip` when it was not asked
     * (including a remembered reading), `sure` when the statistical gap made the model unnecessary. */
    val reorder: String,
    /** A longer lexicon word continuing [candidates]'s first row. Never one of those rows. */
    val completion: LingxiCompletion? = null,
    /** Set with `miss` when the model ran past the key budget. The model has not been given up on:
     * [LingxiDeferredRerank] can still run it in the background. */
    val deferred: LingxiDeferred? = null,
    /** Rows that came from a replacement reading, by surface. A row not listed here used the typed reading. */
    val altReadings: Map<String, String> = emptyMap(),
)

/** A replacement for one typed syllable (tone mark included) and its log confusion score; the typed one scores 0. */
internal class SyllableAlt(val syllable: String, val log: Double)

/**
 * What a background reorder needs, captured on the key path so the background thread only
 * touches the scorer. The lexicon and language model stay on the caller's thread.
 */
internal class LingxiDeferred internal constructor(
    internal val syllables: List<String>,
    internal val committed: String,
    internal val statistical: List<Row>,
    internal val fillers: List<String>,
    internal val scanned: List<LongHit>,
    internal val remembered: String?,
    internal val openTone: BooleanArray = BooleanArray(0),
)

/**
 * Lexicon proposal, unigram/bigram Viterbi, then an optional reorder of at most [LINGXI_N_BEST].
 * [useModel] false keeps the statistical order so a test can see that the model changed the first row.
 */
internal class LingxiEngine(
    private val tables: LingxiTables,
    private val scorer: LingxiScorer?,
    private val rules: LingxiRules = LingxiRules.EMPTY,
) {
    val census: LingxiCensus get() = tables.census

    /** Built with the engine on the loading thread, so the first 聲母 does not wait for it. */
    private val abbreviation = LingxiAbbreviation(tables.lexicon, tables.lm)

    /** Closes the reorder session. The lexicon tables stay until this engine is dropped. */
    fun close() {
        closed = true
        if (scorerGate.close()) scorer?.close()
    }

    @Volatile
    private var closed = false

    /** True after [close]. A background reorder must not publish or score once this is set. */
    val isClosed: Boolean get() = closed

    /** Keeps [close] from releasing the model while a background score is inside it. */
    private val scorerGate = SessionGate()

    /**
     * Runs the model for a reorder that missed the key budget. Meant for a background thread:
     * it only reads [LingxiDeferred] and the scorer. Null when the engine is closed, the model
     * declines, or the 重排保護 keeps the statistical first row. The scorer is never entered
     * after [close], and [close] waits (by deferring the release) for a score already running.
     */
    fun rerankDeferred(job: LingxiDeferred): List<String>? {
        val model = scorer ?: return null
        if (closed || !scorerGate.enter()) return null
        try {
            val reordered = reorder(job.syllables, job.committed, job.statistical, Long.MAX_VALUE, job.openTone) ?: return null
            if (reordered.isEmpty()) return null
            if (!rules.keepsProtected(job.syllables, job.statistical[0].text, reordered[0])) return null
            return reordered
        } finally {
            if (scorerGate.exit()) model.close()
        }
    }

    /** The row [rerankDeferred] produced, pinned and completed. Call it on the thread that owns the tables. */
    fun finishDeferred(job: LingxiDeferred, reordered: List<String>): LingxiResult {
        val shown = pin(if (job.fillers.isEmpty()) reordered else reordered + job.fillers, job.remembered)
        val hint = chooseCompletion(job.scanned, shown.firstOrNull().orEmpty(), job.committed)
        return LingxiResult(shown, "ok", hint)
    }

    fun select(
        syllables: List<String>,
        context: String,
        remembered: String?,
        deadlineNs: Long = Long.MAX_VALUE,
        useModel: Boolean = true,
        openTone: BooleanArray = BooleanArray(0),
        /**
         * Per syllable, the readings a neighbouring key would give. Null (or empty) keeps the
         * behaviour exactly as it was. The reading typed is always kept in the row.
         */
        alternatives: List<List<SyllableAlt>>? = null,
    ): LingxiResult {
        try {
        val committed = withoutOpenReading(context, syllables)
        val left = lingxiLeftWord(tables, committed)
        val statistical = viterbi(syllables, openTone, left)
        val abbreviated = isAbbreviated(syllables)
        // One lone 聲母 may be a wrong key. Two are words typed by their 聲母.
        val useAlternatives = !alternatives.isNullOrEmpty() && remembered.isNullOrEmpty() &&
            syllables.count { isLoneInitial(it) } < 2 &&
            alternatives.size == syllables.size && alternatives.any { it.isNotEmpty() } &&
            (deadlineNs == Long.MAX_VALUE || System.nanoTime() < deadlineNs)
        // The key budget covers this pass too; past it the typed reading alone is used.
        val altRows = if (useAlternatives) {
            try {
                viterbi(syllables, openTone, left, alternatives, deadlineNs)
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }
        val typedReading = syllables.joinToString("")
        val texts = statistical.map { it.text }
        val nonRare = statistical.count { !it.rare }
        // A character outside the vocab must not make the model skip the Lingxi rows.
        val fillers = if (abbreviated) {
            // Dozens of words share one row of 聲母, so the ones that did not make the sentences follow them.
            val have = HashSet(texts)
            abbreviation.hits(syllables, openTone, ABBREVIATION_KEEP).map { it.surface }.filter { have.add(it) }
        } else if (nonRare >= LINGXI_N_BEST || statistical.size >= LINGXI_N_BEST) {
            emptyList()
        } else {
            seatSupplements(syllables, openTone, left, texts, LINGXI_N_BEST - statistical.size)
        }
        // The lexicon walk happens before the model, and stops once the key budget is gone.
        val scanned = scanContinuations(syllables, openTone, deadlineNs)
        fun finish(rows: List<String>, label: String): LingxiResult {
            val merged = mergeAlternatives(rows, altRows, statistical, typedReading)
            val base = merged.first
            val shown = pin(if (fillers.isEmpty()) base else base + fillers, remembered)
            val hint = chooseCompletion(scanned, shown.firstOrNull().orEmpty(), committed)
            return LingxiResult(shown, label, hint, altReadings = merged.second)
        }
        if (!useModel || scorer == null || statistical.size < 2) {
            return finish(texts, "skip")
        }
        // 使用者教過的讀音：不讓模型打亂，統計順序再由 pin 放記住的詞。
        if (!remembered.isNullOrEmpty()) {
            return finish(texts, "skip")
        }
        // 統計夠確定：不跑模型。
        if (statistical[0].log - statistical[1].log >= scorer.manifest.sureGap) {
            return finish(texts, "sure")
        }
        // Past the key budget, not failed: hand the statistical rows to a background reorder.
        fun late(): LingxiResult {
            val job = LingxiDeferred(syllables, committed, statistical, fillers, scanned, remembered, openTone)
            return finish(texts, "miss").copy(deferred = job)
        }
        // Every syllable passes through a lone 聲母 while it is typed, so the key path never waits for the
        // model there. [LingxiDeferredRerank] runs it once the typing stops.
        if (System.nanoTime() > deadlineNs || (abbreviated && deadlineNs != Long.MAX_VALUE)) {
            return late()
        }
        val reordered = try {
            scoreWithin(deadlineNs) { reorder(syllables, committed, statistical, deadlineNs, openTone) }
        } catch (_: TimeoutException) {
            return late()
        } catch (_: Throwable) {
            return finish(texts, "miss")
        }
        val label = lingxiReorderLabel(reordered, deadlineNs, System.nanoTime())
        if (label == "miss") return late()
        if (label != "ok" || reordered == null) return finish(texts, label)
        // BopoMola 重排保護：統計第一名的保護詞不能被模型換掉。
        if (!rules.keepsProtected(syllables, texts[0], reordered[0])) return finish(texts, "skip")
        return finish(reordered, "ok")
        } catch (_: Throwable) {
            return LingxiResult(emptyList(), "miss")
        }
    }

    /**
     * One longer lexicon word that continues [head]. Null when nothing is confident.
     * The model is not asked. A deadline already passed returns null.
     */
    /** Lexicon rows for exactly these syllables. Empty when a syllable is not in the table. */
    fun exactHits(
        syllables: List<String>,
        openTone: BooleanArray = BooleanArray(0),
        includeSupplements: Boolean = true,
    ): List<LexHit> {
        return tables.lexicon.exact(syllables, openTone, includeSupplements)
    }

    /**
     * [exactHits] most likely first, for the single-character and prefix rows of the bar.
     * The lexicon prior is P(reading | word), about 1 for nearly every single character, so it cannot
     * rank them: sorted by it, rare CJK Extension A characters came first. Rows the lexicon marks rare
     * go last, then the language model after [committed] (text before the open reading) decides.
     */
    fun rankedHits(
        syllables: List<String>,
        openTone: BooleanArray = BooleanArray(0),
        committed: String = "",
        includeSupplements: Boolean = false,
    ): List<LexHit> {
        val hits = if (isAbbreviated(syllables)) {
            abbreviation.hits(syllables, openTone, if (syllables.size == 1) ABBREVIATION_CHARACTERS else ABBREVIATION_KEEP)
        } else {
            tables.lexicon.exact(syllables, openTone, includeSupplements)
        }
        if (hits.size < 2) return hits
        val leftId = tables.lm.idOf(lingxiLeftWord(tables, committed))
        val scores = HashMap<LexHit, Double>(hits.size * 2)
        for (hit in hits) scores[hit] = scored(leftId, tables.lm.idOf(hit.surface), hit.prw, hit.extra)
        return hits.sortedWith(
            compareBy<LexHit> { it.rare }
                .thenByDescending { scores.getValue(it) }
                .thenBy { block(it.surface) }
                .thenBy { it.surface },
        )
    }

    fun topSupplements(
        syllables: List<String>,
        openTone: BooleanArray = BooleanArray(0),
        skip: Collection<String> = emptyList(),
        limit: Int = 8,
    ): List<LexHit> {
        return tables.lexicon.topSupplements(syllables, openTone, skip, limit)
    }

    /** Real lexicon readings of [surface]. Empty when the word is not in the lexicon table. */
    fun readingsOf(surface: String): List<String> {
        return tables.lexicon.readingsOf(surface)
    }

    fun completion(
        syllables: List<String>,
        openTone: BooleanArray,
        context: String,
        head: String,
        deadlineNs: Long = Long.MAX_VALUE,
    ): LingxiCompletion? {
        if (head.isEmpty()) return null
        val committed = withoutOpenReading(context, syllables)
        return chooseCompletion(scanContinuations(syllables, openTone, deadlineNs), head, committed)
    }

    private fun scanContinuations(
        syllables: List<String>,
        openTone: BooleanArray,
        deadlineNs: Long,
    ): List<LongHit> {
        if (syllables.isEmpty()) return emptyList()
        val openCount = if (openTone.size == syllables.size) openTone.count { it } else 0
        if (openCount > MAX_OPEN_TONES) return emptyList()
        if (deadlineNs != Long.MAX_VALUE && System.nanoTime() > deadlineNs) return emptyList()
        return tables.lexicon.longer(syllables, openTone, LONGER_LIMIT, deadlineNs).filter { hit ->
            val extra = hit.syllables - syllables.size
            extra in 1..MAX_EXTRA && hit.syllables <= MAX_WORD
        }
    }

    private fun chooseCompletion(
        hits: List<LongHit>,
        head: String,
        committed: String,
    ): LingxiCompletion? {
        if (head.isEmpty() || hits.isEmpty()) return null
        val left = lingxiLeftWord(tables, committed)
        var best: LongHit? = null
        var bestLog = Double.NEGATIVE_INFINITY
        for (hit in hits) {
            if (hit.surface.codePointCount(0, hit.surface.length) <= head.codePointCount(0, head.length)) continue
            if (!hit.surface.startsWith(head)) continue
            if (tables.lm.bi(left, hit.surface) <= 0.0) continue
            val score = logProb(left, hit.surface, hit.prw)
            if (score > bestLog) {
                bestLog = score
                best = hit
            }
        }
        val chosen = best ?: return null
        val tail = chosen.surface.substring(head.length)
        if (tail.isEmpty()) return null
        return LingxiCompletion(chosen.surface, tail, chosen.reading)
    }

    /** A finite budget waits on the scorer only until the deadline, then keeps the statistical row. */
    private fun scoreWithin(deadlineNs: Long, block: () -> List<String>?): List<String>? {
        if (deadlineNs == Long.MAX_VALUE) return block()
        val remaining = deadlineNs - System.nanoTime()
        if (remaining <= 0L) throw TimeoutException()
        val pending = SCORER.submit(block)
        return try {
            pending.get(remaining, TimeUnit.NANOSECONDS)
        } catch (error: TimeoutException) {
            pending.cancel(true)
            throw error
        }
    }

    private fun reorder(
        syllables: List<String>,
        context: String,
        statistical: List<Row>,
        deadlineNs: Long,
        openTone: BooleanArray = BooleanArray(0),
    ): List<String>? {
        val model = scorer ?: return null
        val textOnly = syllables.size == 1 && model.manifest.textWeight > 0.0
        if (textOnly && context.isEmpty()) return null
        if (!textOnly && syllables.size !in 2..32) return null
        val texts = statistical.map { it.text }
        if (texts.any { it.codePointCount(0, it.length) != syllables.size }) return null
        // The model has no sound for a lone 聲母. It still knows which words follow each other.
        val abbreviated = isAbbreviated(syllables)
        val scores = model.score(context, syllables, texts, textOnly || abbreviated, openTone)
        if (scores.size != statistical.size) return null
        // A score that lands after the budget is not a skip. select() labels it miss.
        if (System.nanoTime() > deadlineNs) return null
        val weight = when {
            abbreviated -> ABBREVIATION_TEXT_WEIGHT
            textOnly -> model.manifest.textWeight
            else -> model.manifest.weight
        }
        fun fused(i: Int) = statistical[i].log + weight * scores[i]
        val order = statistical.indices.sortedWith(compareByDescending<Int> { fused(it) }.thenBy { it })
        val top = order.first()
        // 贏分不到 δ 就保留統計第一名在第一位，其餘照融合順序。
        val margin = if (openTone.any { it }) {
            maxOf(model.manifest.winMargin, openToneMargin)
        } else {
            model.manifest.winMargin
        }
        if (top != 0 && fused(top) - fused(0) < margin) {
            return (listOf(0) + order.filter { it != 0 }).map { texts[it] }
        }
        return order.map { texts[it] }
    }

    /**
     * Puts rows that used a replacement reading next to the rows of the typed reading.
     * A replacement goes first only when it beats the typed reading's best statistical row by
     * [ALT_WIN]; otherwise the best one sits right behind the first row. The first row of
     * [rows] stays in the list, so the typed reading's choice can always be picked.
     */
    private fun mergeAlternatives(
        rows: List<String>,
        altRows: List<Row>?,
        statistical: List<Row>,
        typedReading: String,
    ): Pair<List<String>, Map<String, String>> {
        if (altRows == null) return rows to emptyMap()
        if (rows.isEmpty()) {
            // The typed reading has no word at all: the replacement readings are all there is.
            val other = altRows.filter { it.reading != null && it.reading != typedReading }
            val chosen = other.filter { !it.rare }.ifEmpty { other }
                .distinctBy { it.text }.take(LINGXI_N_BEST)
            val readings = HashMap<String, String>()
            for (row in chosen) readings[row.text] = row.reading.orEmpty()
            return chosen.map { it.text } to readings
        }
        if (statistical.isEmpty()) return rows to emptyMap()
        val have = HashSet<String>(rows)
        val fresh = altRows.filter { row ->
            val reading = row.reading
            reading != null && reading != typedReading && !row.rare && have.add(row.text)
        }
        if (fresh.isEmpty()) return rows to emptyMap()
        val bar = statistical[0].log + altWin
        val winners = fresh.filter { it.log > bar }.take(ALT_MAX_ROWS)
        val extra = if (winners.size < ALT_MAX_ROWS && winners.size < fresh.size) {
            fresh.filter { it !in winners }.take(1)
        } else {
            emptyList()
        }
        val out = ArrayList<String>(rows.size + winners.size + extra.size)
        for (row in winners) out += row.text
        out += rows.first()
        for (row in extra) out += row.text
        for (index in 1 until rows.size) out += rows[index]
        // Cap at the shown size, but never below what the typed reading already had. The old cap was
        // rows.size, which threw away every extra when the typed reading had few rows.
        val keep = maxOf(rows.size, LINGXI_N_BEST)
        while (out.size > keep && out.lastIndex > 0 && out.last() != rows.first()) {
            out.removeAt(out.lastIndex)
        }
        val readings = HashMap<String, String>()
        for (row in winners + extra) {
            if (row.text in out) readings[row.text] = row.reading.orEmpty()
        }
        return out to readings
    }

    private fun viterbi(
        syllables: List<String>,
        openTone: BooleanArray,
        left: String,
        alts: List<List<SyllableAlt>>? = null,
        deadlineNs: Long = Long.MAX_VALUE,
    ): List<Row> {
        if (syllables.isEmpty()) return emptyList()
        val unspecified = openTone.size == syllables.size
        val n = syllables.size
        val abbreviated = isAbbreviated(syllables)
        val wordIds = HashMap<String, Int>(256)
        fun wordId(text: String): Int {
            wordIds[text]?.let { return it }
            val id = tables.lm.idOf(text)
            wordIds[text] = id
            return id
        }
        val states = Array(n + 1) { HashMap<String, ArrayList<Hyp>>() }
        states[0][left] = arrayListOf(Hyp(null, "", 0.0, left, false))
        for (at in 0 until n) {
            if (alts != null && deadlineNs != Long.MAX_VALUE && System.nanoTime() > deadlineNs) {
                throw AltBudgetExceeded()
            }
            val hyps = prune(states[at])
            if (hyps.isEmpty()) break
            val room = minOf(MAX_WORD, n - at)
            val leftIds = IntArray(hyps.size) { wordId(hyps[it].last) }
            for (len in 1..room) {
                val tones = if (unspecified) openTone.copyOfRange(at, at + len) else BooleanArray(0)
                val variants = if (alts == null) null else variantsFor(syllables, alts, at, len)
                val count = variants?.size ?: 1
                for (variantIndex in 0 until count) {
                    val variant = variants?.get(variantIndex)
                    val span = variant?.syllables ?: syllables.subList(at, at + len)
                    val penalty = (variant?.log ?: 0.0) * altLambda
                    // Supplements stay out of the beam. A common syllable has thousands of them.
                    val byHead = abbreviated && span.indices.any { standsForSyllable(span[it], tones.getOrElse(it) { true }) }
                    val entries = if (byHead) {
                        abbreviation.hits(span, tones, ABBREVIATION_KEEP)
                    } else {
                        tables.lexicon.exact(span, tones, includeSupplements = false)
                    }
                    if (entries.isEmpty()) continue
                    val rightIds = IntArray(entries.size) { wordId(entries[it].surface) }
                    val bonus = if (rules.hasBoost) {
                        DoubleArray(entries.size) { rules.boostFor(syllables, at, len, openTone, entries[it].surface) }
                    } else {
                        null
                    }
                    val reading = if (alts == null) "" else span.joinToString("")
                    for (hypIndex in hyps.indices) {
                        val hyp = hyps[hypIndex]
                        val leftId = leftIds[hypIndex]
                        for (entryIndex in entries.indices) {
                            val entry = entries[entryIndex]
                            if (entry.surface.isEmpty() || entry.prw <= 0f) continue
                            val score = hyp.log + arcLog(leftId, rightIds[entryIndex], entry.prw, entry.extra) +
                                (bonus?.get(entryIndex) ?: 0.0) + penalty
                            offer(
                                states[at + len],
                                Hyp(hyp, entry.surface, score, entry.surface, hyp.rare || entry.rare, reading),
                            )
                        }
                    }
                }
            }
        }
        val best = HashMap<String, Hyp>()
        for (group in states[n].values) {
            for (hyp in group) {
                val text = hyp.text()
                if (text.isEmpty()) continue
                val old = best[text]
                if (old == null || hyp.log > old.log) best[text] = hyp
            }
        }
        val ranked = best.values.sortedWith(
            compareBy<Hyp> { it.rare }
                .thenByDescending { it.log }
                .thenBy { block(it.text()) }
                .thenBy { it.text() },
        ).take(LINGXI_N_BEST)
        val out = ArrayList<Row>(ranked.size)
        for (hyp in ranked) out += Row(hyp.text(), hyp.log, hyp.rare, if (alts == null) null else hyp.readingText())
        return out
    }

    private fun seatSupplements(
        syllables: List<String>,
        openTone: BooleanArray,
        left: String,
        taken: List<String>,
        room: Int,
    ): List<String> {
        if (room <= 0 || syllables.isEmpty()) return emptyList()
        val n = syllables.size
        val tones = if (openTone.size == n) openTone else BooleanArray(0)
        val have = HashSet<String>(taken.size * 2)
        have += taken
        val leftId = tables.lm.idOf(left)
        // A word with several tones counts once, at its best reading.
        val best = HashMap<String, Row>()
        for (entry in tables.lexicon.exact(syllables, tones)) {
            if (!entry.supplement || entry.surface.isEmpty() || entry.prw <= 0f) continue
            if (entry.surface.codePointCount(0, entry.surface.length) != n) continue
            if (entry.surface in have) continue
            val log = scored(leftId, tables.lm.idOf(entry.surface), entry.prw, entry.extra)
            val known = best[entry.surface]
            if (known == null || log > known.log) best[entry.surface] = Row(entry.surface, log, rare = true)
        }
        val extras = ArrayList(best.values)
        extras.sortWith(compareByDescending<Row> { it.log }.thenBy { block(it.text) }.thenBy { it.text })
        val out = ArrayList<String>(room)
        for (row in extras) {
            if (out.size >= room) break
            out += row.text
        }
        return out
    }

    private fun arcLog(leftId: Int, rightId: Int, prw: Float, extra: Int): Double {
        return scored(leftId, rightId, prw, extra)
    }

    private fun logProb(left: String, surface: String, prw: Float): Double {
        return scored(tables.lm.idOf(left), tables.lm.idOf(surface), prw, 0)
    }

    private fun scored(leftId: Int, rightId: Int, prw: Float, extra: Int): Double {
        val probability = MU * tables.lm.biAt(leftId, rightId) + (1.0 - MU) * tables.lm.uniAt(rightId)
        val safe = if (probability > 0.0) probability else 1e-300
        val prior = if (prw > 0f) prw.toDouble() else 1e-300
        return ln(safe) + ln(prior) - extra * LINGXI_EXTRA_PENALTY
    }

    private companion object {
        const val LONGER_LIMIT = 32
        const val MAX_EXTRA = 4
        const val MAX_OPEN_TONES = 2
        val SCORER = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "fskeyboard-lingxi-score").apply { isDaemon = true }
        }
    }
}

internal class Row(val text: String, val log: Double, val rare: Boolean, val reading: String? = null)

private class AltBudgetExceeded : RuntimeException()

/** One way to read syllables [at, at+len): the typed one, or one syllable swapped. [log] is the confusion score. */
private class Variant(val syllables: List<String>, val log: Double)

/** The typed reading, then each one-syllable swap inside the span. A span never swaps two syllables. */
private fun variantsFor(syllables: List<String>, alts: List<List<SyllableAlt>>, at: Int, len: Int): List<Variant> {
    val out = ArrayList<Variant>(1 + len * ALT_PER_SYLLABLE)
    out += Variant(syllables.subList(at, at + len), 0.0)
    for (offset in 0 until len) {
        for (alt in alts.getOrNull(at + offset).orEmpty()) {
            val swapped = ArrayList<String>(syllables.subList(at, at + len))
            swapped[offset] = alt.syllable
            out += Variant(swapped, alt.log)
        }
    }
    return out
}

/**
 * One lexicon arc. [prev] is the path before [piece]. The start node has no [prev].
 * The joined surface is built only for a path that stays in the beam.
 */
private class Hyp(
    val prev: Hyp?,
    val piece: String,
    val log: Double,
    val last: String,
    val rare: Boolean,
    /** Syllables this arc read, only filled when replacement readings are in play. */
    val reading: String = "",
) {
    private var rendered: String? = null

    fun readingText(): String {
        val parts = ArrayList<String>()
        var node: Hyp? = this
        while (node?.prev != null) {
            parts.add(node.reading)
            node = node.prev
        }
        return buildString { for (index in parts.lastIndex downTo 0) append(parts[index]) }
    }

    fun text(): String {
        rendered?.let { return it }
        val value = if (prev == null) {
            ""
        } else {
            val parts = ArrayList<String>()
            var node: Hyp? = this
            while (node?.prev != null) {
                parts.add(node.piece)
                node = node.prev
            }
            buildString {
                for (index in parts.lastIndex downTo 0) append(parts[index])
            }
        }
        rendered = value
        return value
    }
}

private fun offer(groups: MutableMap<String, ArrayList<Hyp>>, hyp: Hyp) {
    val rows = groups.getOrPut(hyp.last) { ArrayList() }
    if (rows.size >= LINGXI_N_BEST && hyp.log <= rows[rows.lastIndex].log) return
    val text = hyp.text()
    val existing = rows.indexOfFirst { it.text() == text }
    if (existing >= 0) {
        if (rows[existing].log >= hyp.log) return
        rows.removeAt(existing)
    }
    var at = rows.indexOfFirst { it.log < hyp.log }
    if (at < 0) at = rows.size
    if (at >= LINGXI_N_BEST) return
    rows.add(at, hyp)
    if (rows.size > LINGXI_N_BEST) rows.removeAt(rows.lastIndex)
}

private fun prune(groups: Map<String, List<Hyp>>): List<Hyp> {
    return groups.entries
        .sortedByDescending { it.value.first().log }
        .take(BEAM)
        .flatMap { it.value }
}

private fun pin(candidates: List<String>, remembered: String?): List<String> {
    if (remembered.isNullOrEmpty()) return candidates
    val index = candidates.indexOf(remembered)
    if (index <= 0) return candidates
    val out = ArrayList(candidates)
    out.removeAt(index)
    out.add(0, remembered)
    return out
}

private fun block(text: String): Int {
    if (text.isEmpty()) return 3
    val point = text.codePointAt(0)
    return when {
        point in 0x4E00..0x9FFF -> 0
        point in 0x3400..0x4DBF -> 2
        point <= 0xFFFF -> 1
        else -> 3
    }
}

internal fun lingxiLeftWord(tables: LingxiTables, context: String): String {
    if (context.isEmpty()) return "<s>"
    val points = codePoints(context)
    val room = minOf(6, points.size)
    for (length in room downTo 1) {
        val suffix = String(points, points.size - length, length)
        if (tables.lm.has(suffix) || tables.lexicon.hasSurface(suffix)) return suffix
    }
    val last = points.last()
    if (Character.UnicodeScript.of(last) == Character.UnicodeScript.HAN) {
        return String(intArrayOf(last), 0, 1)
    }
    return "<s>"
}

private fun codePoints(text: String): IntArray {
    val count = text.codePointCount(0, text.length)
    val out = IntArray(count)
    var index = 0
    var offset = 0
    while (offset < text.length) {
        val point = text.codePointAt(offset)
        out[index++] = point
        offset += Character.charCount(point)
    }
    return out
}

/** Absent file is not an error. The native engine is not opened. */
internal fun readUserUnigramRows(file: File): List<ChiaUnigram> {
    if (!file.isFile) return emptyList()
    val out = ArrayList<ChiaUnigram>()
    ChiaKeyUnigramScan.readUserFile(file) { qstring, text, probability ->
        out += ChiaUnigram(qstring, text, probability)
    }
    return out
}

internal fun mergeUserUnigrams(
    tables: LingxiTables,
    file: File?,
    log: (String) -> Unit = {},
): LingxiTables {
    if (file == null) return tables
    val rows = try {
        readUserUnigramRows(file)
    } catch (error: Throwable) {
        log("lingxi user unigrams skipped ${error.javaClass.simpleName}")
        return tables
    }
    if (rows.isEmpty()) return tables
    return try {
        // Merge the rows already in memory. Encoding the lexicon first would
        // keep that byte copy alive next to the merged one.
        val lexicon = decodeMerged(mergeChiaUnigrams(tables.lexicon, rows))
        val (characters, words) = lexicon.census()
        LingxiTables(lexicon, tables.lm, tables.census.copy(characters = characters, words = words))
    } catch (error: Throwable) {
        log("lingxi user unigrams skipped ${error.javaClass.simpleName}")
        tables
    }
}

/** The merged bytes can be collected when this returns, before the caller keeps the lexicon. */
private fun decodeMerged(merged: MergedLexicon): LingxiLexicon {
    return decodeLexicon(merged.bytes, merged.supplementMask)
}

internal fun loadLingxiEngine(
    root: File,
    userUnigrams: File? = null,
    log: (String) -> Unit = {},
    rawRules: LingxiRules = LingxiRules.EMPTY,
): LingxiEngine {
    var rules = rawRules
    // The unpacked tables are eligible for collection before the session opens.
    val tables = run {
        val loaded = loadLingxiTables(root)
        // User phrases are merged after this, so a saved phrase is not treated as a stock name.
        val demoted = loaded.lexicon.demotePersonalNames { loaded.lm.uni(it) }
        if (demoted > 0) log("lingxi personal names demoted=$demoted")
        val reordered = loaded.lexicon.applyVariantOrder(rawRules.variants, log)
        if (reordered > 0) log("lingxi variant order lowered=$reordered")
        rules = rawRules.presentIn(loaded.lexicon, log)
        mergeUserUnigrams(loaded, userUnigrams, log)
    }
    val model = lingxiFile(root, "select/model.onnx", "select/model.onnx")
    val vocab = lingxiFile(root, "select/vocab.json", "select/vocab.json")
    val manifest = lingxiFile(root, "select/manifest.json", "select/manifest.json")
    require(model.isFile && vocab.isFile && manifest.isFile) { "lingxi select weights missing" }
    val scorer = LingxiSequence.open(manifest, vocab, model)
    try {
        scorer.warm()
    } catch (error: Throwable) {
        scorer.close()
        throw error
    }
    return LingxiEngine(tables, scorer, rules)
}
