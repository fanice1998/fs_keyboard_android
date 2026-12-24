package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.decoder.build.PackWriter
import com.fskeyboard.ime.decoder.build.ReadingRow
import com.fskeyboard.ime.decoder.build.WordCounts
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.selection.DecoderContract
import java.nio.ByteBuffer
import kotlin.math.log10
import kotlin.math.roundToInt

/** A word pack with only [words], made and opened the way the real one is. */
internal fun packOf(words: DecoderContract.Words): ByteBuffer {
    val seen = (words.single.keys + words.pairs.keys.flatMap { it.toList() }).distinct()
    val pairs = words.pairs.map { (pair, chance) ->
        WordCounts.pair(seen.indexOf(pair.first), seen.indexOf(pair.second), codeOf(chance))
    }
    val counts = WordCounts(seen, DoubleArray(seen.size) { words.single[seen[it]] ?: 1e-8 }, pairs.toLongArray())
    val rows = words.words.map { ReadingRow(it.text, it.reading, it.prior, it.rare, it.supplement) }
    return ByteBuffer.wrap(PackWriter(rows, counts).write())
}

/** The stored code nearest to [chance]. */
internal fun codeOf(chance: Double): Int = (-log10(chance) / 8 * 255).roundToInt()

/** Marked syllables with a space between. An unmarked one is 平聲, or open with [open]. */
internal fun typed(text: String, open: Boolean = false): List<SyllableReading> = text.split(' ').map {
    val tone = SyllableIndex.toneOf(it)
    SyllableReading(SyllableIndex.bodyOf(it), if (open && tone == ZhuyinTone.LEVEL) ZhuyinTone.NONE else tone)
}
