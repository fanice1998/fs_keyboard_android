package com.fskeyboard.ime.handwriting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextEstimatorTest {
    // Full-width characters are 40 wide, ASCII 20.
    private val width: (String) -> Float = { if (it[0].code > 0x7f) 40f else 20f }

    private fun layout(before: String, after: String, limit: Box? = null) =
        TextEstimator.layout(200f, 100f, 140f, before.length, before, after, limit, width)

    @Test
    fun chineseBeforeCursor() {
        val c = layout("測試", "")
        assertEquals(2, c.size)
        assertEquals(Box(120f, 100f, 160f, 140f), c[0].box)
        assertEquals(Box(160f, 100f, 200f, 140f), c[1].box)
        assertEquals(0, c[0].start)
        assertEquals(2, c[1].end)
    }

    @Test
    fun mixedWidthsAndCursorInMiddle() {
        val c = layout("a測", "bc字")
        assertEquals(5, c.size)
        assertEquals(Box(140f, 100f, 160f, 140f), c[0].box) // a
        assertEquals(Box(160f, 100f, 200f, 140f), c[1].box) // 測
        assertEquals(Box(200f, 100f, 220f, 140f), c[2].box) // b
        assertEquals(Box(220f, 100f, 240f, 140f), c[3].box) // c
        assertEquals(Box(240f, 100f, 280f, 140f), c[4].box) // 字
        assertEquals(2, c[2].start) // offsets continue from the cursor at 2
    }

    @Test
    fun newlineCutsTheLine() {
        val c = layout("上一行\n測", "試\n下一行")
        assertEquals(2, c.size)
        assertEquals(4, c[0].start) // "上一行\n" is 4 chars
        assertEquals(5, c[1].start)
    }

    @Test
    fun editorBoundsStopTheLayout() {
        val c = layout("一二三四", "", Box(150f, 0f, 400f, 300f))
        assertEquals(listOf(2, 3), c.map { it.start }) // 二 and 一 are outside the editor
        assertTrue(c.all { it.box.right > 150f })
    }

    @Test
    fun coveredRunBeforeCursor() {
        val c = layout("你好測試", "")
        // The stroke covers 測 and 試 (x 120..200).
        val d = TextEstimator.covered(c, Box(125f, 100f, 195f, 140f), 4)
        assertNotNull(d)
        assertEquals(2, d!!.length)
        assertEquals(DeletePlan.Surrounding(2, 0), d.plan)
        assertEquals(Box(120f, 100f, 200f, 140f), d.area)
    }

    @Test
    fun coveredRunNotTouchingCursorIsSelected() {
        val c = layout("你好測試", "")
        val d = TextEstimator.covered(c, Box(45f, 100f, 110f, 140f), 4) // over 你好 (x 40..120)
        assertNotNull(d)
        assertEquals(DeletePlan.Select(0, 2), d!!.plan)
    }

    @Test
    fun coveredAcrossTheCursor() {
        val c = layout("你好", "測試")
        val d = TextEstimator.covered(c, Box(170f, 100f, 230f, 140f), 2)!!
        assertEquals(DeletePlan.Surrounding(1, 1), d.plan)
    }

    @Test
    fun blankSpaceCoversNothing() {
        val c = layout("測試", "")
        assertNull(TextEstimator.covered(c, Box(300f, 100f, 400f, 140f), 2))
    }
}
