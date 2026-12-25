package com.fskeyboard.ime.candidate

import com.fskeyboard.ime.keyboard.SyllableTable
import com.fskeyboard.ime.keyboard.ZhuyinTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Editing in the middle of the bopomofo. `|` is the caret, a space divides syllables and `_` is 平聲. */
class ReadingEditTest {
    private val table = SyllableTable.parse(
        listOf(
            "ㄊㄧㄢ", "ㄊㄢˊ", "ㄋㄧˇ", "ㄏㄠˇ", "ㄋㄧㄠˇ", "ㄉㄠˋ", "ㄅㄨˋ", "ㄞˋ", "ㄑㄧˋ", "ㄐㄧㄣ", "ㄕㄣˊ", "ㄇㄜ˙", "ㄧ", "ㄠˋ",
        ).asSequence().map { "$it\t1.0" },
    )
    private val edit = ReadingEdit(table)

    @Test
    fun aMissingGlyphGoesInWhereTheCaretIs() {
        assertEquals("ㄐㄧㄣ ㄊㄧ|ㄢ ㄑㄧ", key("ㄐㄧㄣ ㄊ|ㄢ ㄑㄧ", 'ㄧ'))
        assertEquals("ㄋ|ㄧ ㄏㄠ", key("|ㄧ ㄏㄠ", 'ㄋ'))
        assertEquals("ㄕㄣ| ㄇㄜ", key("ㄕ| ㄇㄜ", 'ㄣ'))
        assertEquals("ㄋㄧˇ ㄏ|ㄠˇ", key("ㄋㄧˇ| ㄠˇ", 'ㄏ'))
    }

    @Test
    fun aGlyphThatStartsASyllableDividesTheOneTheCaretIsIn() {
        assertEquals("ㄋㄧ ㄉ|ㄠ", key("ㄋㄧ|ㄠ", 'ㄉ'))
        assertEquals("ㄋㄧ ㄏ|ˇ", key("ㄋㄧ|ˇ", 'ㄏ'))
    }

    @Test
    fun aGlyphBeforeTheToneMarkKeepsTheTone() {
        assertEquals("ㄊㄢ|ˊ ㄑㄧ", key("ㄊ|ˊ ㄑㄧ", 'ㄢ'))
    }

    @Test
    fun levelToneHasNoMarkSoAGlyphThatFitsGoesUnderIt() {
        assertEquals("ㄊㄧㄢ|_ ㄑㄧ", key("ㄊㄧ|_ ㄑㄧ", 'ㄢ'))
        assertEquals("ㄊㄧㄢ_ ㄏ| ㄑㄧ", key("ㄊㄧㄢ|_ ㄑㄧ", 'ㄏ'))
    }

    @Test
    fun aToneGoesToTheSyllableTheCaretIsIn() {
        assertEquals("ㄋㄧ ㄏㄠˇ| ㄇㄜ", key("ㄋㄧ ㄏ|ㄠ ㄇㄜ", 'ˇ'))
        assertEquals("ㄋㄧˇ| ㄏㄠ", key("ㄋㄧ| ㄏㄠ", 'ˇ'))
        assertEquals("ㄋㄧˇ| ㄏㄠ", key("ㄋㄧˋ| ㄏㄠ", 'ˇ'))
        assertNull(key("|ㄋㄧ", 'ˇ'))
        assertEquals("ㄊㄧㄢ|_ ㄑㄧ", space("ㄊㄧ|ㄢ ㄑㄧ"))
        assertNull(space("ㄋㄧˇ| ㄏㄠ"))
        assertNull(space("|ㄋㄧ"))
    }

    @Test
    fun deleteTakesOutWhatStandsBeforeTheCaret() {
        assertEquals("ㄋㄧ ㄏ| ㄇㄜ", delete("ㄋㄧ ㄏㄠ| ㄇㄜ"))
        assertEquals("ㄋㄧ| ㄏㄠ", delete("ㄋㄧˇ| ㄏㄠ"))
        assertEquals("ㄊㄧㄢ| ㄑㄧ", delete("ㄊㄧㄢ|_ ㄑㄧ"))
        assertEquals("|ㄧ ㄏㄠ", delete("ㄋ|ㄧ ㄏㄠ"))
        assertEquals("|ㄏㄠ", delete("ㄧ| ㄏㄠ"))
        assertNull(delete("|ㄋㄧ"))
        assertEquals("|", delete("ㄧ|ˋ"))
    }

    /** ㄊㄧㄟㄢ: with the wrong key gone, what is left is the one syllable that was meant. */
    @Test
    fun syllablesAStrayKeyHeldApartJoinWhenItIsDeleted() {
        assertEquals("ㄊㄧ|ㄢ ㄑㄧ", delete("ㄊㄧㄟ| ㄢ ㄑㄧ"))
        assertEquals("ㄋㄧ|ㄠˇ", delete("ㄋㄧ ㄏ|ㄠˇ"))
        assertEquals("ㄊㄧ|ㄢ", delete("ㄊㄧ ㄅ| ㄢ"))
    }

    @Test
    fun theyStayApartWhenTheyWouldNotBeASyllable() {
        assertEquals("ㄅㄨ| ㄞ", delete("ㄅㄨ ㄎ|ㄞ"))
    }

    /** ㄋㄧˋㄠˋ: the wrong tone is deleted and the right one typed. It must not land on ㄋㄧㄠ. */
    @Test
    fun aDeletedToneStillDividesTheSyllables() {
        assertEquals("ㄋㄧ| ㄠˋ", delete("ㄋㄧˋ| ㄠˋ"))
        assertEquals("ㄋㄧˇ| ㄠˋ", key("ㄋㄧ| ㄠˋ", 'ˇ'))
    }

    @Test
    fun syllablesAwayFromTheCaretKeepWhatWasPressed() {
        val far = SyllableReading("ㄋㄧ", ZhuyinTone.NONE, emptyList(), listOf(PressedKey('ㄌ'), PressedKey('ㄧ')))
        val after = edit.insert(listOf(far, SyllableReading("ㄏ", ZhuyinTone.NONE), far), 3, 'ㄠ', emptyList())!!
        assertEquals(listOf('ㄌ', 'ㄧ'), after.readings.first().keys.map { it.glyph })
        assertEquals(listOf('ㄏ', 'ㄠ'), after.readings[1].keys.map { it.glyph })
    }

    private fun key(at: String, glyph: Char) = run(at) { readings, caret -> edit.insert(readings, caret, glyph, emptyList()) }
    private fun space(at: String) = run(at) { readings, caret -> edit.markLevel(readings, caret) }
    private fun delete(at: String) = run(at) { readings, caret -> edit.delete(readings, caret) }

    private fun run(at: String, change: (List<SyllableReading>, Int) -> EditedReading?): String? {
        val caret = at.substringBefore('|').count { it != ' ' && it != '_' }
        val readings = at.replace("|", "").split(' ').map { part ->
            val tone = when {
                part.endsWith('_') -> ZhuyinTone.LEVEL
                else -> ZhuyinTone.values().firstOrNull { it.mark.isNotEmpty() && part.endsWith(it.mark) } ?: ZhuyinTone.NONE
            }
            SyllableReading(part.trimEnd('_', 'ˊ', 'ˇ', 'ˋ', '˙'), tone)
        }
        val after = change(readings, caret) ?: return null
        val text = StringBuilder()
        var left: Int = after.caret
        if (left == 0) text.append('|')
        after.readings.forEachIndexed { index, reading ->
            if (index > 0) text.append(' ')
            for (char in reading.marked) {
                text.append(char)
                left -= 1
                if (left == 0) text.append('|')
            }
            if (reading.tone == ZhuyinTone.LEVEL) text.append('_')
        }
        return text.toString()
    }
}
