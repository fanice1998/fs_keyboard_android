package com.fskeyboard.ime.selection

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.CandidateSource
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.isAbbreviated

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

/** How long after the last delete the row is looked up in full. */
internal const val DELETE_SETTLE_MS = 250L

/** Why a row is asked for. */
internal enum class Cause {
    TYPE,

    /**
     * A delete key. Only the typed keys are looked up: readings with slips cost time the
     * next delete needs. The full lookup follows [DELETE_SETTLE_MS] later.
     */
    DELETE,
}

internal class SelectionRequest(
    val reading: List<SyllableReading>,
    val cause: Cause = Cause.TYPE,
    /** When the key went down, on [System.nanoTime]. 0 starts the budget now. */
    val startedNs: Long = 0L,
    /** What the glides in [reading] can stand for, see [DecodeQuery.glide]. */
    val glide: KeyReadings? = null,
)

/**
 * The row to show.
 * [rankLocked] says a decoder ranked it, so preference and length leave it alone.
 * [reorder] is set only when a decoder ran.
 */
internal data class SelectionResult(
    val candidates: List<Candidate>,
    val rankLocked: Boolean,
    val reorder: String? = null,
    /** Everything the decoder found, with scores. [candidates] may show fewer. */
    val decoded: List<DecodedWord> = emptyList(),
)

/**
 * The zhuyin row: what the [decoder] makes of the reading, the user's own picks first, then words for
 * the front of the reading and the bopomofo itself. Without a decoder only the bopomofo is offered.
 *
 * Everything that may still change a row after [select] returned goes through here: a better order from
 * the decoder, the full lookup after a delete, and the end of a pause. All of them reach the screen by
 * [onUpdate], and the next [select] or [clear] drops whatever has not arrived. So one place decides
 * whether an answer is stale. Created phrases are added by the composition.
 */
internal class ZhuyinSelection(
    private val decoder: Decoder?,
    private val picks: PickMemory = PickMemory(),
    private val onLearned: () -> Unit = {},
    /** False in a field whose text must not be remembered. */
    private val mayLearn: () -> Boolean = { true },
    /** Layer 3: what the same keys stand for with slips. Null keeps only the typed reading. */
    private val slips: ((List<SyllableReading>) -> KeyReadings?)? = null,
    /** Text before the caret. It may end in the open bopomofo. */
    private val textBefore: () -> String = { "" },
    /** Runs a job later on the editor's thread. Null never comes back to a row. */
    private val later: DelayedJob? = null,
    /** Keep the front of a long sentence still until typing pauses. */
    holdFront: Boolean = false,
    /** A finger is on the delete key, so a hold may be about to start. */
    private val deleteKeyDown: () -> Boolean = { false },
    /** Tests raise it, so a busy machine does not change the row. */
    private val keyBudgetNs: Long = KEY_BUDGET_NS,
) {
    /** The row for the reading asked last changed. */
    var onUpdate: (SelectionResult) -> Unit = {}

    private val stable: StableFront? = if (holdFront) StableFront() else null

    /** Text before the caret when the last row was asked for. A pick is learned under it. */
    var context = ""
        private set

    /** [context] without the open bopomofo. */
    private var front = ""

    /** The full lookup came due while the finger was still on the delete key. */
    private var owed: (() -> Unit)? = null

    /** Whether words can be offered at all. */
    val ready: Boolean get() = decoder?.ready == true

    fun select(request: SelectionRequest): SelectionResult {
        later?.cancel()
        owed = null
        if (request.reading.isEmpty()) {
            clear()
            return SelectionResult(emptyList(), rankLocked = false)
        }
        val row = look(request)
        if (request.cause == Cause.DELETE && slips != null) {
            later?.arm(DELETE_SETTLE_MS) {
                val again = { onUpdate(look(SelectionRequest(request.reading, glide = request.glide))) }
                // A hold is about to start. The full lookup now would only delay its first repeat.
                if (deleteKeyDown()) owed = again else again()
            }
        } else if (stable != null) {
            later?.arm(FRONT_PAUSE_MS) { stable.settle()?.let { onUpdate(it) } }
        }
        return row
    }

    /**
     * How likely each glyph comes after [reading]. It is asked for at a touch, so it does not read the field again:
     * what was there at the last row still stands in front of the reading. With nothing open, [sent] is what this
     * keyboard wrote there last.
     */
    fun nextGlyphs(reading: List<SyllableReading>, sent: String): Map<Char, Float>? = attempt(null) {
        decoder?.takeIf { it.ready }?.nextGlyphs(reading, if (reading.isEmpty()) sent else front)
    }

    /** The first sentence is about to be sent, so it is the decoder's own from here on. */
    fun settle() {
        stable?.settle()?.let { onUpdate(it) }
    }

    /** The words changed under the reading that is open, so nothing of it is held any more. */
    fun forgetFront() {
        stable?.clear()
    }

    /** The finger left the delete key without holding it long enough to repeat. */
    fun deleteReleased() {
        val job = owed ?: return
        owed = null
        job()
    }

    /** The reading is gone or no longer shown: a pick, a commit, a held delete. Picks stay learned. */
    fun clear() {
        later?.cancel()
        owed = null
        decoder?.cancel()
        stable?.clear()
    }

    fun close() {
        clear()
        decoder?.close()
    }

    private fun look(request: SelectionRequest): SelectionResult {
        val row = decode(request)
        if (request.glide != null) {
            // Many syllables come at once, and they are only guesses. There is no front to keep still.
            stable?.clear()
            return row
        }
        return stable?.typed(request.reading, row) ?: row
    }

    private fun decode(request: SelectionRequest): SelectionResult {
        val reading = request.reading
        val before = textBefore()
        context = before
        front = withoutOpenReading(before, reading)
        val engine = decoder?.takeIf { it.ready } ?: return SelectionResult(listOf(literal(reading)), rankLocked = false)
        val started = if (request.startedNs == 0L) System.nanoTime() else request.startedNs
        val shorter by lazy(LazyThreadSafetyMode.NONE) { frontWords(engine, reading, before) }
        val decoded = attempt(Decoded(emptyList(), note = "miss")) {
            engine.decode(
                DecodeQuery(
                    reading = reading,
                    context = before,
                    learned = picks.recall(reading.joinToString("") { it.marked }, before),
                    slips = if (request.cause == Cause.DELETE || request.glide != null) null else attempt(null) { slips?.invoke(reading) },
                    glide = request.glide,
                    deadlineNs = started + keyBudgetNs,
                ),
            ) { better -> improve(row(request, better, shorter)) }
        }
        if (decoded.sentences.isEmpty()) {
            return SelectionResult(listOf(literal(reading)), rankLocked = true, reorder = decoded.note)
        }
        return row(request, decoded, shorter)
    }

    private fun improve(row: SelectionResult) {
        onUpdate(if (stable == null) row else stable.reordered(row) ?: return)
    }

    /** A decoder row the user picked. The next [select] for that reading after the same text prefers it. */
    fun remember(candidate: Candidate) {
        if (candidate.reading.isEmpty() || !mayLearn()) return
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

    private fun row(request: SelectionRequest, decoded: Decoded, shorter: List<Candidate>): SelectionResult {
        val reading = request.reading
        // Behind a glide the sentences differ in what was meant, which no word for the front could put right.
        val long = request.glide == null && reading.size >= LONG_READING_SYLLABLES && !isAbbreviated(reading.map { it.body })
        val sentences = if (long) decoded.sentences.take(LONG_SENTENCE_LIMIT) else decoded.sentences
        return SelectionResult(
            candidates = sentences.map { word(it.text, it.reading, reading.size) } +
                shorter +
                literal(reading),
            rankLocked = true,
            reorder = decoded.note,
            decoded = decoded.sentences,
        )
    }

    /** Words for the first syllables only, the longest first. Picking one leaves the rest open. */
    private fun frontWords(engine: Decoder, reading: List<SyllableReading>, context: String): List<Candidate> {
        val before = withoutOpenReading(context, reading)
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
        val text = reading.joinToString("") { it.shown }
        return word(text, text, reading.size).copy(literal = true)
    }

    private fun word(text: String, reading: String, span: Int) = Candidate(
        text = text,
        decoded = true,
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
