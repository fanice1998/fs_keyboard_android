package com.fskeyboard.ime.settings

import com.fskeyboard.ime.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GestureCatalogTest {
    private fun entry(id: String, enabled: Boolean, action: Int = R.string.gesture_action_delete) = GestureEntry(
        id = id,
        name = 1,
        description = 2,
        demo = GestureDemo("字", 0, 1, floatArrayOf(0f, 0f, 1f, 1f)),
        action = action,
        enabled = enabled,
    )

    @Test
    @Config(sdk = [34], qualifiers = "zh-rTW")
    fun summaryListsOnlyEnabledActions() {
        val context = RuntimeEnvironment.getApplication()
        assertEquals("用筆在字上刪除、選取、插入、換行、合併／分開", GestureCatalog.summary(context))
        val entries = listOf(
            entry("select", true, R.string.gesture_action_select),
            entry("insert", false, R.string.gesture_action_insert),
            entry("delete", true),
            entry("delete2", true),
        )
        assertEquals("用筆在字上選取、刪除", GestureCatalog.summary(context, entries))
        assertEquals("", GestureCatalog.summary(context, listOf(entry("x", false))))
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
    fun bigFontOrNarrowScreenUsesOneColumn() {
        assertEquals(2, GestureColumns.count(1.0f, 411))
        assertEquals(2, GestureColumns.count(1.3f, 360))
        assertEquals(1, GestureColumns.count(1.5f, 411))
        assertEquals(1, GestureColumns.count(2.0f, 800))
        assertEquals(1, GestureColumns.count(1.0f, 320))
        assertFalse(GestureColumns.count(1.0f, 411) == 1)
    }
}
