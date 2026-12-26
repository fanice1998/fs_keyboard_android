package com.fskeyboard.ime.compose

/**
 * The last line written to the selection record, kept in memory only, so that deleting its tail
 * and typing the same zhuyin again can be written as one corrected line.
 * One syllable per character: [bodies] has the syllables without tone, [syllables] with tone.
 * [raw] is the line as the record holds it.
 */
internal class FixableLine(
    val context: String,
    val sentence: String,
    val syllables: List<String>,
    val bodies: List<String>,
    val first: String,
    val picks: Int,
    val raw: String,
)

/** What to write in place of the old line. */
internal class FixedLine(
    val context: String,
    val sentence: String,
    val zhuyin: String,
    val first: String,
    val picks: Int,
    val syllables: List<String>,
    val bodies: List<String>,
)

/**
 * Follows the delete key after a sent composition. Anything else that happens drops the text.
 * It is kept in memory only, and nothing else is observed.
 */
internal class SentText {
    /** The text sent last, while only deletes came after it. */
    var text: String? = null
        private set

    /** Characters deleted from the end of [text] so far. */
    var deleted = 0
        private set

    private var anchor = -1

    fun keep(next: String) {
        text = next
        deleted = 0
        anchor = -1
    }

    fun clear() {
        text = null
        deleted = 0
        anchor = -1
    }

    /** One character is about to be deleted before the caret. [last] is the character there. */
    fun noteDelete(last: Char?) {
        val held = text ?: return
        val index = held.length - 1 - deleted
        if (last == null || index < 0 || held[index] != last) {
            clear()
            return
        }
        deleted++
    }

    /** A cursor report from the editor. A composing span is ours; a moved or selecting caret is not. */
    fun noteCaret(start: Int, end: Int, composing: Boolean) {
        if (text == null || composing) return
        if (start != end) {
            clear()
            return
        }
        if (anchor < 0) {
            anchor = start + deleted
            return
        }
        if (start > anchor || start < anchor - deleted) clear()
    }
}

/** The last recorded line, as long as it can be corrected, see [SentText]. Nothing is written to disk here. */
internal class SelectionFix {
    private val sent = SentText()
    private var held: FixableLine? = null

    val line: FixableLine? get() = held.takeIf { sent.text != null }

    /** Characters deleted from the end of [line]'s sentence so far. */
    val deleted: Int get() = sent.deleted

    fun keep(next: FixableLine) {
        held = next
        sent.keep(next.sentence)
    }

    fun clear() {
        held = null
        sent.clear()
    }

    fun noteDelete(last: Char?) = sent.noteDelete(last)

    fun noteCaret(start: Int, end: Int, composing: Boolean) = sent.noteCaret(start, end, composing)

    /**
     * The corrected line when the new text has the same syllables (without tone) as the deleted tail.
     * [picks] is the new composition's own taps. Null when it is a rewrite, not a correction.
     */
    fun merge(sentence: String, syllables: List<String>, bodies: List<String>, picks: Int): FixedLine? {
        val old = line ?: return null
        val cut = deleted
        if (cut <= 0 || cut > old.sentence.length) return null
        if (sentence.length != cut || bodies.size != cut || syllables.size != cut) return null
        if (old.bodies.takeLast(cut) != bodies) return null
        val keptSyllables = old.syllables.dropLast(cut) + syllables
        return FixedLine(
            context = old.context,
            sentence = old.sentence.dropLast(cut) + sentence,
            zhuyin = keptSyllables.joinToString(" "),
            first = old.first,
            picks = old.picks + picks + 1,
            syllables = keptSyllables,
            bodies = old.bodies.dropLast(cut) + bodies,
        )
    }
}
