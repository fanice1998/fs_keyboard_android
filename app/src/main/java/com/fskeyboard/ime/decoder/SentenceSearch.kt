package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading
import java.util.PriorityQueue

/** One word of a [Sentence]. [start] is its place in the reading, [syllables] what its keys were read as. */
internal class SentenceWord(val entry: Int, val start: Int, val text: String, val syllables: List<SyllableReading>)

/** A way to read the whole input. [score] is its ln probability, apart from a constant. [rare] ones stand behind the others. */
internal class Sentence(val words: List<SentenceWord>, val score: Float, val rare: Boolean = false) {
    val text: String = words.joinToString("") { it.text }

    /** What was typed, or with slips what was meant. */
    val syllables: List<SyllableReading> get() = words.flatMap { it.syllables }

    fun scored(score: Float) = Sentence(words, score, rare)
}

/**
 * The best sentences of a lattice. It walks back from the last syllable and always goes on with the
 * path whose total is best; what is left to the front is known exactly from [Column.best], so paths
 * come out best first and only few of them are looked at.
 */
internal class SentenceSearch(private val pack: WordPack) {
    /** Up to [limit] sentences with different texts. [Column.MARKED] gives those with a marked word in them. */
    fun best(columns: List<Column>, layer: Int, limit: Int): List<Sentence> {
        val open = PriorityQueue<Step>(64)
        val last = columns.last()
        for (word in last.order(layer).take(limit * ENDINGS_PER_SENTENCE)) open += Step(last, word, layer, 0f, null)
        val sentences = ArrayList<Sentence>(limit)
        val texts = HashSet<String>()
        var steps = 0
        while (sentences.size < limit && steps++ < MAX_STEPS) {
            val step = open.poll() ?: break
            if (step.column.starts[step.word] == 0) {
                val sentence = sentence(step)
                if (texts.add(sentence.text)) sentences += sentence
            } else {
                expand(step, columns[step.column.starts[step.word]], limit, open)
            }
        }
        return sentences
    }

    private fun expand(step: Step, before: Column, limit: Int, open: PriorityQueue<Step>) {
        if (step.layer == Column.PLAIN) {
            expand(step, before, Column.PLAIN, limit, open)
        } else {
            expand(step, before, Column.MARKED, limit, open)
            if (step.column.marked[step.word]) expand(step, before, Column.PLAIN, limit, open)
        }
    }

    private fun expand(step: Step, before: Column, layer: Int, limit: Int, open: PriorityQueue<Step>) {
        val column = step.column
        val head = column.linkHead[step.word]
        var link = head
        while (link >= 0) {
            val from = column.linkFrom[link]
            if (before.best[layer][from] > Column.NONE) {
                open += Step(before, from, layer, step.after + column.linkScore[link], step)
            }
            link = column.linkNext[link]
        }
        // Behind a word it was never seen with, only the score of the path so far tells paths apart.
        var added = 0
        for (from in before.order(layer)) {
            if (added == limit) break
            if (isLinked(column, head, from)) continue
            open += Step(before, from, layer, step.after + column.unlinked[step.word], step)
            added++
        }
    }

    private fun isLinked(column: Column, head: Int, from: Int): Boolean {
        var link = head
        while (link >= 0) {
            if (column.linkFrom[link] == from) return true
            link = column.linkNext[link]
        }
        return false
    }

    private fun sentence(first: Step): Sentence {
        val path = generateSequence(first) { it.next }.map { step ->
            val column = step.column
            SentenceWord(column.entries[step.word], column.starts[step.word], pack.words.text(column.words[step.word]), column.syllables(step.word))
        }
        val words = path.toList()
        return Sentence(words, first.total, words.any { pack.readings.isRare(it.entry) })
    }

    /** A path from [word] to the end of the reading. [after] is what comes behind [word]. */
    private class Step(val column: Column, val word: Int, val layer: Int, val after: Float, val next: Step?) : Comparable<Step> {
        val total: Float = column.best[layer][word] + after

        override fun compareTo(other: Step): Int = other.total.compareTo(total)
    }

    private companion object {
        /** Different cuts can give the same text, so more endings are kept than sentences asked for. */
        const val ENDINGS_PER_SENTENCE = 4

        /** A reading with very many cuts of the same text stops here with what was found. */
        const val MAX_STEPS = 4000
    }
}
