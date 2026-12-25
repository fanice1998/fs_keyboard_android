package com.fskeyboard.ime.selection

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.isLoneInitial

/** The last syllables of a reading may change on every key: the newest word is still being typed. */
internal const val FRONT_FREE_SYLLABLES = 2

/** In shorter readings no syllable is finished yet. */
internal const val FRONT_MIN_SYLLABLES = 2

/**
 * How much better, in ln score, another sentence must be before a character that is finished changes. More of it
 * changes less, but wrong characters stay longer: with 8 clearly more of them than with 4.
 */
internal const val TAIL_MARGIN = 4f

/** How long after the last key the engine's own answer replaces a held one. */
internal const val FRONT_PAUSE_MS = 300L

/**
 * Keeps a sentence still while it is typed.
 *
 * A selection engine decides the whole sentence again on every key. A half-typed syllable (ㄅㄧ on the
 * way to ㄅㄧㄢ) reads as another word, so characters far to the left flip and flip back. This sits
 * between the engine's row and the screen:
 * - The last [FRONT_FREE_SYLLABLES] characters follow the engine on every key. One of a syllable that is finished
 *   changes only for a sentence that is better by [TAIL_MARGIN] than the best one that keeps it, so two that are
 *   about as good do not take turns.
 * - The characters before them stay as shown, until the engine's answers for two finished syllables
 *   in a row agree on something else.
 * - When typing pauses ([settle]) the engine's own row is shown.
 *
 * It reads ranked rows, and only compares scores of one answer, so any [Decoder] can stand
 * behind it. Without scores the tail simply follows. It holds no timer and no thread: the caller runs
 * everything on the main thread and calls [settle] after [FRONT_PAUSE_MS] without a key, or before it
 * sends the first sentence.
 */
internal class StableFront {
    private var reading: List<SyllableReading> = emptyList()

    /** The first whole sentence on screen for [reading]. Empty when the row had none. */
    private var shown = ""

    /** The engine's newest row for [reading], untouched, and its first whole sentence. */
    private var latest: SelectionResult? = null
    private var best = ""

    /** The engine's last sentence for the reading one syllable shorter than [reading]. */
    private var before = ""

    /** Typing paused on [reading], so the engine's row is shown as it is. */
    private var settled = false

    /** The front in force for [reading]; a background reorder of the same reading keeps it. */
    private var front = ""

    /** The finished characters behind [front]. They stay unless another sentence is clearly better. */
    private var tail = ""

    /** The row on screen. */
    private var onScreen: SelectionResult? = null

    /** A pick, a commit or a clear: the next row starts fresh. */
    fun clear() {
        reading = emptyList()
        shown = ""
        latest = null
        best = ""
        before = ""
        settled = false
        free()
        onScreen = null
    }

    private fun free() {
        front = ""
        tail = ""
    }

    /** The engine's row for a key. The same reading asked again is a redo after a pause, and is not held. */
    fun typed(next: List<SyllableReading>, result: SelectionResult): SelectionResult {
        if (!holds(next)) {
            clear()
            return remember(next, result, result)
        }
        if (next == reading) {
            settled = true
            free()
            return remember(next, result, result)
        }
        var same = 0
        while (same < reading.size && same < next.size && reading[same] == next[same]) same++
        val kept = shown.first(same)
        front = kept.first(next.size - FRONT_FREE_SYLLABLES)
        tail = kept.substring(front.length)
        if (next.size > reading.size) {
            // [best] is the engine's last word on a syllable that is finished now.
            val wanted = best.first(front.length())
            if (wanted.length() == front.length() && before.startsWith(wanted)) front = wanted
            before = best
        } else if (next.size < reading.size) {
            before = ""
        }
        settled = false
        return remember(next, result, hold(result, next))
    }

    /** A background reorder for the reading still on screen. Null when the row does not change. */
    fun reordered(result: SelectionResult): SelectionResult? {
        val old = onScreen ?: return result
        val row = hold(result, reading)
        remember(reading, result, row)
        return if (row.candidates == old.candidates) null else row
    }

    /** Typing paused. The engine's own row, or null when it is what the screen already shows. */
    fun settle(): SelectionResult? {
        val result = latest ?: return null
        if (settled || front.isEmpty() && tail.isEmpty()) return null
        settled = true
        free()
        if (best == shown || best.isEmpty()) return null
        return remember(reading, result, withSecond(result, shown))
    }

    private fun remember(next: List<SyllableReading>, raw: SelectionResult, row: SelectionResult): SelectionResult {
        reading = next
        latest = raw
        best = raw.sentence(next.size)
        shown = row.sentence(next.size)
        onScreen = row
        return row
    }

    private fun holds(next: List<SyllableReading>): Boolean {
        if (next.size < FRONT_MIN_SYLLABLES) return false
        return next.dropLast(1).none { isLoneInitial(it.body) }
    }

    /**
     * [result] with a sentence that starts with the characters to keep first. The engine's best sentence with
     * them moves up; when it has none, its best sentence gets them written over it.
     * Every sentence of the engine that still fits the row stays behind it.
     */
    private fun hold(result: SelectionResult, next: List<SyllableReading>): SelectionResult {
        val size = next.size
        val sentences = result.candidates.filter { it.isSentence(size) }
        val first = sentences.firstOrNull() ?: return result
        if (first !== result.lead(size)) return result
        val kept = kept(result, size)
        if (first.text.startsWith(kept)) return result
        val match = sentences.firstOrNull { it.text.startsWith(kept) }
        val found = if (match == null) result.decoded.firstOrNull { it.startsWith(kept, size) } else null
        val lead = match ?: first.copy(
            text = found?.text ?: (kept + first.text.substring(first.text.offsetByCodePoints(0, kept.length()))),
            reading = found?.reading ?: next.joinToString("") { it.marked },
        )
        val order = listOf(lead) + sentences.filter { it !== match }.sortedBy { !it.text.startsWith(kept) }
        return result.withSentences(order.take(maxOf(sentences.size, 2)), size)
    }

    /** [front], and [tail] too while no sentence is clearly better than the best that has both. */
    private fun kept(result: SelectionResult, size: Int): String {
        if (tail.isEmpty()) return front
        val both = front + tail
        val best = result.decoded.firstOrNull { it.startsWith(front, size) }?.score ?: return front
        val same = result.decoded.firstOrNull { it.startsWith(both, size) }?.score ?: return front
        return if (best - same < TAIL_MARGIN) both else front
    }

    private fun DecodedWord.startsWith(start: String, size: Int) = text.startsWith(start) && text.length() == size

    /** [result] with [text], the sentence the user was just reading, right behind the first one. */
    private fun withSecond(result: SelectionResult, text: String): SelectionResult {
        val size = reading.size
        val sentences = result.candidates.filter { it.isSentence(size) }
        val first = sentences.firstOrNull() ?: return result
        if (text.isEmpty() || first.text == text) return result
        val second = sentences.firstOrNull { it.text == text }
            ?: first.copy(text = text, reading = reading.joinToString("") { it.marked })
        return result.withSentences(listOf(first, second) + sentences.drop(1).filter { it.text != text }, size)
    }

    /** The sentences replaced by [order]. */
    private fun SelectionResult.withSentences(order: List<Candidate>, size: Int): SelectionResult =
        copy(candidates = order + candidates.filter { !it.isSentence(size) })

    private fun SelectionResult.sentence(size: Int): String = lead(size)?.takeIf { it.isSentence(size) }?.text.orEmpty()

    /**
     * What the engine thinks of first for the whole reading. With a key too many or too few it can have more or fewer
     * characters than syllables. Then there is no telling which of them is the front, so nothing is held.
     */
    private fun SelectionResult.lead(size: Int): Candidate? = candidates.firstOrNull { !it.literal && it.span == size }

    /** One character per typed syllable, from the whole reading. */
    private fun Candidate.isSentence(size: Int): Boolean =
        !literal && span == size && text.length() == size

    private fun String.length(): Int = codePointCount(0, length)

    private fun String.first(count: Int): String =
        if (count <= 0) "" else if (count >= length()) this else substring(0, offsetByCodePoints(0, count))
}
