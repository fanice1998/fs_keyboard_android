package com.fskeyboard.ime.feixue

import com.fskeyboard.ime.candidate.BopomofoOrder
import com.fskeyboard.ime.decoder.ExtraWord
import com.fskeyboard.ime.lexicon.OldUserWords
import java.io.File
import kotlin.math.exp

/** The words of [OldUserWords] the way the engine takes them. */
internal object TaughtWords {
    fun read(files: File): List<ExtraWord> {
        val words = ArrayList<ExtraWord>()
        OldUserWords.read(File(files, OldUserWords.FILE)) { qstring, text, probability ->
            word(qstring, text, probability)?.let { words += it }
        }
        return words
    }

    /** Null for a row that says nothing readable. [logChance] is the natural logarithm the old engine kept. */
    fun word(qstring: String, text: String, logChance: Double): ExtraWord? {
        val reading = BopomofoOrder.decode(qstring) ?: return null
        if (text.isBlank() || logChance.isNaN()) return null
        return ExtraWord(text, reading.map { it.marked }, exp(logChance).coerceIn(1e-6, 1.0))
    }
}
