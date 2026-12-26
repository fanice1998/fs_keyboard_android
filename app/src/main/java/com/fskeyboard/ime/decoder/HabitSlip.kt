package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.PressedKey
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.selection.KeySwap

/**
 * A sentence that needs a single slip, and one this user makes often. The key alone says too little: most of the
 * time that key was meant. So the words have to agree. The changed syllable must be part of a word of two characters
 * or more, and it takes more to push back a sentence that has such a word there as well (都能, 不能).
 */
internal enum class HabitSlip {
    MAKES_A_WORD,
    OVER_A_WORD,
    ;

    companion object {
        /** Null when [sentence] takes another slip, or its words do not speak for it. [typed] is the best sentence for the keys as typed. */
        fun of(sentence: Sentence, typed: Sentence, reading: TypedReading, words: WordTable): HabitSlip? {
            if (reading.habits.isEmpty()) return null
            val at = changed(sentence, reading) ?: return null
            if (!inLongWord(sentence, at, words)) return null
            val aligned = typed.syllables.size == sentence.syllables.size
            return if (aligned && inLongWord(typed, at, words)) OVER_A_WORD else MAKES_A_WORD
        }

        /** The syllable with the only key that was not pressed as [sentence] needs it, when that is a habit. */
        private fun changed(sentence: Sentence, reading: TypedReading): Int? {
            val keys = reading.syllables.flatMap { it.keys }
            var key = 0
            var found: Int? = null
            sentence.syllables.forEachIndexed { at, syllable ->
                // 平聲 has a key but no mark.
                val glyphs = if (syllable.tone == ZhuyinTone.LEVEL) syllable.body + PressedKey.LEVEL_KEY else syllable.marked
                for (glyph in glyphs) {
                    val pressed = keys.getOrNull(key++)?.glyph ?: return null
                    if (pressed == glyph) continue
                    if (found != null || KeySwap(glyph, pressed) !in reading.habits) return null
                    found = at
                }
            }
            return found.takeIf { key == keys.size }
        }

        /** The search may cut 都能直接 after 都 because of what follows, so the table of words is asked as well. */
        private fun inLongWord(sentence: Sentence, syllable: Int, words: WordTable): Boolean {
            var end = 0
            for (word in sentence.words) {
                end += word.syllables.size
                if (syllable < end) return word.syllables.size > 1 || standsInWord(sentence.text, syllable, words)
            }
            return false
        }

        /** Whether a word of [text] with the character [at] is likelier than its characters side by side. */
        private fun standsInWord(text: String, at: Int, words: WordTable): Boolean {
            fun chance(word: String): Double = words.find(word).let { if (it < 0) 0.0 else words.chance(it).toDouble() }
            for (from in maxOf(0, at - LONGEST_WORD + 1)..minOf(at, text.length - 1)) {
                for (until in maxOf(at + 1, from + 2)..minOf(text.length, from + LONGEST_WORD)) {
                    val word = text.substring(from, until)
                    val apart = word.fold(1.0) { product, character -> product * maxOf(chance(character.toString()), WordTable.UNSEEN.toDouble()) }
                    if (chance(word) > apart) return true
                }
            }
            return false
        }

        private const val LONGEST_WORD = 4
    }
}
