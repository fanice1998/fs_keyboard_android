package com.fskeyboard.ime.selection

import com.fskeyboard.ime.candidate.BopomofoChain
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.ConfusionModel
import com.fskeyboard.ime.keyboard.KeyArea
import com.fskeyboard.ime.keyboard.KeySlips
import com.fskeyboard.ime.keyboard.NearbyKey
import com.fskeyboard.ime.keyboard.SyllableTable
import com.fskeyboard.ime.keyboard.TouchModel
import com.fskeyboard.ime.keyboard.ZhuyinCorrector
import com.fskeyboard.ime.keyboard.ZhuyinLayout
import com.fskeyboard.ime.keyboard.ZhuyinTone
import java.io.File

/**
 * Measures any [Decoder] on sentence files (`text before|sentence|reading`), so two engines can be
 * compared on the same questions. It prints totals only: some files are private.
 */
internal object DecoderBenchmark {
    class Case(val before: String, val sentence: String, val reading: List<String>)

    /**
     * [open] drops every tone mark. [slips] also asks what the keys could mean with slips.
     * [PRESSED] is for files that have the pressed keys in one row: they are cut and repaired as on the keyboard.
     */
    enum class Mode(val open: Boolean, val slips: Boolean) {
        TONED(false, false),
        OPEN(true, false),
        TONED_NEIGHBOURS(false, true),
        OPEN_NEIGHBOURS(true, true),
        PRESSED(true, true),
    }

    class Score(val sentences: Int, val first: Int, val firstThree: Int, private val nanos: LongArray) {
        fun millis(share: Double): Double = if (nanos.isEmpty()) 0.0 else nanos[((nanos.size - 1) * share).toInt()] / 1e6

        override fun toString() = "n=$sentences first=$first firstThree=$firstThree p50=%.1fms p95=%.1fms".format(millis(0.5), millis(0.95))
    }

    fun load(file: File): List<Case> = file.readLines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { it.split('|') }
        .filter { it.size >= 3 && it[2].isNotBlank() }
        .map { Case(it[0], it[1], it[2].trim().split(Regex("\\s+"))) }

    /** Whole sentences with no deadline: the best the decoder can do. */
    fun accuracy(decoder: Decoder, cases: List<Case>, mode: Mode, syllables: SyllableTable? = null): Score {
        val finder = if (mode.slips) KeySlips(requireNotNull(syllables)) else null
        val repair = syllables?.let(::ZhuyinCorrector)
        val nanos = LongArray(cases.size)
        var first = 0
        var firstThree = 0
        for ((index, case) in cases.withIndex()) {
            val reading = if (mode == Mode.PRESSED) pressed(case.reading.joinToString(""), repair) else case.reading.map { typed(it, mode.open) }
            val query = DecodeQuery(reading, case.before, slips = finder?.read(reading, geometry))
            val start = System.nanoTime()
            val found = decoder.decode(query) {}.sentences
            nanos[index] = System.nanoTime() - start
            if (found.firstOrNull()?.text == case.sentence) first++
            if (found.take(3).any { it.text == case.sentence }) firstThree++
        }
        nanos.sort()
        return Score(cases.size, first, firstThree, nanos)
    }

    /**
     * What a phone does: every key asks again for all the glyphs so far, tones left out, and waits
     * at most [KEY_BUDGET_NS]. Only the times say something here.
     */
    fun typing(decoder: Decoder, cases: List<Case>): Score {
        val nanos = ArrayList<Long>()
        for (case in cases) {
            val whole = case.reading.map { typed(it, open = true) }
            for (last in whole.indices) for (glyphs in 1..whole[last].body.length) {
                val reading = whole.take(last) + SyllableReading(whole[last].body.take(glyphs), ZhuyinTone.NONE)
                val start = System.nanoTime()
                decoder.decode(DecodeQuery(reading, case.before, deadlineNs = start + KEY_BUDGET_NS)) {}
                nanos += System.nanoTime() - start
                decoder.cancel()
            }
        }
        return Score(cases.size, 0, 0, nanos.toLongArray().also { it.sort() })
    }

    private fun typed(syllable: String, open: Boolean): SyllableReading {
        val body = syllable.trim('ˊ', 'ˇ', 'ˋ', '˙')
        val tone = when {
            open -> ZhuyinTone.NONE
            'ˊ' in syllable -> ZhuyinTone.SECOND
            'ˇ' in syllable -> ZhuyinTone.THIRD
            'ˋ' in syllable -> ZhuyinTone.FOURTH
            '˙' in syllable -> ZhuyinTone.NEUTRAL
            else -> ZhuyinTone.LEVEL
        }
        return SyllableReading(body, tone, body.map(::touched))
    }

    private fun pressed(glyphs: String, repair: ZhuyinCorrector?): List<SyllableReading> {
        val chain = BopomofoChain()
        for (glyph in glyphs) chain.append(glyph, touched(glyph))
        val readings = chain.readings()
        return repair?.correct(readings, closeLast = false) ?: readings
    }

    private fun touched(glyph: Char) = TouchModel.withAdjacent(listOf(NearbyKey(glyph.toString(), 1f)), glyph.toString(), keys)

    /** The portrait layout: each row is shifted by a third of a key. */
    private val keys = ZhuyinLayout.rows.flatMapIndexed { row, line ->
        line.mapIndexed { column, key -> KeyArea(key.label, column + listOf(0f, 1f / 3, 2f / 3, 0f)[row] + 0.5f, row + 0.5f, 1f, 1f) }
    }
    private val geometry = ConfusionModel(keys)

    /** `syllables.tsv` then the sentence files. The decoder must be ready. */
    fun report(decoder: Decoder, syllables: File, files: List<File>) {
        val table = syllables.inputStream().use { SyllableTable.read(it) }
        for (file in files) {
            val cases = load(file)
            cases.take(5).forEach { accuracy(decoder, listOf(it), Mode.OPEN) }
            for (mode in Mode.entries - Mode.PRESSED) println("${file.name}\t$mode\t${accuracy(decoder, cases, mode, table)}")
            println("${file.name}\tTYPING\t${typing(decoder, cases.take(60))}")
        }
    }
}
