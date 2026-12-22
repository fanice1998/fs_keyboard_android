package com.fskeyboard.ime.handwriting

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewLayoutTest {
    // Typical font: ascent -0.9, descent 0.3 per unit of size.
    private fun layout(prev: Box?, top: Float, bottom: Float, fallback: Float) =
        PreviewLayout.compute(100f, top, bottom, prev, fallback, -0.9f, 0.3f, 4f)

    @Test
    fun withoutCharBoxCentersGlyphInMarkerAndLeavesGap() {
        val s = layout(null, 100f, 160f, 40f) // glyph height 48, center 130 -> top 106
        assertEquals(104f, s.x, 0.001f)
        assertEquals(40f, s.textSize, 0.001f)
        assertEquals(106f + 0.9f * 40f, s.baseline, 0.001f)
    }

    @Test
    fun taller_line_box_moves_baseline_by_half_the_height_difference() {
        // 行框變高時，字形仍置中，基線跟著中心移動行高差（60）的一半。
        // 中心：100~220 -> 160，100~160 -> 130，差 30。
        val tall = layout(null, 100f, 220f, 40f)
        val short = layout(null, 100f, 160f, 40f)
        assertEquals(30f, tall.baseline - short.baseline, 0.001f)
    }

    @Test
    fun scaledFallbackSizeIsUsedAsGiven() {
        // The caller multiplies the editor's size by the matrix scale (2x here).
        assertEquals(60f, layout(null, 0f, 100f, 2f * 30f).textSize, 0.001f)
    }

    private fun withBaseline(reported: Float) =
        PreviewLayout.compute(100f, 100f, 160f, null, 40f, -0.9f, 0.3f, 4f, reported)

    @Test
    fun sensibleReportedBaselineIsKept() {
        // centered baseline is 142; 145 is within 15% of the 60 line height
        assertEquals(145f, withBaseline(145f).baseline, 0.001f)
    }

    @Test
    fun absurdReportedBaselineFallsBackToCentered() {
        assertEquals(142f, withBaseline(160f).baseline, 0.001f) // at markerBottom
        assertEquals(142f, withBaseline(300f).baseline, 0.001f) // outside
        assertEquals(142f, withBaseline(120f).baseline, 0.001f) // inside but far from centered
    }

    @Test
    fun missingReportedBaselineUsesCentered() {
        assertEquals(142f, withBaseline(Float.NaN).baseline, 0.001f)
    }

    @Test
    fun oversizedFallbackShrinksToLineHeight() {
        val s = layout(null, 100f, 124f, 40f) // glyph 48 > line 24 -> size 20
        assertEquals(20f, s.textSize, 0.001f)
    }

    @Test
    fun previousCharOnLineAboveIsIgnored() {
        // 游標在行首：前一字在上一行（完全在 markerTop 之上），結果和沒有 prevChar 一樣
        val above = layout(Box(60f, 40f, 100f, 90f), 100f, 160f, 40f)
        val none = layout(null, 100f, 160f, 40f)
        assertEquals(none.baseline, above.baseline, 0.001f)
        assertEquals(none.textSize, above.textSize, 0.001f)
        assertEquals(none.x, above.x, 0.001f)
    }

    @Test
    fun previousCharBoxSetsSizeAndAlignment() {
        val s = layout(Box(60f, 200f, 100f, 240f), 100f, 300f, 18f)
        assertEquals(40f, s.textSize, 0.001f)
        // centered in the char box 200..240, not in the marker
        assertEquals(220f - 24f + 0.9f * 40f, s.baseline, 0.001f)
    }
}
