package com.fskeyboard.ime.compose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SelectionFixTest {
    private fun sent(): FixableLine = FixableLine(
        context = "早安",
        sentence = "我們在嗎",
        syllables = listOf("ㄨㄛˇ", "ㄇㄣ˙", "ㄗㄞˋ", "ㄇㄚ"),
        bodies = listOf("ㄨㄛ", "ㄇㄣ", "ㄗㄞ", "ㄇㄚ"),
        first = "我們在嗎",
        picks = 0,
        raw = "早安|我們在嗎|ㄨㄛˇ ㄇㄣ˙ ㄗㄞˋ ㄇㄚ|我們在嗎|0",
    )

    private fun fixWithDeleted(chars: String): SelectionFix {
        val fix = SelectionFix()
        fix.keep(sent())
        for (ch in chars) fix.noteDelete(ch)
        return fix
    }

    @Test
    fun sameSyllablesMakeOneCorrectedLine() {
        val fix = fixWithDeleted("嗎在")
        val fixed = fix.merge("再嗎", listOf("ㄗㄞˋ", "ㄇㄚ"), listOf("ㄗㄞ", "ㄇㄚ"), 1)
        assertNotNull(fixed)
        assertEquals("我們再嗎", fixed!!.sentence)
        assertEquals("我們在嗎", fixed.first)
        assertEquals("ㄨㄛˇ ㄇㄣ˙ ㄗㄞˋ ㄇㄚ", fixed.zhuyin)
        assertEquals(2, fixed.picks)
        assertEquals("早安", fixed.context)
    }

    @Test
    fun toneDoesNotCount() {
        val fix = fixWithDeleted("嗎在")
        val fixed = fix.merge("再嗎", listOf("ㄗㄞˇ", "ㄇㄚˇ"), listOf("ㄗㄞ", "ㄇㄚ"), 0)
        assertNotNull(fixed)
        assertEquals("ㄨㄛˇ ㄇㄣ˙ ㄗㄞˇ ㄇㄚˇ", fixed!!.zhuyin)
        assertEquals(1, fixed.picks)
    }

    @Test
    fun differentSyllablesAreARewrite() {
        val fix = fixWithDeleted("嗎在")
        assertNull(fix.merge("好嗎", listOf("ㄏㄠˇ", "ㄇㄚ"), listOf("ㄏㄠ", "ㄇㄚ"), 0))
    }

    @Test
    fun nothingDeletedIsNotACorrection() {
        val fix = SelectionFix()
        fix.keep(sent())
        assertNull(fix.merge("在嗎", listOf("ㄗㄞˋ", "ㄇㄚ"), listOf("ㄗㄞ", "ㄇㄚ"), 0))
    }

    @Test
    fun deletedCharsMustBeTheSentenceTail() {
        val fix = fixWithDeleted("嗎")
        fix.noteDelete('們')
        assertNull(fix.line)
        val empty = SelectionFix()
        empty.keep(sent())
        empty.noteDelete(null)
        assertNull(empty.line)
    }

    @Test
    fun cannotDeleteMoreThanTheSentence() {
        val fix = fixWithDeleted("嗎在們我")
        fix.noteDelete('x')
        assertNull(fix.line)
    }

    @Test
    fun movedOrSelectingCaretDrops() {
        val fix = SelectionFix()
        fix.keep(sent())
        fix.noteCaret(10, 10, composing = false)
        fix.noteDelete('嗎')
        fix.noteCaret(9, 9, composing = false)
        assertNotNull(fix.line)
        fix.noteCaret(3, 3, composing = false)
        assertNull(fix.line)

        val selecting = SelectionFix()
        selecting.keep(sent())
        selecting.noteCaret(2, 5, composing = false)
        assertNull(selecting.line)
    }

    @Test
    fun composingReportsAreIgnored() {
        val fix = SelectionFix()
        fix.keep(sent())
        fix.noteCaret(10, 10, composing = false)
        fix.noteDelete('嗎')
        fix.noteCaret(30, 30, composing = true)
        assertNotNull(fix.line)
    }

    @Test
    fun correctedLineCanBeKeptAndFixedAgain() {
        val fix = fixWithDeleted("嗎在")
        val fixed = fix.merge("再嗎", listOf("ㄗㄞˋ", "ㄇㄚ"), listOf("ㄗㄞ", "ㄇㄚ"), 0)!!
        fix.keep(
            FixableLine(
                fixed.context, fixed.sentence, fixed.syllables, fixed.bodies, fixed.first, fixed.picks, "raw",
            ),
        )
        fix.noteDelete('嗎')
        val again = fix.merge("碼", listOf("ㄇㄚˇ"), listOf("ㄇㄚ"), 0)
        assertNotNull(again)
        assertEquals("我們再碼", again!!.sentence)
        assertEquals("我們在嗎", again.first)
        assertEquals(2, again.picks)
    }
}
