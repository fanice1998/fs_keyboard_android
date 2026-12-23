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

    // Issue #140: seven scribbles recorded on Fanice's phone (char height ~45 px).
    private val s1 = listOf(0f to 5f, 4f to 5f, 9f to 4f, 50f to 4f, 44f to 6f, 35f to 0f, 3f to 1f, 9f to 4f, 17f to 4f, 17f to 16f, 29f to 0f, 46f to 2f, 40f to 7f, 39f to 13f, 45f to 24f, 9f to 9f, 16f to 7f, 26f to 4f, 35f to 6f, 31f to 14f, 45f to 8f, 42f to 15f, 39f to 23f, 47f to 30f, 14f to 28f, 20f to 27f, 24f to 30f, 30f to 22f, 25f to 28f, 27f to 32f, 35f to 47f, 27f to 44f, 35f to 41f)
    private val s2 = listOf(50f to 1f, 41f to 6f, 0f to 28f, 11f to 21f, 21f to 13f, 26f to 11f, 59f to 11f, 51f to 10f, 11f to 15f, 21f to 12f, 25f to 14f, 39f to 0f, 45f to 1f, 57f to 11f, 57f to 18f, 57f to 25f, 22f to 8f, 8f to 25f, 20f to 26f, 23f to 30f, 52f to 6f, 57f to 11f, 61f to 16f, 7f to 25f, 9f to 26f, 20f to 22f, 52f to 10f, 45f to 14f, 40f to 23f, 43f to 34f, 43f to 34f, 46f to 30f, 37f to 32f)
    private val s3 = listOf(2f to 0f, 2f to 11f, 2f to 22f, 5f to 65f, 5f to 56f, 4f to 45f, 6f to 39f, 13f to 1f, 13f to 7f, 12f to 13f, 5f to 68f, 6f to 59f, 7f to 45f, 6f to 35f, 14f to 4f, 17f to 10f, 16f to 13f, 4f to 60f, 6f to 47f, 9f to 36f, 3f to 5f, 8f to 7f, 17f to 9f, 23f to 17f, 23f to 24f, 10f to 35f, 0f to 50f, 13f to 32f, 20f to 31f, 25f to 43f, 32f to 55f, 27f to 55f, 20f to 54f, 20f to 53f)
    private val s4 = listOf(33f to 1f, 2f to 35f, 4f to 31f, 0f to 16f, 15f to 0f, 22f to 3f, 27f to 7f, 16f to 1f, 18f to 2f, 14f to 3f, 22f to 7f, 21f to 27f, 26f to 24f, 27f to 17f)
    private val s5 = listOf(45f to 2f, 39f to 4f, 33f to 6f, 40f to 3f, 34f to 6f, 33f to 8f, 41f to 0f, 35f to 5f, 26f to 13f, 32f to 18f, 0f to 30f, 4f to 30f, 6f to 24f, 23f to 10f, 14f to 23f, 19f to 16f, 22f to 15f, 19f to 17f, 27f to 33f, 29f to 37f, 28f to 43f, 27f to 39f, 44f to 47f, 6f to 37f)
    private val s6 = listOf(8f to 3f, 10f to 4f, 54f to 10f, 49f to 11f, 44f to 13f, 10f to 0f, 49f to 8f, 36f to 8f, 29f to 11f, 8f to 6f, 12f to 6f, 29f to 5f, 39f to 8f, 34f to 15f, 30f to 24f, 28f to 28f, 8f to 23f, 8f to 37f, 5f to 47f, 51f to 16f, 43f to 15f, 40f to 40f, 35f to 48f, 29f to 54f, 12f to 60f, 4f to 57f, 3f to 47f, 0f to 37f, 43f to 56f, 42f to 55f, 34f to 40f, 32f to 32f, 3f to 46f, 3f to 36f, 12f to 26f, 17f to 22f, 17f to 17f, 23f to 24f, 25f to 24f, 35f to 14f, 43f to 12f, 39f to 16f, 36f to 11f, 51f to 1f, 50f to 4f, 49f to 5f, 52f to 12f)
    private val s7 = listOf(0f to 0f, 6f to 10f, 16f to 14f, 58f to 35f, 54f to 34f, 1f to 1f, 7f to 10f, 17f to 19f, 24f to 22f, 17f to 27f, 60f to 37f, 50f to 34f, 7f to 7f, 10f to 12f, 16f to 20f, 20f to 32f, 22f to 30f, 21f to 11f, 61f to 37f, 8f to 9f, 11f to 15f, 18f to 21f, 20f to 32f, 22f to 35f, 17f to 9f, 55f to 46f, 48f to 43f, 1f to 5f, 11f to 21f, 19f to 24f, 24f to 10f, 15f to 25f, 23f to 28f, 30f to 32f, 15f to 27f, 14f to 24f, 18f to 26f, 14f to 25f, 20f to 48f, 24f to 30f, 43f to 34f, 48f to 29f, 52f to 34f, 45f to 24f)

    private val fanice = mapOf("s1" to s1, "s2" to s2, "s3" to s3, "s4" to s4, "s5" to s5, "s6" to s6, "s7" to s7)

    @Test
    fun faniceScribblesAreScribblesAtRealHeight() {
        for ((name, pts) in fanice) assertTrue("$name 45", isScribble(pts, 45f))
    }

    @Test
    fun faniceScribblesSurviveAWrongHeight() {
        for ((name, pts) in fanice) if (name != "s4" && name != "s5") assertTrue("$name 150", isScribble(pts, 150f))
    }

    @Test
    fun medianHeightIgnoresOneBadSource() {
        val u = InkGestures.medianUnit(listOf(152f, 44f, 61f, 52f))
        assertTrue(u in 44f..61f)
        assertTrue(InkGestures.medianUnit(listOf(0f, 152f, 44f, 61f)) in 44f..152f)
        assertTrue(InkGestures.medianUnit(emptyList()) == 0f)
    }

    private val cjk = listOf(
        Box(230f, 100f, 272f, 145f), Box(280f, 100f, 321f, 145f), Box(325f, 100f, 369f, 145f),
        Box(372f, 100f, 414f, 145f), Box(418f, 100f, 460f, 145f),
    )

    @Test
    fun onlyTheCoveredCharacterIsDeleted() {
        val ink = Box(278f, 105f, 328f, 140f)
        assertTrue(InkGestures.selectCovered(ink, cjk) == listOf(1))
    }

    @Test
    fun shiftedBoxesDeleteAtMostOne() {
        val ink = Box(278f, 105f, 328f, 140f)
        val shifted = cjk.map { Box(it.left + 21f, it.top, it.right + 21f, it.bottom) }
        assertTrue(InkGestures.selectCovered(ink, shifted).size <= 1)
    }

    @Test
    fun deleteCapFollowsInkWidth() {
        assertTrue(InkGestures.maxDeleteCount(50f, 46f) == 1)
        assertTrue(InkGestures.maxDeleteCount(100f, 46f) == 2)
    }
}
