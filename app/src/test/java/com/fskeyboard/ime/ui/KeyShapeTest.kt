package com.fskeyboard.ime.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyShapeTest {
    private val cell = KeyBounds(10f, 20f, 110f, 80f)

    @Test
    fun noneHasNoBorderLayers() {
        val l = KeyShape.layers(cell, KeyBorderStyle.NONE, 1f, 11f, 2f, split = false)
        assertEquals(cell, l.face)
        assertNull(l.under)
        assertNull(l.line)
        assertEquals(22f, l.radius, 0f)
    }

    @Test
    fun fullDrawsTheLineInsideTheFace() {
        val l = KeyShape.layers(cell, KeyBorderStyle.FULL, 2f, 8f, 2f, split = false)
        assertEquals(cell, l.face)
        assertEquals(4f, l.lineWidth, 0f)
        val line = l.line!!
        assertEquals(KeyBounds(12f, 22f, 108f, 78f), line)
        assertEquals(14f, l.lineRadius, 0f)
        assertTrue(line.left - l.lineWidth / 2f >= cell.left)
        assertTrue(line.bottom + l.lineWidth / 2f <= cell.bottom)
    }

    @Test
    fun aThinBorderStillDrawsOnePixel() {
        val l = KeyShape.layers(cell, KeyBorderStyle.FULL, 0.5f, 8f, 1f, split = false)
        assertEquals(1f, l.lineWidth, 0f)
    }

    @Test
    fun bottomStaysInsideItsCell() {
        for (dp in listOf(0.5f, 1f, 4f)) {
            val l = KeyShape.layers(cell, KeyBorderStyle.BOTTOM, dp, 12f, 3f, split = false)
            val under = l.under
            assertNotNull(under)
            assertNull(l.line)
            assertEquals(cell.left, l.face.left, 0f)
            assertEquals(cell.top, l.face.top, 0f)
            assertTrue(l.face.bottom < cell.bottom)
            assertEquals(cell.bottom, under!!.bottom, 0.001f)
            assertTrue(under.top >= cell.top)
            assertEquals(l.face.height, under.height, 0.001f)
        }
    }

    @Test
    fun cornerIsClampedToHalfTheHeight() {
        val l = KeyShape.layers(cell, KeyBorderStyle.NONE, 1f, 20f, 3f, split = false)
        assertEquals(30f, l.radius, 0f)
        assertEquals(10f, KeyShape.radius(100f, 100f, 20f, split = false), 0f)
        assertEquals(6f, KeyShape.radius(100f, 100f, 20f, split = true), 0f)
        assertEquals(0f, KeyShape.radius(-5f, 100f, 20f, split = false), 0f)
    }

    @Test
    fun inkAndPaperKeepTheirLookOnTheNewShape() {
        val paper = ThemeSpec.of(KeyboardTheme.paper()).resolved(false, null)
        assertEquals(KeyBorderStyle.NONE, paper.borderStyle)
        assertEquals(11, paper.cornerDp)
        val ink = ThemeSpec.of(KeyboardTheme.ink()).resolved(false, null)
        assertEquals(KeyBorderStyle.FULL, ink.borderStyle)
        assertEquals(2f, ink.borderDp, 0f)
        assertEquals(8, ink.cornerDp)
        val l = KeyShape.layers(cell, ink.borderStyle, ink.borderDp, ink.cornerDp.toFloat(), 1f, split = false)
        assertEquals(cell, l.face)
        assertEquals(2f, l.lineWidth, 0f)
    }

    @Test
    fun bottomKeysAreOpaque() {
        val base = ThemeSpec.of(KeyboardTheme.paper())
        val spec = base.copy(
            shape = base.shape.copy(keyBorderStyle = KeyBorderStyle.BOTTOM, keyThroughPercent = 50),
        )
        val r = spec.resolved(false, null)
        assertEquals(0xFF, r.palette.key ushr 24)
        assertEquals(0xFF, r.palette.keyPressed ushr 24)
        assertEquals(0xFF, r.palette.keyAction ushr 24)
    }

    @Test
    fun panelKeysFollowTheCornerOnlyInATheme() {
        assertEquals(0, ThemeSpec.of(KeyboardTheme.paper()).panelColors(false).keyCornerDp)
        val snow = ThemePresets.apply(ThemeSpec.of(KeyboardTheme.paper()), "snow")
        assertEquals(12, snow.panelColors(false).keyCornerDp)
    }
}
