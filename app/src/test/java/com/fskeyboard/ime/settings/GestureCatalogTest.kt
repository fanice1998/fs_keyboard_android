package com.fskeyboard.ime.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureCatalogTest {
    private fun entry(id: String, enabled: Boolean, action: String = "刪除") = GestureEntry(
        id = id,
        name = 1,
        description = 2,
        demo = GestureDemo("字", 0, 1, floatArrayOf(0f, 0f, 1f, 1f)),
        action = action,
        enabled = enabled,
    )

    @Test
    fun summaryListsOnlyEnabledActions() {
        assertEquals("用筆在字上刪除、選取、插入、換行、合併／分開", GestureCatalog.summary())
        val entries = listOf(
            entry("select", true, "選取"),
            entry("insert", false, "插入"),
            entry("delete", true, "刪除"),
            entry("delete2", true, "刪除"),
        )
        assertEquals("用筆在字上選取、刪除", GestureCatalog.summary(entries))
        assertEquals("", GestureCatalog.summary(listOf(entry("x", false))))
    }

    @Test
    fun helpPageListsOnlyEnabledGestures() {
        val listed = GestureCatalog.listed(
            listOf(entry("a", true), entry("b", false), entry("c", true)),
        )
        assertEquals(listOf("a", "c"), listed.map { it.id })
    }

    @Test
    fun shippedCatalogListsScribbleSelectInsertNewlineStrikeAndJoinSplit() {
        assertEquals(
            listOf("scribble-delete", "circle-underline-select", "caret-insert", "return-newline", "strike-delete", "join-split"),
            GestureCatalog.listed().map { it.id },
        )
    }

    @Test
    fun demoStrokeStaysOnTheDemoText() {
        for (entry in GestureCatalog.all) {
            val demo = entry.demo
            assertTrue(demo.from in 0 until demo.to)
            assertTrue(demo.to <= demo.text.length)
            assertEquals(0, demo.points.size % 2)
            assertTrue(demo.points.all { it in 0f..1f })
        }
    }

    @Test
    fun introShowsOnlyWithExactlyOneGesture() {
        assertTrue(GestureCatalog.introFor(1) != null)
        assertNull(GestureCatalog.introFor(0))
        assertNull(GestureCatalog.introFor(2))
    }

    @Test
    fun bigFontOrNarrowScreenUsesOneColumn() {
        assertEquals(2, GestureColumns.count(1.0f, 411))
        assertEquals(2, GestureColumns.count(1.3f, 360))
        assertEquals(1, GestureColumns.count(1.5f, 411))
        assertEquals(1, GestureColumns.count(2.0f, 800))
        assertEquals(1, GestureColumns.count(1.0f, 320))
        assertFalse(GestureColumns.count(1.0f, 411) == 1)
    }
}
