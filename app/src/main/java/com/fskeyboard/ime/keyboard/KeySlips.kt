package com.fskeyboard.ime.keyboard

import com.fskeyboard.ime.candidate.PressedKey
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.selection.KeyReadings
import com.fskeyboard.ime.selection.KeySpan
import com.fskeyboard.ime.selection.SyllableAlt

/**
 * Layer 3 of mistyped-key repair: what the pressed keys stand for when the finger slipped.
 *
 * Every run of up to [LONGEST] keys is compared with every syllable there is. A slip is a neighbouring
 * key, a key too many, a key too few, or two keys in the wrong order, each at a cost, and tone keys
 * slip like the others. So it does not matter how the keys were cut into syllables while typing: ㄍㄧㄣ
 * can be ㄐㄧㄣ although ㄍ and ㄧ never stand together. Which of the syllables make a sentence is for the word
 * engine to say.
 */
internal class KeySlips(private val table: SyllableTable, private val costs: SlipCosts = SlipCosts()) {
    private class Target(val syllable: SyllableReading, val glyphs: IntArray)

    private val open = table.tonelessSyllables.map { target(it, ZhuyinTone.NONE) }
    private val toned = ZhuyinTone.entries.filter { it.chosen }.associateWith { tone ->
        table.tonelessSyllables.filter { table.isLegal(it, tone) }.map { target(it, tone) }
    }

    /** Runs seen lately, by their keys. Most of a reading stays the same from key to key. */
    private val known = object : LinkedHashMap<String, List<SyllableAlt>>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<SyllableAlt>>) = size > REMEMBERED
    }
    private var knownFor: ConfusionModel? = null
    private var swaps = FloatArray(0)
    private val work = Array(LONGEST + 1) { FloatArray(MOST_GLYPHS + 1) }

    /** Null when no key came from a touch: a slip is only possible on glass. */
    fun read(readings: List<SyllableReading>, model: ConfusionModel): KeyReadings? {
        val keys = readings.flatMap { it.keys }
        if (keys.none { it.nearby.isNotEmpty() } || keys.any { codeOf(it.glyph) < 0 }) return null
        if (model !== knownFor) {
            known.clear()
            knownFor = model
            swaps = swapCosts(model)
        }
        var end = 0
        val ends = IntArray(readings.size) { at -> (end + readings[at].keys.size).also { end = it } }
        val tones = readings.any { it.tone.chosen }
        val spans = ArrayList<KeySpan>()
        for (until in 1..keys.size) {
            for (from in maxOf(0, until - LONGEST) until until) {
                val run = keys.subList(from, until)
                val found = known.getOrPut(run.glyphs() + if (tones) "+" else "") { syllables(run, tones) }
                if (found.isNotEmpty()) spans += KeySpan(from, until, found)
            }
        }
        return if (spans.isEmpty()) null else KeyReadings(ends, spans, model.habits)
    }

    private fun syllables(keys: List<PressedKey>, tones: Boolean): List<SyllableAlt> {
        val typed = IntArray(keys.size) { codeOf(keys[it].glyph) }
        val found = ArrayList<SyllableAlt>()
        compare(typed, typed.size, open, 0f, found)
        // A tone counts where it was typed. Someone who types tones may also have missed one by a key.
        val last = typed.last()
        for ((tone, targets) in toned) {
            val meant = codeOf(tone.mark.firstOrNull() ?: PressedKey.LEVEL_KEY)
            val cost = if (meant == last) 0f else if (tones) swap(meant, last) else Float.NEGATIVE_INFINITY
            if (cost > costs.least) compare(typed, typed.size - 1, targets, cost, found)
        }
        found.sortByDescending { it.log }
        return if (found.size > MOST_SYLLABLES) found.subList(0, MOST_SYLLABLES).toList() else found
    }

    private fun compare(typed: IntArray, length: Int, targets: List<Target>, start: Float, found: MutableList<SyllableAlt>) {
        if (length == 0) return
        for (target in targets) {
            if (length - target.glyphs.size !in -MOST_MISSING..MOST_EXTRA) continue
            val cost = start + distance(typed, length, target.glyphs)
            if (cost > costs.least) found += SyllableAlt(target.syllable, cost.toDouble())
        }
    }

    /** ln cost of the cheapest slips that turn [glyphs] into the first [length] keys of [typed]. */
    private fun distance(typed: IntArray, length: Int, glyphs: IntArray): Float {
        work[0][0] = 0f
        for (g in 1..glyphs.size) work[0][g] = work[0][g - 1] + costs.missing
        for (k in 1..length) {
            val key = typed[k - 1]
            var row = Float.NEGATIVE_INFINITY
            for (g in 0..glyphs.size) {
                var best = work[k - 1][g] + extra(typed, k - 1, length)
                if (g > 0) {
                    best = maxOf(best, work[k - 1][g - 1] + swap(glyphs[g - 1], key), work[k][g - 1] + costs.missing)
                    if (g > 1 && k > 1 && glyphs[g - 1] == typed[k - 2] && glyphs[g - 2] == key) {
                        best = maxOf(best, work[k - 2][g - 2] + costs.order)
                    }
                }
                work[k][g] = best
                row = maxOf(row, best)
            }
            if (row <= costs.least) return Float.NEGATIVE_INFINITY
        }
        return work[length][glyphs.size]
    }

    /** A finger that hits two keys at once hits neighbours. */
    private fun extra(typed: IntArray, at: Int, length: Int): Float {
        val beside = at > 0 && swap(typed[at - 1], typed[at]) > Float.NEGATIVE_INFINITY ||
            at + 1 < length && swap(typed[at + 1], typed[at]) > Float.NEGATIVE_INFINITY
        return if (beside) costs.extraBeside else costs.extra
    }

    private fun swap(meant: Int, typed: Int): Float = swaps[meant * KEYS.length + typed]

    private fun swapCosts(model: ConfusionModel) = FloatArray(KEYS.length * KEYS.length) { at ->
        val meant = KEYS[at / KEYS.length]
        val typed = KEYS[at % KEYS.length]
        if (meant == typed) 0f else (costs.swap * model.logScore(meant.toString(), typed.toString())).toFloat()
    }

    private fun target(body: String, tone: ZhuyinTone) =
        Target(SyllableReading(body, tone), IntArray(body.length) { codeOf(body[it]) })

    private fun List<PressedKey>.glyphs() = String(CharArray(size) { this[it].glyph })

    private companion object {
        const val KEYS = "ㄅㄆㄇㄈㄉㄊㄋㄌㄍㄎㄏㄐㄑㄒㄓㄔㄕㄖㄗㄘㄙㄧㄨㄩㄚㄛㄜㄝㄞㄟㄠㄡㄢㄣㄤㄥㄦˊˇˋ˙ "

        fun codeOf(glyph: Char): Int = KEYS.indexOf(glyph)

        /** Three glyphs, a tone and one key too many. */
        const val LONGEST = 5
        const val MOST_GLYPHS = 4
        const val MOST_MISSING = 1
        const val MOST_EXTRA = 2

        /** Most syllables kept for one run of keys. */
        const val MOST_SYLLABLES = 16
        const val REMEMBERED = 512
    }
}

/**
 * ln costs of the slips [KeySlips] knows. Swept together with the margins of the word engine on public sentences with
 * made-up slips of each kind, see docs/perf/selection-baseline.md.
 */
internal class SlipCosts(
    /** Weight of [ConfusionModel.logScore] for a neighbouring key. */
    val swap: Double = 2.0,
    val missing: Float = -5f,
    val extra: Float = -9f,
    /** A key too many right beside the one before or after it. */
    val extraBeside: Float = -7f,
    val order: Float = -4f,
    /** Costs at or below this are not tried. */
    val least: Float = -10f,
)
