package com.fskeyboard.ime.candidate

import com.fskeyboard.ime.keyboard.ZhuyinTone
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Phase 5 check of the phase 4 prefix-key fix (`76c3016`).
 * Before that commit, `key.setLength(base)` ran once after the prefix loop, so
 * the next prefix was appended onto the previous one. 3–4 syllable words never
 * entered that loop.
 *
 * This rebuilds both key functions on one fixture and counts buckets and the
 * rows a lookup key holds. It does not change [PartialLexicon]. The fixture is
 * not the 356811-word table, and these counts are not emulator timings.
 */
class Phase5PrefixKeyCountTest {
    @Test
    fun prefixResetChangesWhichBucketsALookupHits() {
        val rows = fixture()
        val fixed = PartialLexicon.index(rows)
        val fixedSizes = bucketSizes(fixed)
        val before = sizes(rows, resetInsideLoop = false)
        val after = sizes(rows, resetInsideLoop = true)
        assertEquals(fixedSizes, after)

        val report = buildString {
            appendLine("fixture words=${rows.size} keys before=${before.size} after=${after.size}")
            for (query in QUERIES) {
                val key = query.joinToString("\u0001")
                val fromStartBefore = rowsFromStart(before, query)
                val fromStartAfter = rowsFromStart(after, query)
                val returned = fixed.candidates(query.map { SyllableReading(it, ZhuyinTone.NONE) }).size
                appendLine(
                    "query=$key bucketBefore=${before[key] ?: 0} bucketAfter=${after[key] ?: 0} " +
                        "fromStartBefore=$fromStartBefore fromStartAfter=$fromStartAfter candidatesAfter=$returned",
                )
            }
        }
        println(report)

        assertEquals(12, before.size)
        assertEquals(12, after.size)
        assertEquals(setOf("ㄓ", "ㄓㄨ", "ㄉ", "ㄉㄜ"), after.keys.filter { !it.contains('\u0001') }.toSet())

        assertEquals(0, before["ㄓㄨ"] ?: 0)
        assertEquals(40, after["ㄓㄨ"])
        assertEquals(40, fixed.candidates(reading("ㄓㄨ")).size)

        assertEquals(0, before["ㄉㄜ"] ?: 0)
        assertEquals(64, after["ㄉㄜ"])
        assertEquals(48, fixed.candidates(reading("ㄉㄜ")).size)

        // First letter only: both builds store this key.
        assertEquals(40, before["ㄓ"])
        assertEquals(40, after["ㄓ"])
        assertEquals(64, before["ㄉ"])
        assertEquals(64, after["ㄉ"])

        assertEquals(0, before[key("ㄋㄧ", "ㄏㄠ")] ?: 0)
        assertEquals(20, after[key("ㄋㄧ", "ㄏㄠ")])
        assertEquals(20, fixed.candidates(reading("ㄋㄧ", "ㄏㄠ")).size)

        assertEquals(0, before[key("ㄋㄧ", "ㄏ")] ?: 0)
        assertEquals(30, after[key("ㄋㄧ", "ㄏ")])
        assertEquals(30, fixed.candidates(reading("ㄋㄧ", "ㄏ")).size)

        // First letter of each syllable was already a real key before the fix.
        assertEquals(30, before[key("ㄋ", "ㄏ")])
        assertEquals(30, after[key("ㄋ", "ㄏ")])
        assertEquals(30, fixed.candidates(reading("ㄋ", "ㄏ")).size)

        val three = key("ㄏㄠ", "ㄎㄞ", "ㄒㄧㄣ")
        val four = key("ㄐㄧㄣ", "ㄊㄧㄢ", "ㄏㄠ", "ㄎㄞ")
        assertEquals(1, before[three])
        assertEquals(1, after[three])
        assertEquals(1, fixed.candidates(reading("ㄏㄠ", "ㄎㄞ", "ㄒㄧㄣ")).size)
        assertEquals(0, before[key("ㄏ", "ㄎ", "ㄒ")] ?: 0)
        assertEquals(0, after[key("ㄏ", "ㄎ", "ㄒ")] ?: 0)
        assertEquals(1, before[four])
        assertEquals(1, after[four])
        assertEquals(0, rowsFromStart(before, listOf("ㄏ", "ㄎ", "ㄒ")))
        assertEquals(0, rowsFromStart(after, listOf("ㄏ", "ㄎ", "ㄒ")))
    }

    private fun reading(vararg bodies: String): List<SyllableReading> {
        return bodies.map { SyllableReading(it, ZhuyinTone.NONE) }
    }

    private fun key(vararg bodies: String): String = bodies.joinToString("\u0001")

    /** Slots examined by `spansFromStart`: one bucket per length from the start. */
    private fun rowsFromStart(sizes: Map<String, Int>, bodies: List<String>): Int {
        var sum = 0
        for (length in 1..minOf(4, bodies.size)) {
            sum += sizes[bodies.take(length).joinToString("\u0001")] ?: 0
        }
        return sum
    }

    private fun fixture(): List<UnigramRow> {
        val rows = ArrayList<UnigramRow>()
        repeat(40) { index ->
            rows += UnigramRow.of(han(index), listOf("ㄓㄨˋ"), -0.2 - index * 0.001)
        }
        repeat(80) { index ->
            rows += UnigramRow.of(han(100 + index), listOf("ㄉㄜ˙"), -0.2 - index * 0.001)
        }
        repeat(20) { index ->
            rows += UnigramRow.of(
                han(200 + index) + han(300 + index),
                listOf("ㄋㄧˇ", "ㄏㄠˇ"),
                -0.2 - index * 0.001,
            )
        }
        repeat(10) { index ->
            rows += UnigramRow.of(
                han(400 + index) + han(500 + index),
                listOf("ㄋㄧˇ", "ㄏㄨˊ"),
                -0.2 - index * 0.001,
            )
        }
        rows += UnigramRow.of(
            han(600) + han(601) + han(602),
            listOf("ㄏㄠˇ", "ㄎㄞ", "ㄒㄧㄣ"),
            -0.3,
        )
        rows += UnigramRow.of(
            han(610) + han(611) + han(612) + han(613),
            listOf("ㄐㄧㄣ", "ㄊㄧㄢ", "ㄏㄠˇ", "ㄎㄞ"),
            -0.3,
        )
        return rows
    }

    private fun han(index: Int): String = Character.toString(0x4E00 + index)

    /**
     * Same cap as `PartialLexicon` (`PER_KEY` 64, penalty 2.0). [resetInsideLoop]
     * is the current `keysOf`. The other side is `76c3016`'s parent: `setLength`
     * after the prefix loop.
     */
    private fun sizes(rows: List<UnigramRow>, resetInsideLoop: Boolean): Map<String, Int> {
        val buckets = HashMap<String, Top>()
        for (row in rows) {
            val syllables = BopomofoOrder.decode(row.qstring) ?: error(row.text)
            for ((bucketKey, extra) in keysOf(syllables, resetInsideLoop)) {
                buckets.getOrPut(bucketKey) { Top() }.add(row.probability - extra * PENALTY)
            }
        }
        return buckets.mapValues { it.value.size }
    }

    private fun keysOf(syllables: List<SyllableReading>, resetInsideLoop: Boolean): List<Pair<String, Int>> {
        if (syllables.size > 2) {
            return listOf(syllables.joinToString("\u0001") { it.body } to 0)
        }
        val prefixes = syllables.map { syllable ->
            (1..syllable.body.length).map { length ->
                syllable.body.substring(0, length) to (syllable.body.length - length)
            }
        }
        val out = ArrayList<Pair<String, Int>>()
        val buffer = StringBuilder()
        fun walk(index: Int, extra: Int) {
            if (index == syllables.size) {
                out += buffer.toString() to extra
                return
            }
            val base = buffer.length
            for ((prefix, prefixExtra) in prefixes[index]) {
                if (index > 0) buffer.append('\u0001')
                buffer.append(prefix)
                walk(index + 1, extra + prefixExtra)
                if (resetInsideLoop) buffer.setLength(base)
            }
            if (!resetInsideLoop) buffer.setLength(base)
        }
        walk(0, 0)
        return out
    }

    @Suppress("UNCHECKED_CAST")
    private fun bucketSizes(lexicon: PartialLexicon): Map<String, Int> {
        val field = PartialLexicon::class.java.getDeclaredField("buckets")
        field.isAccessible = true
        val map = field.get(lexicon) as Map<String, List<*>>
        return map.mapValues { it.value.size }
    }

    private class Top {
        private val scores = ArrayList<Double>(PER_KEY)

        fun add(score: Double) {
            if (scores.size == PER_KEY) {
                var worst = 0
                for (index in 1 until scores.size) {
                    if (scores[index] < scores[worst]) worst = index
                }
                if (score <= scores[worst]) return
                scores[worst] = score
            } else {
                scores += score
            }
        }

        val size: Int get() = scores.size
    }

    companion object {
        private const val PER_KEY = 64
        private const val PENALTY = 2.0

        private val QUERIES = listOf(
            listOf("ㄓ"),
            listOf("ㄓㄨ"),
            listOf("ㄉ"),
            listOf("ㄉㄜ"),
            listOf("ㄋ", "ㄏ"),
            listOf("ㄋㄧ", "ㄏ"),
            listOf("ㄋㄧ", "ㄏㄠ"),
            listOf("ㄏ", "ㄎ", "ㄒ"),
            listOf("ㄏㄠ", "ㄎㄞ", "ㄒㄧㄣ"),
        )
    }
}
