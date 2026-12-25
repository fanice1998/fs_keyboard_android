package com.fskeyboard.ime.compose

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.glide.part
import com.fskeyboard.ime.selection.KeyReadings
import com.fskeyboard.ime.selection.KeySpan

/**
 * Which of the typed syllables come from glides, and what else those can stand for. An edit takes the
 * syllables it changes out, and a tone mark is no change: it says more about the same syllable.
 */
internal class GlidedParts {
    /** [ways] has one end for each syllable from [at] on. */
    class Part(val at: Int, val ways: KeyReadings) {
        val until: Int get() = at + ways.ends.size
    }

    /** In order, without overlaps. */
    var parts: List<Part> = emptyList()
        private set

    val isEmpty: Boolean get() = parts.isEmpty()

    fun covers(syllable: Int): Boolean = parts.any { syllable >= it.at && syllable < it.until }

    /** The syllables from [at] on that were just put in come from one glide. */
    fun add(at: Int, ways: KeyReadings) {
        parts = (parts + Part(at, ways)).sortedBy { it.at }
    }

    /** The typed syllables changed. What is the same at the front and at the end stays. */
    fun edited(before: List<SyllableReading>, after: List<SyllableReading>) {
        val most = minOf(before.size, after.size)
        var front = 0
        while (front < most && before[front].body == after[front].body) front++
        var end = 0
        while (end < most - front && before[before.size - 1 - end].body == after[after.size - 1 - end].body) end++
        val behind = before.size - end
        parts = parts.flatMap { part ->
            listOfNotNull(
                part.cut(0, front, 0),
                part.cut(behind, before.size, after.size - before.size),
            )
        }
    }

    private fun Part.cut(from: Int, until: Int, shift: Int): Part? {
        val first = maxOf(at, from)
        val last = minOf(this.until, until)
        val ways = if (first < last) ways.part(first - at, last - at) else null
        return ways?.let { Part(first + shift, it) }
    }
}

/** Puts typed syllables and glides behind each other as one [KeyReadings]. A typed syllable takes one place. */
internal class GlideJoin {
    private val ends = ArrayList<Int>()
    private val spans = ArrayList<KeySpan>()
    private val place: Int get() = ends.lastOrNull() ?: 0

    fun typed(count: Int) = repeat(count) { ends += place + 1 }

    /** [syllables] are the ones shown for [ways]. Where one has a tone, everything that ends there has it. */
    fun glided(syllables: List<SyllableReading>, ways: KeyReadings) {
        val start = place
        val tones = HashMap<Int, SyllableReading>()
        syllables.forEachIndexed { at, syllable -> if (syllable.tone.chosen) tones[ways.ends[at]] = syllable }
        for (span in ways.spans) {
            val tone = tones[span.until]?.tone
            val said = if (tone == null) span.syllables else span.syllables.map { it.copy(syllable = SyllableReading(it.syllable.body, tone)) }
            spans += KeySpan(span.from + start, span.until + start, said)
        }
        ways.ends.forEach { ends += start + it }
    }

    fun joined() = KeyReadings(ends.toIntArray(), spans)
}
