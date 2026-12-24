package com.fskeyboard.ime.decoder

/**
 * Words the model is known to throw out for a homophone: `assets/lingxi-rules/rerank-protect.tsv`.
 * When the tables put one first, the model may only move a sentence up that has it at the same place.
 */
internal class WordProtection(pack: WordPack, rows: List<WordRule>) {
    private val entries: Set<Int> = rows.mapTo(HashSet()) { it.entry(pack) }

    fun allows(before: Sentence, after: Sentence): Boolean {
        val points = after.text.codePoints().toArray()
        return before.words.filter { it.entry in entries }.all { word ->
            val end = word.start + word.text.codePointCount(0, word.text.length)
            end <= points.size && String(points, word.start, end - word.start) == word.text
        }
    }
}
