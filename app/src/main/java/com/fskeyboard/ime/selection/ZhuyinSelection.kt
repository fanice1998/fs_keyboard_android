package com.fskeyboard.ime.selection

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.CandidateSource
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.isAbbreviated
import com.fskeyboard.ime.lingxi.LINGXI_CANDIDATE
import com.fskeyboard.ime.lingxi.LingxiPickMemory

private const val ZHUYIN_CHAR_LIMIT = 48
private const val ZHUYIN_PREFIX_LIMIT = 8

// Four or more syllables is a sentence, not a single word. Offline, the right sentence is in the
// top 3 for ~97% of 766 such sentences (top 8 adds only ~1.5%), and the rest can still be built
// word by word from the prefix rows. Two or three syllables are mostly one word where homophones
// really do need the full list. Applied after the decoder ordered all of its rows.
private const val LONG_READING_SYLLABLES = 4
private const val LONG_SENTENCE_LIMIT = 3

/** How long one key may wait for the decoder. */
internal const val KEY_BUDGET_NS = 25_000_000L

/** Why a row is asked for. */
internal enum class Cause {
    TYPE,

    /** A delete key. Only the typed keys are looked up: readings of neighbouring keys cost time the next delete needs. */
    DELETE,
}

internal class SelectionRequest(
    val reading: List<SyllableReading>,
    /** Text before the caret. It may end in the open bopomofo. */
    val context: String,
    val cause: Cause = Cause.TYPE,
    /** When the key went down, on [System.nanoTime]. 0 starts the budget now. */
    val startedNs: Long = 0L,
)

/**
 * The row to show.
 * [rankLocked] says a decoder ranked it, so preference and length leave it alone.
 * [hint] is the untyped tail the bubble draws. [reorder] is set only when a decoder ran.
 */
internal data class SelectionResult(
    val candidates: List<Candidate>,
    val rankLocked: Boolean,
    val hint: String = "",
    val reorder: String? = null,
)

/**
 * The zhuyin row: what the [decoder] makes of the reading, the user's own picks first, then words for
 * the front of the reading and the bopomofo itself. Without a decoder only the bopomofo is offered.
 *
 * Created phrases and the frozen front of a long sentence are added by the composition.
 */
internal class ZhuyinSelection(
    private val decoder: Decoder?,
    private val picks: LingxiPickMemory = LingxiPickMemory(),
    private val onLearned: () -> Unit = {},
    /** Layer 3: per typed syllable, the readings a neighbouring key would give. Null keeps only the typed reading. */
    private val neighbours: ((List<SyllableReading>) -> List<List<SyllableAlt>>?)? = null,
    /** Tests raise it, so a busy machine does not change the row. */
    private val keyBudgetNs: Long = KEY_BUDGET_NS,
) {
    /** A better order that arrived after [select] returned, for the reading asked last. */
    var onBetter: (SelectionResult) -> Unit = {}

    /** The text before the reading asked last. A pick is learned under it. */
    private var context = ""
    private var last: SelectionResult? = null

    /** Whether words can be offered at all. */
    val ready: Boolean get() = decoder?.ready == true

    fun select(request: SelectionRequest): SelectionResult {
        val reading = request.reading
        if (reading.isEmpty()) return SelectionResult(emptyList(), rankLocked = false)
        val engine = decoder?.takeIf { it.ready } ?: return show(SelectionResult(listOf(literal(reading)), rankLocked = false))
        context = request.context
        val started = if (request.startedNs == 0L) System.nanoTime() else request.startedNs
        val front by lazy(LazyThreadSafetyMode.NONE) { frontWords(engine, reading, request.context) }
        val decoded = attempt(Decoded(emptyList(), note = "miss")) {
            engine.decode(
                DecodeQuery(
                    reading = reading,
                    context = request.context,
                    learned = picks.recall(reading.joinToString("") { it.marked }, request.context),
                    neighbours = if (request.cause == Cause.DELETE) null else attempt(null) { neighbours?.invoke(reading) },
                    deadlineNs = started + keyBudgetNs,
                ),
            ) { better -> onBetter(show(row(reading, better, front))) }
        }
        if (decoded.sentences.isEmpty()) {
            // An unfinished next syllable keeps the bubble's tail, so it does not blank mid-word.
            val hint = if (reading.size > 1) last?.hint.orEmpty() else ""
            val rows = if (hint.isEmpty()) listOf(literal(reading)) else emptyList()
            return show(SelectionResult(rows, rankLocked = true, hint = hint, reorder = decoded.note))
        }
        return show(row(reading, decoded, front))
    }

    /** The composition is gone. Picks stay. */
    fun reset() {
        last = null
        decoder?.cancel()
    }

    /** The reading changed: a better order still on its way is for the old one. */
    fun cancel() {
        decoder?.cancel()
    }

    fun close() {
        decoder?.close()
    }

    /** A decoder row the user picked. The next [select] for that reading after the same text prefers it. */
    fun remember(candidate: Candidate) {
        if (candidate.reading.isEmpty()) return
        picks.pick(candidate.reading, candidate.text, context)
        onLearned()
    }

    /** Whether [candidate] was learned, so the long-press menu can offer to forget it. */
    fun remembers(candidate: Candidate): Boolean {
        return candidate.reading.isNotEmpty() && picks.knows(candidate.reading, candidate.text)
    }

    /** Forgets [candidate] after every text. True when something was removed. */
    fun forget(candidate: Candidate): Boolean {
        if (candidate.reading.isEmpty()) return false
        val removed = picks.forget(candidate.reading, candidate.text)
        if (removed) onLearned()
        return removed
    }

    private fun show(result: SelectionResult): SelectionResult = result.also { last = it }

    private fun row(reading: List<SyllableReading>, decoded: Decoded, front: List<Candidate>): SelectionResult {
        val long = reading.size >= LONG_READING_SYLLABLES && !isAbbreviated(reading.map { it.body })
        val sentences = if (long) decoded.sentences.take(LONG_SENTENCE_LIMIT) else decoded.sentences
        val prediction = decoded.completion?.let {
            // Learned under the whole word's reading, not under the part typed so far.
            word(it.text, it.reading, reading.size).copy(
                completion = true,
                labelReading = reading.joinToString("") { typed -> typed.marked },
                labelTail = it.tail,
            )
        }
        return SelectionResult(
            candidates = listOfNotNull(prediction) +
                sentences.map { word(it.text, it.reading, reading.size) } +
                front +
                literal(reading),
            rankLocked = true,
            hint = decoded.completion?.tail.orEmpty(),
            reorder = decoded.note,
        )
    }

    /** Words for the first syllables only, the longest first. Picking one leaves the rest open. */
    private fun frontWords(engine: Decoder, reading: List<SyllableReading>, context: String): List<Candidate> {
        val before = withoutOpenReading(context, reading.map { it.marked })
        val rows = ArrayList<Candidate>()
        for (length in reading.size - 1 downTo 1) {
            val part = reading.subList(0, length)
            val key = part.joinToString("") { it.marked }
            attempt(emptyList()) { engine.words(part, before) }
                .asSequence()
                .filter { it.isNotEmpty() && (length > 1 || it.codePointCount(0, it.length) == 1) }
                .distinct()
                .take(if (length == 1) ZHUYIN_CHAR_LIMIT else ZHUYIN_PREFIX_LIMIT)
                .mapTo(rows) { word(it, key, length) }
        }
        return rows
    }

    private fun literal(reading: List<SyllableReading>): Candidate {
        val text = reading.joinToString("") { it.marked }
        return word(text, text, reading.size).copy(literal = true)
    }

    private fun word(text: String, reading: String, span: Int) = Candidate(
        text = text,
        engineIndex = LINGXI_CANDIDATE,
        source = CandidateSource.SYNTHETIC,
        span = span,
        reading = reading,
    )

    /** A decoder that fails costs its own words, never the key. */
    private inline fun <T> attempt(otherwise: T, block: () -> T): T = try {
        block()
    } catch (_: Throwable) {
        otherwise
    }
}
