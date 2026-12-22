package com.fskeyboard.ime.selection

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.CandidateSource
import com.fskeyboard.ime.candidate.PartialLexicon
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.engine.ChiaKeyFrame
import com.fskeyboard.ime.lingxi.LINGXI_CANDIDATE
import com.fskeyboard.ime.lingxi.LINGXI_KEY_BUDGET_NS
import com.fskeyboard.ime.lingxi.LingxiDeferredRerank
import com.fskeyboard.ime.lingxi.LingxiEngine
import com.fskeyboard.ime.lingxi.LingxiPickMemory
import com.fskeyboard.ime.lingxi.LingxiResult
import com.fskeyboard.ime.lingxi.LingxiSlot
import com.fskeyboard.ime.lingxi.withoutOpenReading

private const val ZHUYIN_CHAR_LIMIT = 48
private const val ZHUYIN_PREFIX_LIMIT = 8

// Four or more syllables is a sentence, not a single word. Offline, the right sentence is in the
// top 3 for ~97% of 766 such sentences (top 8 adds only ~1.5%), and the rest can still be built
// word by word from the prefix rows. Two or three syllables are mostly one word where homophones
// really do need the full list. Applied after the model reorders all LINGXI_N_BEST rows.
private const val LONG_READING_SYLLABLES = 4
private const val LONG_SENTENCE_LIMIT = 3

/**
 * The zhuyin row that [com.fskeyboard.ime.compose.ZhuyinCompositionSession] used to build
 * inside `offer`: ChiaKey frame rows, then 靈犀 or [PartialLexicon], then the raw bopomofo.
 *
 * Frame rows keep [Candidate.engineIndex] so select still addresses the engine.
 * Partial-lexicon and 靈犀 rows stay synthetic and use a negative index.
 * Preference rank steps and length bands stay on the presenter, so this method
 * returns the same order `offer` returned. [SelectionContext.userPreference] is the
 * live preference object; created phrases are still inserted by the session, which
 * reads that same object, and are not inserted a second time here.
 */
internal class ChiaKeySelectionEngine(
    private val partial: () -> PartialLexicon,
    private val lingxi: LingxiSlot? = null,
    val pickMemory: LingxiPickMemory = LingxiPickMemory(),
    private val onLearned: () -> Unit = {},
    /** Runs a block on the thread that owns the editor and the View. Null keeps the model on the key path only. */
    post: ((Runnable) -> Unit)? = null,
    /** A reorder that finished in the background and is still current. Called on the [post] thread. */
    private val onDeferred: (SelectionResult) -> Unit = {},
    /** Layer 3: per typed syllable, the readings a neighbouring key would give. Null keeps only the typed reading. */
    private val alternatives: ((List<SyllableReading>) -> List<List<com.fskeyboard.ime.lingxi.SyllableAlt>>?)? = null,
) : SelectionEngine {
    private val rerank: LingxiDeferredRerank? = post?.let { LingxiDeferredRerank(it) }

    private var offeredHint = ""
    private var lastBefore = ""
    private var keyStartedNs = 0L
    private var served = false
    private var reorder: String? = null
    private var skipAlternatives = false

    /** Same clock [ZhuyinCompositionSession] starts at the beginning of a bopomofo key. */
    fun noteKeyStarted(nanos: Long) {
        keyStartedNs = nanos
    }

    /**
     * A 靈犀 row the user picked, learned under the text that stood before it when the row
     * was offered. The next select for that reading and context prefers it.
     */
    fun remember(candidate: Candidate) {
        if (candidate.reading.isEmpty()) return
        pickMemory.pick(candidate.reading, candidate.text, lastBefore)
        onLearned()
    }

    /** Whether the learned table holds this row, so the long-press menu can offer forget. */
    fun remembers(candidate: Candidate): Boolean {
        return candidate.reading.isNotEmpty() && pickMemory.knows(candidate.reading, candidate.text)
    }

    /** Clears this row from every context. True when something was removed. */
    fun forget(candidate: Candidate): Boolean {
        if (candidate.reading.isEmpty()) return false
        val removed = pickMemory.forget(candidate.reading, candidate.text)
        if (removed) onLearned()
        return removed
    }

    /** The next lookup is for a delete key: only the typed reading, no neighbour-key readings. */
    fun noteDeleting() {
        skipAlternatives = true
    }

    /** Drops the bubble tail when the composition is cleared. Remembered picks stay. */
    fun resetHint() {
        offeredHint = ""
        rerank?.bump()
    }

    /** A pick or a clear: a background reorder for the old reading must not be published. */
    fun invalidate() {
        rerank?.bump()
    }

    /** The keyboard is stopping. Cancels the queued reorder; a running one is dropped when it ends. */
    fun close() {
        rerank?.close()
    }

    override fun propose(frame: ChiaKeyFrame, context: SelectionContext): SelectionResult {
        if (context.reading.isEmpty()) {
            skipAlternatives = false
            return SelectionResult(
                candidates = frameRows(frame),
                rankLocked = context.rankLocked,
            )
        }
        rerank?.bump()
        val previousHint = offeredHint
        val rows = lookup(context)
        if (rows.isEmpty() && previousHint.isNotEmpty() && context.reading.size > 1) {
            offeredHint = previousHint
            return SelectionResult(
                candidates = emptyList(),
                rankLocked = context.rankLocked || served,
                hint = offeredHint,
                reorder = reorder,
            )
        }
        return SelectionResult(
            candidates = withLiteral(context.reading, rows),
            rankLocked = context.rankLocked || served,
            hint = offeredHint,
            reorder = reorder,
        )
    }

    /** ChiaKey order, index by index. Select uses that index and no other. */
    private fun frameRows(frame: ChiaKeyFrame): List<Candidate> {
        return frame.candidates.mapIndexed { index, text ->
            Candidate(text = text, engineIndex = index, source = CandidateSource.RIME)
        }
    }

    /**
     * 靈犀 rows when the pack is resident. Otherwise the partial lexicon.
     * An unfinished next syllable keeps the previous row, so the bar does not blank mid-word.
     */
    private fun lookup(context: SelectionContext): List<Candidate> {
        offeredHint = ""
        served = false
        reorder = null
        val readings = context.reading
        val deleting = skipAlternatives
        skipAlternatives = false
        val engine = lingxi?.engine
        if (engine == null || readings.isEmpty()) {
            return partial().candidates(readings, context.continuations)
        }
        val syllables = readings.map { it.body + it.tone.mark }
        val openTone = BooleanArray(readings.size) { !readings[it].tone.chosen }
        val readingKey = buildString { for (syllable in syllables) append(syllable) }
        lastBefore = context.recentText
        val started = keyStartedNs
        val deadline = if (started == 0L) System.nanoTime() + LINGXI_KEY_BUDGET_NS else started + LINGXI_KEY_BUDGET_NS
        // Candidates come only from the syllables actually typed, so this is the one
        // select per key: a neighbouring key never replaces the typed reading.
        val chosen = try {
            engine.select(
                syllables,
                context.recentText,
                pickMemory.recall(readingKey, context.recentText),
                deadline,
                openTone = openTone,
                alternatives = if (deleting) {
                    null
                } else {
                    try {
                        alternatives?.invoke(readings)
                    } catch (_: Throwable) {
                        null
                    }
                },
            )
        } catch (_: Throwable) {
            com.fskeyboard.ime.lingxi.LingxiResult(emptyList(), "miss")
        }
        served = true
        reorder = chosen.reorder
        if (chosen.candidates.isEmpty()) return emptyList()
        val job = chosen.deferred
        if (job != null && rerank != null) {
            // The model ran past the key budget. Show the statistical row now; the reorder
            // is published if the user stops here and nothing was picked meanwhile.
            val before = chosen
            rerank.submit(engine, job) { late ->
                if (late.candidates == before.candidates && late.completion == before.completion) return@submit
                publishDeferred(engine, late, readings, syllables, openTone, readingKey)
            }
        }
        return rowsFor(engine, chosen, readings, syllables, openTone, readingKey)
    }

    /** The reorder arrived after the key path returned. Runs on the main thread, still the same reading. */
    private fun publishDeferred(
        engine: LingxiEngine,
        late: LingxiResult,
        readings: List<SyllableReading>,
        syllables: List<String>,
        openTone: BooleanArray,
        readingKey: String,
    ) {
        offeredHint = ""
        reorder = late.reorder
        val rows = rowsFor(engine, late, readings, syllables, openTone, readingKey)
        onDeferred(
            SelectionResult(
                candidates = withLiteral(readings, rows),
                rankLocked = true,
                hint = offeredHint,
                reorder = late.reorder,
            ),
        )
    }

    private fun rowsFor(
        engine: LingxiEngine,
        chosen: LingxiResult,
        readings: List<SyllableReading>,
        syllables: List<String>,
        openTone: BooleanArray,
        readingKey: String,
    ): List<Candidate> {
        // A row the typed reading only partially spells (extra > 0) does not cover every
        // open syllable, so Enter must not commit it as the covering Hanzi. A complete
        // syllable (extra == 0) keeps span = readings.size.
        val extraBySurface = HashMap<String, Int>()
        try {
            for (hit in engine.exactHits(syllables, openTone, includeSupplements = true)) {
                val known = extraBySurface[hit.surface]
                if (known == null || hit.extra > known) extraBySurface[hit.surface] = hit.extra
            }
        } catch (_: Throwable) {
        }
        val sentences = if (readings.size >= LONG_READING_SYLLABLES) {
            chosen.candidates.take(LONG_SENTENCE_LIMIT)
        } else {
            chosen.candidates
        }
        val rows = sentences.map { text ->
            @Suppress("UNUSED_VARIABLE")
            val extra = extraBySurface[text] ?: 0
            Candidate(
                text = text,
                engineIndex = LINGXI_CANDIDATE,
                source = CandidateSource.SYNTHETIC,
                span = readings.size, // full typed syllables; extra only affects ranking, not consumption
                reading = chosen.altReadings[text] ?: readingKey,
            )
        }
        val phrases = chosen.completion?.let { hint ->
            offeredHint = hint.tail
            listOf(
                Candidate(
                    text = hint.surface,
                    engineIndex = LINGXI_CANDIDATE,
                    source = CandidateSource.SYNTHETIC,
                    span = readings.size,
                    reading = readingKey,
                    completion = true,
                    labelReading = readingKey,
                    labelTail = hint.tail,
                ),
            )
        }.orEmpty()
        val prefixes = prefixRows(syllables, openTone, withoutOpenReading(lastBefore, syllables))
        return phrases + rows + prefixes
    }

    /** Shorter readings from the front, most likely first (see [LingxiEngine.rankedHits]). */
    private fun prefixRows(syllables: List<String>, openTone: BooleanArray, committed: String): List<Candidate> {
        val engine = lingxi?.engine ?: return emptyList()
        val rows = ArrayList<Candidate>()
        val seen = HashSet<String>()
        for (length in syllables.size - 1 downTo 1) {
            val hits = try {
                engine.rankedHits(
                    syllables.subList(0, length),
                    openTone.copyOfRange(0, length),
                    committed,
                )
            } catch (_: Throwable) {
                emptyList()
            }
            val reading = buildString {
                for (index in 0 until length) append(syllables[index])
            }
            val limit = if (length == 1) ZHUYIN_CHAR_LIMIT else ZHUYIN_PREFIX_LIMIT
            var kept = 0
            for (hit in hits) {
                if (hit.surface.isEmpty()) continue
                if (length == 1 && hit.surface.codePointCount(0, hit.surface.length) != 1) continue
                if (!seen.add("$length\t${hit.surface}")) continue
                rows += Candidate(
                    text = hit.surface,
                    engineIndex = LINGXI_CANDIDATE,
                    source = CandidateSource.SYNTHETIC,
                    span = length,
                    reading = reading,
                )
                kept += 1
                if (kept == limit) break
            }
        }
        return rows
    }

    private fun withLiteral(readings: List<SyllableReading>, rows: List<Candidate>): List<Candidate> {
        if (rows.any { it.literal }) return rows
        val literal = literalCandidate(readings) ?: return rows
        return rows + literal
    }

    private fun literalCandidate(readings: List<SyllableReading>): Candidate? {
        if (readings.isEmpty()) return null
        val text = buildString {
            for (syllable in readings) {
                append(syllable.body)
                append(syllable.tone.mark)
            }
        }
        if (text.isEmpty()) return null
        return Candidate(
            text = text,
            engineIndex = LINGXI_CANDIDATE,
            source = CandidateSource.SYNTHETIC,
            span = readings.size,
            reading = text,
            literal = true,
        )
    }
}
