package com.fskeyboard.ime.session

/**
 * What the field looks like after everything this keyboard wrote, and which of that the app has reported back.
 *
 * An app reports its caret and its composing text some time after a write, and a busy app does so after the next
 * key was typed. Such a report says how the field was, not how it is. Taken for the present it ends a word that is
 * still open, or puts its caret between two letters: delete then takes the text in front of the word instead of the
 * word, and letters land in the wrong place.
 *
 * All positions are absolute, as in [android.view.inputmethod.InputMethodManager.updateSelection].
 */
internal class FieldReports(private val clock: () -> Long = { System.nanoTime() / 1_000_000L }) {
    /** Caret and composing text. Without composing text both of its ends are -1. */
    data class Place(val start: Int, val end: Int, val wordStart: Int, val wordEnd: Int) {
        val composes: Boolean get() = wordStart >= 0
    }

    enum class Kind {
        /** From before a later write of ours. The field has moved on since. */
        PAST,

        /** What our last write leads to. */
        EXPECTED,

        /** Something we did not do: a touch in the text, or the app changed it. */
        NEWS,
    }

    private class Sent(val place: Place, val at: Long)

    /** Where the field is now if the app did what we asked. Null while that is not known. */
    var now: Place? = null
        private set

    private val sent = ArrayDeque<Sent>()

    /** Writes since [now] became unknown. */
    private var unseen = 0
    private var batches = 0

    /** The composing text in the last report. */
    private var seen: Place? = null

    /**
     * Whether this app keeps the composing text between two keys. Null until a report shows that it did.
     * False for good once it has ended one by itself.
     */
    var keepsWords: Boolean? = null
        private set

    /** After a report of [Kind.NEWS] that says no more than that the app ended the open word: where that is. */
    var endedWord: Place? = null
        private set

    /** Reports of our own writes are still on their way. */
    val behind: Boolean
        get() {
            dropOld()
            return sent.isNotEmpty() || unseen > 0
        }

    /** Whether the app may have ended the composing text without our knowing it yet. */
    val wordInDoubt: Boolean get() = now?.composes == true && (behind || seen == null || keepsWords != true)

    fun startInput(start: Int, end: Int) {
        sent.clear()
        unseen = 0
        batches = 0
        seen = null
        keepsWords = null
        now = if (start >= 0 && end >= 0) Place(minOf(start, end), maxOf(start, end), -1, -1) else null
        last = now
    }

    /** [length] characters took the place of the composing text, or else of the selection. */
    fun wrote(length: Int, composing: Boolean) = move {
        val from = if (it.composes) it.wordStart else it.start
        val to = from + length
        if (composing && length > 0) Place(to, to, from, to) else Place(to, to, -1, -1)
    }

    fun finished() = move { it.copy(wordStart = -1, wordEnd = -1) }

    /** Deleted around the caret. The composing text is left alone, as the editor does. */
    fun deleted(before: Int) = move {
        val from = if (it.composes) minOf(it.start, it.wordStart) else it.start
        val gone = before.coerceIn(0, from)
        if (it.composes) {
            Place(it.start - gone, it.end - gone, it.wordStart - gone, it.wordEnd - gone)
        } else {
            Place(it.start - gone, it.end - gone, -1, -1)
        }
    }

    /** The last write came [by] characters further back than it should have, behind text it was to replace. */
    fun wasBehind(by: Int) = move {
        val word = if (it.composes) by else 0
        Place(it.start + by, it.end + by, it.wordStart + word, it.wordEnd + word)
    }

    fun selected(start: Int, end: Int) = move { it.copy(start = minOf(start, end), end = maxOf(start, end)) }

    /** A key event, or a delete the app did in its own way. The next report tells what came of it. */
    fun unknown() {
        now = null
        unseen = 0
    }

    fun beginBatch() {
        batches++
    }

    /** The app reports a batch once, at its end. */
    fun endBatch() {
        batches = maxOf(0, batches - 1)
        if (batches == 0) note()
    }

    private inline fun move(next: (Place) -> Place) {
        val place = now
        if (place == null) {
            unseen++
            return
        }
        now = next(place)
        if (batches == 0) note()
    }

    /** What was reported or sent last, so that a write which changes nothing waits for no report. */
    private var last: Place? = null

    private fun note() {
        val place = now ?: return
        if (place == (sent.lastOrNull()?.place ?: last)) return
        sent.addLast(Sent(place, clock()))
        if (sent.size > MOST) sent.removeFirst()
    }

    fun reported(start: Int, end: Int, wordStart: Int, wordEnd: Int): Kind {
        dropOld()
        val word = wordStart in 0 until wordEnd
        val place = Place(
            minOf(start, end),
            maxOf(start, end),
            if (word) wordStart else -1,
            if (word) wordEnd else -1,
        )
        last = place
        val grown = seen?.let { word && it.wordStart == wordStart && it.wordEnd < wordEnd } == true
        if (grown && keepsWords == null) keepsWords = true
        endedWord = null
        val before = seen
        seen = place.takeIf { word }
        val at = sent.indexOfFirst { it.place == place }
        // An app that ends words by itself reports each of them twice, and the second can look like a later write.
        val again = at > 0 && keepsWords != true && !word && before?.start == place.start
        if (at >= 0 && !again) {
            repeat(at + 1) { sent.removeFirst() }
            return if (sent.isEmpty() && unseen == 0) Kind.EXPECTED else Kind.PAST
        }
        if (!word && place.start == place.end) {
            // The caret is where one of our words left it, but that is not composing text any more.
            val reported = before?.start == place.start
            val ended = if (reported) -1 else sent.indexOfFirst { it.place.composes && it.place.start == place.start }
            val open = now?.takeIf { it.composes }
            if (reported && (sent.isNotEmpty() || open != null) || ended >= 0 || open?.start == place.start) {
                keepsWords = false
                repeat(ended + 1) { sent.removeFirst() }
                // The writes since then did not count on it, see [wordInDoubt].
                if (sent.isNotEmpty() || unseen > 0) return Kind.PAST
                endedWord = open
            }
        }
        val same = place == now && sent.isEmpty()
        sent.clear()
        unseen = 0
        now = place
        return if (same) Kind.EXPECTED else Kind.NEWS
    }

    /** The app ended the composing text from [start] to [end], and the next write is to replace it even so. */
    fun keepWord(start: Int, end: Int) {
        now = now?.copy(wordStart = start, wordEnd = end)
    }

    /** An app that changed nothing in the end reports nothing, so waiting has an end. */
    private fun dropOld() {
        val limit = clock() - LONGEST_WAIT_MS
        while (sent.isNotEmpty() && sent.first().at < limit) last = sent.removeFirst().place
    }

    private companion object {
        const val LONGEST_WAIT_MS = 3_000L
        const val MOST = 64
    }
}
