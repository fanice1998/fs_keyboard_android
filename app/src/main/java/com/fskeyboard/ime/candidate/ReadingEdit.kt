package com.fskeyboard.ime.candidate

import com.fskeyboard.ime.keyboard.NearbyKey
import com.fskeyboard.ime.keyboard.SyllableTable
import com.fskeyboard.ime.keyboard.ZhuyinClass
import com.fskeyboard.ime.keyboard.ZhuyinPhonology
import com.fskeyboard.ime.keyboard.ZhuyinTone

/** Open bopomofo after an edit in the middle of it. [caret] counts the characters in front of it. */
internal data class EditedReading(val readings: List<SyllableReading>, val caret: Int)

/**
 * Edits open bopomofo at a caret instead of at its end.
 *
 * The caret sits between the characters the user sees, tone marks included. 平聲 has no mark, so the
 * caret behind such a syllable stands behind its tone. Only the syllables at the caret are divided
 * again, by the rules of [BopomofoChain]; all others keep their division and their touches.
 */
internal class ReadingEdit(
    /** Legal syllables. Without them, syllables that touch after a delete join when the spelling allows it. */
    private val table: SyllableTable?,
) {
    /**
     * Puts [glyph] in at [caret]. A tone belongs to the syllable the caret is in or behind, wherever in it.
     * Null when there is nothing the key could do.
     */
    fun insert(readings: List<SyllableReading>, caret: Int, glyph: Char, nearby: List<NearbyKey>): EditedReading? {
        val kind = ZhuyinPhonology.classify(glyph) ?: return null
        val at = place(readings, caret) ?: return null
        val old = readings[at.index]
        if (kind == ZhuyinClass.TONE) {
            if (caret == 0) return null
            return toned(readings, at.index, toneOf(glyph), PressedKey(glyph, nearby))
        }
        val key = PressedKey(glyph, nearby)
        val body = old.body.length
        // Behind a closed syllable the key starts the next one, unless 平聲 was marked before the syllable was whole.
        val behind = at.offset > body || (at.offset == body && old.tone == ZhuyinTone.LEVEL && !extends(old, key))
        val from = if (behind) at.index + 1 else at.index
        val reachesNext = behind || (at.offset == body && old.tone == ZhuyinTone.NONE)
        val until = minOf(if (reachesNext) at.index + 2 else at.index + 1, readings.size)
        val keys = ArrayList<PressedKey>()
        if (!behind) keys += spelled(old)
        keys.add(if (behind) 0 else at.offset, key)
        if (at.index + 1 < until) keys += spelled(readings[at.index + 1])
        return EditedReading(readings.take(from) + divide(keys) + readings.drop(until), caret + 1)
    }

    /** Marks 平聲 on the syllable the caret is in or behind. A tone already there stays. */
    fun markLevel(readings: List<SyllableReading>, caret: Int): EditedReading? {
        if (caret == 0) return null
        val at = place(readings, caret) ?: return null
        if (readings[at.index].tone != ZhuyinTone.NONE) return null
        return toned(readings, at.index, ZhuyinTone.LEVEL, PressedKey(PressedKey.LEVEL_KEY))
    }

    /** Takes out what stands in front of [caret]: a tone first, then a glyph. Null at the front of the reading. */
    fun delete(readings: List<SyllableReading>, caret: Int): EditedReading? {
        if (caret <= 0) return null
        val at = place(readings, caret) ?: return null
        val old = readings[at.index]
        val body = old.body.length
        // The syllables stay apart: the tone that divided them is about to be typed again.
        if (at.offset > body) return EditedReading(readings.with(at.index, withTone(old, ZhuyinTone.NONE, null)), caret - 1)
        if (at.offset == body && old.tone == ZhuyinTone.LEVEL) {
            return EditedReading(readings.with(at.index, withTone(old, ZhuyinTone.NONE, null)), caret)
        }
        val left = old.body.removeRange(at.offset - 1, at.offset)
        if (left.isEmpty()) {
            // A tone with nothing under it goes too.
            val rest = readings.take(at.index) + readings.drop(at.index + 1)
            return EditedReading(joined(rest, at.index - 1), caret - 1)
        }
        val touches = old.padded().toMutableList().apply { removeAt(at.offset - 1) }
        var rest: List<SyllableReading> = readings.with(at.index, SyllableReading(left, old.tone, touches))
        if (at.offset == body) rest = joined(rest, at.index)
        if (at.offset == 1) rest = joined(rest, at.index - 1)
        return EditedReading(rest, caret - 1)
    }

    /** The syllable [caret] is in. Between two syllables it is the one in front. */
    private fun place(readings: List<SyllableReading>, caret: Int): Place? {
        var start = 0
        for ((index, reading) in readings.withIndex()) {
            val length = reading.marked.length
            if (caret <= start + length) return Place(index, caret - start)
            start += length
        }
        return null
    }

    private fun toned(readings: List<SyllableReading>, index: Int, tone: ZhuyinTone, key: PressedKey): EditedReading {
        val edited = readings.with(index, withTone(readings[index], tone, key))
        return EditedReading(edited, edited.take(index + 1).sumOf { it.marked.length })
    }

    private fun withTone(reading: SyllableReading, tone: ZhuyinTone, key: PressedKey?): SyllableReading {
        val glyphs = reading.keys.filterNot { isTone(it) }
        return SyllableReading(reading.body, tone, reading.nearby, if (key == null) glyphs else glyphs + key)
    }

    /** The syllables at [index] and after it as one, when typing them in a row would give one that exists. */
    private fun joined(readings: List<SyllableReading>, index: Int): List<SyllableReading> {
        val first = readings.getOrNull(index) ?: return readings
        val second = readings.getOrNull(index + 1) ?: return readings
        if (first.tone != ZhuyinTone.NONE) return readings
        val one = divide(spelled(first) + spelled(second)).singleOrNull() ?: return readings
        if (table != null && !table.isLegal(one.body, one.tone)) return readings
        return readings.take(index) + one + readings.drop(index + 2)
    }

    private fun extends(reading: SyllableReading, key: PressedKey): Boolean =
        divide(spelled(reading).filterNot { isTone(it) } + key).size == 1

    /** What the user sees of [reading], as keys. A repaired glyph counts as pressed, since they left it in place. */
    private fun spelled(reading: SyllableReading): List<PressedKey> {
        val touches = reading.padded()
        val glyphs = reading.body.mapIndexed { index, glyph -> PressedKey(glyph, touches[index]) }
        if (!reading.tone.chosen) return glyphs
        return glyphs + (reading.keys.lastOrNull { isTone(it) } ?: PressedKey(reading.tone.mark.firstOrNull() ?: PressedKey.LEVEL_KEY))
    }

    /** [keys] typed in a row. */
    private fun divide(keys: List<PressedKey>): List<SyllableReading> {
        val chain = BopomofoChain()
        for (key in keys) if (key.glyph == PressedKey.LEVEL_KEY) chain.markLevel() else chain.append(key.glyph, key.nearby)
        return chain.readings()
    }

    private fun isTone(key: PressedKey): Boolean =
        key.glyph == PressedKey.LEVEL_KEY || ZhuyinPhonology.classify(key.glyph) == ZhuyinClass.TONE

    private fun toneOf(mark: Char): ZhuyinTone = ZhuyinTone.values().first { it.mark == mark.toString() }

    private fun List<SyllableReading>.with(index: Int, reading: SyllableReading) = toMutableList().also { it[index] = reading }

    private class Place(val index: Int, val offset: Int)
}
