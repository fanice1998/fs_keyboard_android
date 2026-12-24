package com.fskeyboard.ime.lingxi

import com.fskeyboard.ime.selection.Decoder
import com.fskeyboard.ime.selection.DecoderContract
import kotlin.math.log10
import kotlin.math.roundToInt

internal class LingxiDecoderContractTest : DecoderContract() {
    override fun decoder(words: Words): Decoder {
        val syllables = words.words.flatMap { it.reading.split(' ') }.distinct().sorted()
        val rows = words.words.map { word ->
            LexiconRow(
                word.reading.split(' ').map { syllables.indexOf(it) }.toIntArray(),
                word.text,
                word.prior.toFloat(),
                (if (word.rare) 2 else 0) or (if (word.supplement) LINGXI_SUPPLEMENT_FLAG else 0),
            )
        }
        val slot = LingxiSlot()
        slot.engine = LingxiEngine(LingxiTables(decodeLexicon(encodeLexicon(syllables, rows)), lm(words), LingxiCensus(1, 1, 1, 1, 1, 1)), null)
        return LingxiDecoder(slot)
    }

    private fun lm(words: Words): LingxiLm {
        val known = (words.single.keys + words.pairs.keys.flatMap { it.toList() }).distinct()
            .sortedWith { a, b -> java.util.Arrays.compareUnsigned(a.toByteArray(), b.toByteArray()) }
        val id = known.withIndex().associate { it.value to it.index }
        val text = known.map { it.toByteArray() }
        val pairs = words.pairs.entries.sortedWith(compareBy({ id.getValue(it.key.first) }, { id.getValue(it.key.second) }))
        return LingxiLm(
            text.fold(ByteArray(0)) { all, next -> all + next },
            text.runningFold(0) { at, next -> at + next.size }.toIntArray(),
            FloatArray(known.size) { (words.single[known[it]] ?: 1e-8).toFloat() },
            IntArray(known.size + 1) { left -> pairs.count { id.getValue(it.key.first) < left } },
            pairs.flatMap { val at = id.getValue(it.key.second); listOf(at.toByte(), (at shr 8).toByte(), (at shr 16).toByte()) }.toByteArray(),
            pairs.map { (-log10(it.value) / 8 * 255).roundToInt().toByte() }.toByteArray(),
        )
    }
}
