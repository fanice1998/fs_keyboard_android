package com.fskeyboard.ime.keyboard

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.lingxi.isLoneInitial
import kotlin.math.log10

/**
 * Layer 1 of mistyped-key repair: a closed syllable that does not exist is retried with
 * one key swapped for a neighbouring key, and kept only when the swap is a legal syllable.
 * A legal reading is never touched.
 *
 * A syllable is closed once it has a tone, once another syllable follows it, or when the
 * caller converts ([correct] with `closeLast`). An illegal syllable that is followed by
 * another one first tries to join it, because a wrong key is often what split the two
 * (ㄅㄩ arrives as ㄅ | ㄩ).
 *
 * Score of a swap is log10(touch probability of the new key) + log10(syllable frequency).
 * A neighbour added at probability 0 by [TouchModel.withAdjacent] counts as [FLOOR].
 */
internal class ZhuyinCorrector(private val table: SyllableTable) {

    /** A one-key swap that gives a legal syllable. */
    data class Swap(val body: String, val score: Double)

    /**
     * Repaired [readings], or null when nothing changed. A reading's tone and its touch
     * information carry over; a joined reading keeps the later syllable's tone.
     */
    fun correct(readings: List<SyllableReading>, closeLast: Boolean): List<SyllableReading>? {
        if (readings.isEmpty()) return null
        val units = joinSplitLegal(readings)
        val out = ArrayList<SyllableReading>(units.size)
        var changed = false
        var index = 0
        while (index < units.size) {
            val unit = units[index]
            val last = index == units.lastIndex
            val closed = !last || closeLast || unit.tone.chosen
            if (!closed || table.isLegal(unit.body, unit.tone)) {
                out += unit
                index++
                continue
            }
            if (!last && unit.tone == ZhuyinTone.NONE && mayJoin(units, index)) {
                val next = units[index + 1]
                val joined = join(unit, next)
                val best = rank(joined).firstOrNull()
                if (best != null) {
                    out += joined.withBody(best.body)
                    changed = true
                    index += 2
                    continue
                }
            }
            // A lone 聲母 without a tone may stand for a whole word. The selection engine still tries
            // the neighbouring key, so the typed glyph is not rewritten here.
            val best = if (isLone(unit)) null else rank(unit).firstOrNull()
            if (best != null) {
                out += unit.withBody(best.body)
                changed = true
            } else {
                out += unit
            }
            index++
        }
        return if (changed) out else null
    }

    private fun isLone(unit: SyllableReading): Boolean =
        unit.tone == ZhuyinTone.NONE && isLoneInitial(unit.body)

    /**
     * Whether [units] at [index] and the one after it may be one syllable with a wrong key.
     * ㄅ | ㄩ is always tried: no syllable starts that way. ㄋ | ㄗ is either ㄋㄧ mistyped or two words
     * typed by their 聲母, so it is joined only when everything else on the row is a finished syllable.
     */
    private fun mayJoin(units: List<SyllableReading>, index: Int): Boolean {
        if (!isLone(units[index])) return true
        val next = units[index + 1]
        if (ZhuyinPhonology.classify(next.body[0]) != ZhuyinClass.INITIAL) return true
        if (units.size == 2 && !next.tone.chosen) return false
        return units.indices.all { it == index || it == index + 1 || table.isLegal(units[it].body, units[it].tone) }
    }

    /** Every legal one-key swap of [reading], best first. */
    fun rank(reading: SyllableReading): List<Swap> {
        val found = ArrayList<Swap>()
        val body = reading.body
        for (position in body.indices) {
            val glyph = body[position]
            for (near in reading.nearby.getOrNull(position).orEmpty()) {
                val other = near.label.singleOrNull() ?: continue
                if (other == glyph) continue
                val kind = ZhuyinPhonology.classify(other) ?: continue
                if (kind == ZhuyinClass.TONE) continue
                val swapped = body.substring(0, position) + other + body.substring(position + 1)
                val frequency = table.frequency(swapped, reading.tone)
                if (frequency <= 0.0) continue
                val touch = if (near.probability > 0f) near.probability.toDouble() else FLOOR
                found += Swap(swapped, log10(touch) + log10(frequency))
            }
        }
        found.sortByDescending { it.score }
        return found.distinctBy { it.body }
    }

    /**
     * Syllables the chain split only because phonology cannot extend one glyph into the next
     * (ㄚ + ㄧㄢ). Where the join is a legal syllable and the part alone is not, they are one.
     */
    private fun joinSplitLegal(readings: List<SyllableReading>): List<SyllableReading> {
        val out = ArrayList<SyllableReading>(readings.size)
        var index = 0
        while (index < readings.size) {
            var current = readings[index]
            while (index + 1 < readings.size &&
                current.tone == ZhuyinTone.NONE &&
                !table.isLegal(current.body, current.tone)
            ) {
                val joined = join(current, readings[index + 1])
                if (!table.isLegal(joined.body, joined.tone)) break
                current = joined
                index++
            }
            out += current
            index++
        }
        return out
    }

    private fun join(first: SyllableReading, second: SyllableReading): SyllableReading {
        return SyllableReading(
            body = first.body + second.body,
            tone = second.tone,
            nearby = padded(first) + padded(second),
        )
    }

    private fun padded(reading: SyllableReading): List<List<NearbyKey>> {
        return List(reading.body.length) { reading.nearby.getOrNull(it) ?: emptyList() }
    }

    companion object {
        /** Stand-in probability for a neighbour [TouchModel.withAdjacent] added at 0. */
        const val FLOOR = 0.02
    }
}
