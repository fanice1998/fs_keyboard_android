package com.fskeyboard.ime.glide

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.selection.KeyReadings
import com.fskeyboard.ime.selection.KeySpan

/** The places of a glide. */
internal val KeyReadings.places: Int get() = ends.lastOrNull() ?: 0

/** The same ways, with the ends of [syllables] on the best way that reads them. Null when there is no such way. */
internal fun KeyReadings.cutInto(syllables: List<SyllableReading>): KeyReadings? {
    if (syllables.isEmpty()) return null
    // By syllable and place: the best cost of getting there, and where that syllable started.
    val best = Array(syllables.size + 1) { DoubleArray(places + 1) { Double.NEGATIVE_INFINITY } }
    val start = Array(syllables.size + 1) { IntArray(places + 1) }
    best[0][0] = 0.0
    syllables.forEachIndexed { at, wanted ->
        for (span in spans) {
            val before = best[at][span.from]
            if (before == Double.NEGATIVE_INFINITY) continue
            val cost = before + (span.syllables.firstOrNull { it.syllable.body == wanted.body } ?: continue).log
            if (cost > best[at + 1][span.until]) {
                best[at + 1][span.until] = cost
                start[at + 1][span.until] = span.from
            }
        }
    }
    if (best[syllables.size][places] == Double.NEGATIVE_INFINITY) return null
    val cuts = IntArray(syllables.size)
    var place = places
    for (at in syllables.size downTo 1) {
        cuts[at - 1] = place
        place = start[at][place]
    }
    return KeyReadings(cuts, spans)
}

/** Only the syllables [from] until [until] of [KeyReadings.ends], with places counted from there. Null when nothing is left. */
internal fun KeyReadings.part(from: Int, until: Int): KeyReadings? {
    if (from >= until) return null
    val first = if (from == 0) 0 else ends[from - 1]
    val last = ends[until - 1]
    return KeyReadings(
        IntArray(until - from) { ends[from + it] - first },
        spans.filter { it.from >= first && it.until <= last }.map { KeySpan(it.from - first, it.until - first, it.syllables) },
    )
}

/**
 * Fewer ways, for the thread that also has to answer keys: those on a way through the glide that is not much
 * worse than the best, and all that one of [sentences] takes.
 */
internal fun KeyReadings.keepFor(sentences: List<List<SyllableReading>>, margin: Double): KeyReadings {
    val used = HashSet<Triple<Int, Int, String>>()
    for (syllables in sentences) {
        val cut = cutInto(syllables) ?: continue
        syllables.forEachIndexed { at, syllable -> used += Triple(if (at == 0) 0 else cut.ends[at - 1], cut.ends[at], syllable.body) }
    }
    val before = DoubleArray(places + 1) { Double.NEGATIVE_INFINITY }
    val behind = DoubleArray(places + 1) { Double.NEGATIVE_INFINITY }
    before[0] = 0.0
    behind[places] = 0.0
    for (span in spans.sortedBy { it.from }) before[span.until] = maxOf(before[span.until], before[span.from] + span.best - ZhuyinGlide.PER_SYLLABLE)
    for (span in spans.sortedByDescending { it.until }) behind[span.from] = maxOf(behind[span.from], behind[span.until] + span.best - ZhuyinGlide.PER_SYLLABLE)
    val kept = spans.mapNotNull { span ->
        val rest = before[span.from] + behind[span.until] - ZhuyinGlide.PER_SYLLABLE - before[places]
        span.syllables.filter { rest + it.log > -margin || Triple(span.from, span.until, it.syllable.body) in used }
            .takeIf { it.isNotEmpty() }?.let { KeySpan(span.from, span.until, it) }
    }
    return KeyReadings(ends, kept)
}

private val KeySpan.best: Double get() = syllables.maxOf { it.log }
