package com.fskeyboard.ime.selection

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.SyllableReading

/** The last syllables of a reading may always change: the newest word is still being typed. */
internal const val FRONT_FREE_SYLLABLES = 2

/** Shorter readings have no front. */
internal const val FRONT_MIN_SYLLABLES = FRONT_FREE_SYLLABLES + 1

/** How long after the last key the engine's own answer replaces a held one. */
internal const val FRONT_PAUSE_MS = 300L

/** 聲母 that are no syllable by themselves. A reading with one before its end is typed by 聲母 only. */
private const val LONE_INITIALS = "ㄅㄆㄇㄈㄉㄊㄋㄌㄍㄎㄏㄐㄑㄒ"

/**
 * Keeps the front of a long sentence still while it is typed.
 *
 * A selection engine decides the whole sentence again on every key. A half-typed syllable (ㄅㄧ on the
 * way to ㄅㄧㄢ) reads as another word, so characters far to the left flip and flip back. This sits
 * between the engine's row and the screen:
 * - The last [FRONT_FREE_SYLLABLES] characters follow the engine on every key.
 * - The characters before them stay as shown, until the engine's answers for two finished syllables
 *   in a row agree on something else.
 * - When typing pauses ([settle]) the engine's own row is shown.
 *
 * It reads only ranked [Candidate] rows, never engine scores, so any [SelectionEngine] can stand
 * behind it. It holds no timer and no thread: the caller runs everything on the main thread and
 * calls [settle] after [FRONT_PAUSE_MS] without a key. What is on screen is what gets committed.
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

    /** A pick, a commit or a clear: the next row starts fresh. */
    fun clear() {
        reading = emptyList()
        shown = ""
        latest = null
        best = ""
        before = ""
        settled = false
        front = ""
    }

    /** The engine's row for a key. The same reading asked again is a redo after a pause, and is not held. */
    fun typed(next: List<SyllableReading>, result: SelectionResult): SelectionResult {
        if (!holds(next)) {
            clear()
            return remember(next, result, result)
        }
        if (next == reading) {
            settled = true
            front = ""
            return remember(next, result, result)
        }
        var same = 0
        while (same < reading.size && same < next.size && reading[same] == next[same]) same++
        val held = minOf(same, next.size - FRONT_FREE_SYLLABLES)
        front = if (shown.isEmpty()) "" else shown.first(held)
        if (next.size > reading.size) {
            // [best] is the engine's last word on a syllable that is finished now.
            val wanted = best.first(front.length())
            if (wanted.length() == front.length() && before.startsWith(wanted)) front = wanted
            before = best
        } else if (next.size < reading.size) {
            before = ""
        }
        settled = false
        return remember(next, result, hold(result, next, front))
    }

    /** A background reorder for the reading still on screen. Null when the row does not change. */
    fun reordered(result: SelectionResult): SelectionResult? {
        val old = latest ?: return result
        val row = if (settled || front.isEmpty()) result else hold(result, reading, front)
        val previous = if (settled || front.isEmpty()) old else hold(old, reading, front)
        remember(reading, result, row)
        return if (row.candidates == previous.candidates && row.hint == previous.hint) null else row
    }

    /** Typing paused. The engine's own row, or null when it is what the screen already shows. */
    fun settle(): SelectionResult? {
        val result = latest ?: return null
        if (settled || front.isEmpty()) return null
        settled = true
        front = ""
        if (best == shown || best.isEmpty()) return null
        val row = withSecond(result, shown)
        shown = best
        return row
    }

    private fun remember(next: List<SyllableReading>, raw: SelectionResult, row: SelectionResult): SelectionResult {
        reading = next
        latest = raw
        best = raw.sentence(next.size)
        shown = row.sentence(next.size)
        return row
    }

    private fun holds(next: List<SyllableReading>): Boolean {
        if (next.size < FRONT_MIN_SYLLABLES) return false
        return next.dropLast(1).none { it.body.length == 1 && it.body[0] in LONE_INITIALS }
    }

    /**
     * [result] with a sentence that starts with [front] first. The engine's best sentence with that
     * front moves up; when the row has none, its best sentence gets the front written over it.
     * Every sentence of the engine that still fits the row stays behind it.
     */
    private fun hold(result: SelectionResult, next: List<SyllableReading>, front: String): SelectionResult {
        val size = next.size
        val sentences = result.candidates.filter { it.isSentence(size) }
        val first = sentences.firstOrNull() ?: return result
        if (front.isEmpty() || first.text.startsWith(front)) return result
        val match = sentences.firstOrNull { it.text.startsWith(front) }
        val lead = match ?: first.copy(
            text = front + first.text.substring(first.text.offsetByCodePoints(0, front.length())),
            reading = next.joinToString("") { it.body + it.tone.mark },
        )
        val order = listOf(lead) + sentences.filter { it !== match }.sortedBy { !it.text.startsWith(front) }
        return result.withSentences(order.take(maxOf(sentences.size, 2)), size)
    }

    /** [result] with [text], the sentence the user was just reading, right behind the first one. */
    private fun withSecond(result: SelectionResult, text: String): SelectionResult {
        val size = reading.size
        val sentences = result.candidates.filter { it.isSentence(size) }
        val first = sentences.firstOrNull() ?: return result
        if (text.isEmpty() || first.text == text) return result
        val second = sentences.firstOrNull { it.text == text }
            ?: first.copy(text = text, reading = reading.joinToString("") { it.body + it.tone.mark })
        return result.withSentences(listOf(first, second) + sentences.drop(1).filter { it.text != text }, size)
    }

    /** The sentences replaced by [order]. A prediction that does not continue the new first one is dropped. */
    private fun SelectionResult.withSentences(order: List<Candidate>, size: Int): SelectionResult {
        val rest = candidates.filter { !it.isSentence(size) }
        val lead = order.first().text
        val predictions = rest.filter { it.completion && it.text.startsWith(lead) }
        val others = rest.filter { !it.completion }
        val dropped = rest.size != predictions.size + others.size
        return copy(candidates = predictions + order + others, hint = if (dropped) "" else hint)
    }

    private fun SelectionResult.sentence(size: Int): String =
        candidates.firstOrNull { it.isSentence(size) }?.text.orEmpty()

    /** One character per typed syllable, from the whole reading. */
    private fun Candidate.isSentence(size: Int): Boolean =
        !completion && !literal && span == size && text.length() == size

    private fun String.length(): Int = codePointCount(0, length)

    private fun String.first(count: Int): String =
        if (count <= 0) "" else if (count >= length()) this else substring(0, offsetByCodePoints(0, count))
}
