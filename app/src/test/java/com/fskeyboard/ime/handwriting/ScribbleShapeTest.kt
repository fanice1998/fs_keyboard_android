package com.fskeyboard.ime.handwriting

import com.fskeyboard.ime.ink.InkPoint
import com.fskeyboard.ime.ink.InkStroke
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The scribble shape rule on real scribbles over one character (screen px, char height ~45) and on handwriting. */
class ScribbleShapeTest {
    private fun stroke(pts: List<Pair<Float, Float>>, k: Float) =
        InkStroke(pts.mapIndexed { i, p -> InkPoint(p.first * k, p.second * k, i * 10L) })

    private fun isScribble(pts: List<Pair<Float, Float>>, unit: Float): Boolean =
        InkGestures.shape(listOf(stroke(pts, unit / 45f)), unit).gesture != null

    private fun smooth(p: List<Pair<Float, Float>>) =
        listOf(p.first()) + (1 until p.size - 1).map { i ->
            (p[i - 1].first + p[i].first + p[i + 1].first) / 3f to (p[i - 1].second + p[i].second + p[i + 1].second) / 3f
        } + listOf(p.last())

    private val units = listOf(35f, 45f, 60f)

    private val blob = listOf(37.0f to 7.0f, 32.0f to 10.0f, 3.0f to 45.0f, 6.0f to 45.0f, 33.0f to 9.0f, 29.0f to 17.0f, 4.0f to 47.0f, 12.0f to 46.0f, 19.0f to 41.0f, 38.0f to 15.0f, 31.0f to 25.0f, 0.0f to 45.0f, 14.0f to 54.0f, 19.0f to 52.0f, 32.0f to 5.0f, 39.0f to 13.0f, 14.0f to 60.0f, 16.0f to 51.0f, 21.0f to 46.0f, 22.0f to 66.0f, 18.0f to 53.0f, 21.0f to 42.0f, 28.0f to 40.0f, 49.0f to 0.0f, 42.0f to 12.0f, 37.0f to 19.0f, 43.0f to 20.0f, 54.0f to 26.0f, 38.0f to 22.0f, 34.0f to 26.0f, 25.0f to 43.0f, 16.0f to 43.0f, 17.0f to 31.0f, 6.0f to 36.0f)

    private val circle = listOf(1.0f to 33.0f, 4.0f to 26.0f, 47.0f to 29.0f, 42.0f to 33.0f, 39.0f to 38.0f, 2.0f to 27.0f, 10.0f to 43.0f, 23.0f to 46.0f, 38.0f to 30.0f, 44.0f to 30.0f, 44.0f to 34.0f, 62.0f to 52.0f, 60.0f to 61.0f, 53.0f to 70.0f, 41.0f to 77.0f, 30.0f to 74.0f, 13.0f to 65.0f, 7.0f to 46.0f, 10.0f to 34.0f, 25.0f to 30.0f, 39.0f to 33.0f, 49.0f to 40.0f, 59.0f to 48.0f, 67.0f to 60.0f, 60.0f to 67.0f, 44.0f to 74.0f, 20.0f to 67.0f, 13.0f to 56.0f, 0.0f to 30.0f, 5.0f to 25.0f, 25.0f to 25.0f, 43.0f to 39.0f, 50.0f to 53.0f, 52.0f to 68.0f, 43.0f to 75.0f, 26.0f to 74.0f, 17.0f to 63.0f, 15.0f to 47.0f, 15.0f to 33.0f, 36.0f to 10.0f, 35.0f to 24.0f, 44.0f to 44.0f, 56.0f to 63.0f, 49.0f to 75.0f, 35.0f to 75.0f, 23.0f to 59.0f, 12.0f to 42.0f, 0.0f to 31.0f, 28.0f to 0.0f, 37.0f to 15.0f, 8.0f to 19.0f, 33.0f to 18.0f, 40.0f to 34.0f, 36.0f to 33.0f, 41.0f to 39.0f, 28.0f to 53.0f, 13.0f to 62.0f, 34.0f to 48.0f)

    private val vzig = listOf(9.0f to 18.0f, 7.0f to 25.0f, 0.0f to 68.0f, 2.0f to 61.0f, 4.0f to 57.0f, 10.0f to 19.0f, 8.0f to 37.0f, 11.0f to 47.0f, 3.0f to 82.0f, 8.0f to 63.0f, 13.0f to 40.0f, 19.0f to 31.0f, 41.0f to 2.0f, 21.0f to 23.0f, 15.0f to 42.0f, 8.0f to 49.0f, 3.0f to 91.0f, 6.0f to 73.0f, 12.0f to 57.0f, 42.0f to 0.0f, 23.0f to 20.0f, 17.0f to 39.0f, 14.0f to 52.0f, 3.0f to 93.0f, 10.0f to 61.0f, 23.0f to 35.0f, 39.0f to 37.0f, 45.0f to 2.0f, 32.0f to 22.0f, 24.0f to 44.0f, 19.0f to 55.0f, 5.0f to 93.0f, 10.0f to 73.0f, 16.0f to 52.0f, 9.0f to 10.0f, 39.0f to 5.0f, 30.0f to 30.0f, 20.0f to 54.0f, 16.0f to 61.0f, 7.0f to 65.0f, 31.0f to 58.0f, 20.0f to 61.0f, 30.0f to 59.0f, 18.0f to 69.0f, 18.0f to 82.0f, 1.0f to 90.0f)

    private val vV = listOf(10.0f to 21.0f, 12.0f to 40.0f, 14.0f to 53.0f, 14.0f to 55.0f, 10.0f to 57.0f, 15.0f to 63.0f, 17.0f to 79.0f, 22.0f to 75.0f, 16.0f to 85.0f, 24.0f to 13.0f, 21.0f to 28.0f, 18.0f to 50.0f, 17.0f to 66.0f, 18.0f to 59.0f, 16.0f to 69.0f, 12.0f to 69.0f, 18.0f to 75.0f, 15.0f to 92.0f, 14.0f to 93.0f, 54.0f to 0.0f, 32.0f to 18.0f, 23.0f to 48.0f, 17.0f to 72.0f, 16.0f to 79.0f, 25.0f to 74.0f, 12.0f to 98.0f, 25.0f to 74.0f, 37.0f to 44.0f, 0.0f to 110.0f, 24.0f to 57.0f, 38.0f to 9.0f, 29.0f to 30.0f, 21.0f to 56.0f, 16.0f to 67.0f, 22.0f to 69.0f, 18.0f to 69.0f, 13.0f to 93.0f, 12.0f to 97.0f, 30.0f to 60.0f, 38.0f to 44.0f, 39.0f to 42.0f, 51.0f to 25.0f)

    @Test
    fun realScribblesAreScribbles() {
        for ((name, pts) in mapOf("blob" to blob, "circle" to circle, "vzig" to vzig, "vV" to vV)) {
            for (u in units) {
                assertTrue("$name raw $u", isScribble(pts, u))
                assertTrue("$name smooth $u", isScribble(smooth(pts), u))
            }
        }
    }

    @Test
    fun metricsOfRealScribbles() {
        val m = InkGestures.metrics(stroke(vzig, 1f), 45f)!!
        assertTrue(m.rev >= 3)
        assertTrue(m.dens >= 2.2f)
        assertTrue(m.heightUnits > 1.5f) // taller than the old rule allowed
    }

    private val w_san = listOf(5.0f to 5.0f, 40.0f to 8.0f, 8.0f to 22.0f, 37.0f to 25.0f, 2.0f to 40.0f, 42.0f to 42.0f)

    @Test
    fun writingSanIsWriting() {
        for (u in units) assertFalse("san $u", isScribble(w_san, u))
    }

    private val w_zhi = listOf(20.0f to 2.0f, 24.0f to 8.0f, 8.0f to 14.0f, 30.0f to 16.0f, 18.0f to 28.0f, 10.0f to 36.0f, 38.0f to 38.0f)

    @Test
    fun writingZhiIsWriting() {
        for (u in units) assertFalse("zhi $u", isScribble(w_zhi, u))
    }

    private val w_yi = listOf(5.0f to 8.0f, 40.0f to 8.0f, 8.0f to 35.0f, 40.0f to 35.0f, 40.0f to 28.0f)

    @Test
    fun writingYiIsWriting() {
        for (u in units) assertFalse("yi $u", isScribble(w_yi, u))
    }

    private val w_z = listOf(5.0f to 5.0f, 40.0f to 5.0f, 5.0f to 40.0f, 40.0f to 40.0f)

    @Test
    fun writingZIsWriting() {
        for (u in units) assertFalse("z $u", isScribble(w_z, u))
    }

    private val w_M = listOf(5.0f to 40.0f, 5.0f to 5.0f, 22.0f to 30.0f, 40.0f to 5.0f, 40.0f to 40.0f)

    @Test
    fun writingMIsWriting() {
        for (u in units) assertFalse("M $u", isScribble(w_M, u))
    }

    private val w_N = listOf(5.0f to 40.0f, 5.0f to 5.0f, 40.0f to 40.0f, 40.0f to 5.0f)

    @Test
    fun writingNIsWriting() {
        for (u in units) assertFalse("N $u", isScribble(w_N, u))
    }

    private val w_W = listOf(5.0f to 5.0f, 14.0f to 40.0f, 22.0f to 15.0f, 31.0f to 40.0f, 40.0f to 5.0f)

    @Test
    fun writingWIsWriting() {
        for (u in units) assertFalse("W $u", isScribble(w_W, u))
    }

    private val w_mmm = listOf(1.0f to 25.0f, 1.3f to 21.9f, 2.3f to 19.1f, 3.9f to 16.9f, 5.8f to 15.5f, 8.0f to 15.0f, 10.2f to 15.5f, 12.1f to 16.9f, 13.7f to 19.1f, 14.7f to 21.9f, 15.0f to 25.0f, 15.0f to 40.0f, 15.0f to 25.0f, 15.3f to 21.9f, 16.3f to 19.1f, 17.9f to 16.9f, 19.8f to 15.5f, 22.0f to 15.0f, 24.2f to 15.5f, 26.1f to 16.9f, 27.7f to 19.1f, 28.7f to 21.9f, 29.0f to 25.0f, 29.0f to 40.0f, 29.0f to 25.0f, 29.3f to 21.9f, 30.3f to 19.1f, 31.9f to 16.9f, 33.8f to 15.5f, 36.0f to 15.0f, 38.2f to 15.5f, 40.1f to 16.9f, 41.7f to 19.1f, 42.7f to 21.9f, 43.0f to 25.0f, 43.0f to 40.0f)

    @Test
    fun writingMmmIsWriting() {
        for (u in units) assertFalse("mmm $u", isScribble(w_mmm, u))
    }

    private val w_circle1 = listOf(40.0f to 22.0f, 39.6f to 25.7f, 38.4f to 29.3f, 36.6f to 32.6f, 34.0f to 35.4f, 31.0f to 37.6f, 27.6f to 39.1f, 23.9f to 39.9f, 20.1f to 39.9f, 16.4f to 39.1f, 13.0f to 37.6f, 10.0f to 35.4f, 7.4f to 32.6f, 5.6f to 29.3f, 4.4f to 25.7f, 4.0f to 22.0f, 4.4f to 18.3f, 5.6f to 14.7f, 7.4f to 11.4f, 10.0f to 8.6f, 13.0f to 6.4f, 16.4f to 4.9f, 20.1f to 4.1f, 23.9f to 4.1f, 27.6f to 4.9f, 31.0f to 6.4f, 34.0f to 8.6f, 36.6f to 11.4f, 38.4f to 14.7f, 39.6f to 18.3f, 40.0f to 22.0f)

    @Test
    fun writingCircle1IsWriting() {
        for (u in units) assertFalse("circle1 $u", isScribble(w_circle1, u))
    }

    private val w_kou = listOf(5.0f to 5.0f, 40.0f to 5.0f, 40.0f to 40.0f, 5.0f to 40.0f, 5.0f to 5.0f)

    @Test
    fun writingKouIsWriting() {
        for (u in units) assertFalse("kou $u", isScribble(w_kou, u))
    }

    private val w_S = listOf(35.0f to 8.0f, 22.0f to 3.0f, 10.0f to 10.0f, 10.0f to 18.0f, 22.0f to 22.0f, 34.0f to 28.0f, 34.0f to 36.0f, 22.0f to 42.0f, 8.0f to 37.0f)

    @Test
    fun writingSIsWriting() {
        for (u in units) assertFalse("S $u", isScribble(w_S, u))
    }

    private val w_line = listOf(0.0f to 20.0f, 60.0f to 20.0f)

    @Test
    fun writingLineIsWriting() {
        for (u in units) assertFalse("line $u", isScribble(w_line, u))
    }

    private val w_zig3 = listOf(0.0f to 10.0f, 40.0f to 15.0f, 0.0f to 20.0f, 40.0f to 25.0f)

    @Test
    fun writingZig3IsWriting() {
        for (u in units) assertFalse("zig3 $u", isScribble(w_zig3, u))
    }
}
