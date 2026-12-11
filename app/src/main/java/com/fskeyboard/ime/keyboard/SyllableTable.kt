package com.fskeyboard.ime.keyboard

import java.io.InputStream

/**
 * Legal bopomofo syllables and how often each is used, from `assets/zhuyin/syllables.tsv`
 * (built by tools/build-syllables.py from McBopomofo's single-character rows, MIT).
 *
 * A syllable with no tone mark in the table is 平聲. A reading whose tone is still
 * [ZhuyinTone.NONE] is legal when any tone of that body exists.
 */
internal class SyllableTable(toned: Map<String, Double>) {
    private val frequencies: Map<String, Double> = toned
    private val toneless: Map<String, Double>

    init {
        val sums = HashMap<String, Double>()
        for ((syllable, frequency) in toned) {
            val body = syllable.trimEnd { it in MARKS }
            sums[body] = (sums[body] ?: 0.0) + frequency
        }
        toneless = sums
    }

    val tonedSyllables: Set<String> get() = frequencies.keys
    val tonelessSyllables: Set<String> get() = toneless.keys

    /** Usage of [body] under [tone]; 0 when it is not a legal syllable. */
    fun frequency(body: String, tone: ZhuyinTone): Double {
        return if (tone == ZhuyinTone.NONE) toneless[body] ?: 0.0 else frequencies[body + tone.mark] ?: 0.0
    }

    fun isLegal(body: String, tone: ZhuyinTone): Boolean = frequency(body, tone) > 0.0

    companion object {
        const val ASSET = "zhuyin/syllables.tsv"
        private const val MARKS = "ˊˇˋ˙"

        fun parse(lines: Sequence<String>): SyllableTable {
            val rows = HashMap<String, Double>()
            for (line in lines) {
                if (line.isEmpty() || line[0] == '#') continue
                val tab = line.indexOf('\t')
                if (tab <= 0) continue
                val frequency = line.substring(tab + 1).trim().toDoubleOrNull() ?: continue
                if (frequency > 0.0) rows[line.substring(0, tab)] = frequency
            }
            return SyllableTable(rows)
        }

        fun read(stream: InputStream): SyllableTable {
            return stream.bufferedReader(Charsets.UTF_8).use { parse(it.lineSequence()) }
        }
    }
}
