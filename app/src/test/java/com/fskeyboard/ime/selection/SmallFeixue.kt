package com.fskeyboard.ime.selection

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.decoder.FeixueDecoder
import com.fskeyboard.ime.decoder.SentenceEngine
import com.fskeyboard.ime.decoder.SyllableIndex
import com.fskeyboard.ime.decoder.WordPack
import com.fskeyboard.ime.decoder.packOf

/** Lets [decoder] answer from [words], as it does once its files are open. */
internal fun FeixueDecoder.open(words: DecoderContract.Words) {
    val pack = packOf(words)
    open(SentenceEngine(WordPack(pack.duplicate()))) { SentenceEngine(WordPack(pack.duplicate())) }
}

/** The keyboard's own engine with a few words and no model. */
internal fun feixueOf(words: DecoderContract.Words): FeixueDecoder = FeixueDecoder().apply { open(words) }

/** A syllable with its tone mark, and the ln cost of the slips it takes. */
internal fun slip(marked: String, cost: Double) =
    SyllableAlt(SyllableReading(SyllableIndex.bodyOf(marked), SyllableIndex.toneOf(marked)), cost)

/** What each typed syllable could be with a slip, as if a syllable were one key. */
internal fun slipsPerSyllable(syllables: List<List<SyllableAlt>>) = KeyReadings(
    ends = IntArray(syllables.size) { it + 1 },
    spans = syllables.mapIndexed { at, slips -> KeySpan(at, at + 1, slips) }.filter { it.syllables.isNotEmpty() },
)
