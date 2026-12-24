package com.fskeyboard.ime.ui

import android.view.View
import android.widget.LinearLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemeFrameTest {
    @Test
    fun halfDpStrokeIsAtLeastOnePixel() {
        assertEquals(1f, ThemeFrame.strokePx(0.5f, 1f), 0f)
        assertEquals(1f, ThemeFrame.strokePx(0.5f, 1.5f), 0f)
        assertEquals(3f, ThemeFrame.strokePx(1f, 3f), 0f)
    }

    @Test
    fun cornerLargerThanHeightIsClamped() {
        assertEquals(100f, ThemeFrame.clampCorner(500f, 1000f, 100f), 0f)
        assertEquals(40f, ThemeFrame.clampCorner(500f, 80f, 300f), 0f)
        assertEquals(0f, ThemeFrame.clampCorner(-5f, 80f, 300f), 0f)
        assertEquals(0f, ThemeFrame.clampCorner(20f, 0f, 0f), 0f)
    }

    @Test
    fun lineStaysInsideTheBounds() {
        val g = ThemeFrame.geometry(1080, 700, 4f, 64f)
        assertEquals(2f, g.half, 0f)
        assertEquals(64f, g.outerRadius, 0f)
        assertEquals(62f, g.lineRadius, 0f)
        assertTrue(g.half - g.stroke / 2f >= 0f)
        assertTrue(g.width - g.half + g.stroke / 2f <= g.width)
    }

    @Test
    fun squareFrameHasNoRadius() {
        val g = ThemeFrame.geometry(500, 300, 3f, 0f)
        assertEquals(0f, g.outerRadius, 0f)
        assertEquals(0f, g.lineRadius, 0f)
    }

    @Test
    fun tinyViewDoesNotGoNegative() {
        val g = ThemeFrame.geometry(2, 1, 10f, 50f)
        assertTrue(g.half <= 1f)
        assertTrue(g.outerRadius <= 1f)
        assertTrue(g.lineRadius >= 0f)
    }

    private fun layoutOf(frame: Boolean): List<IntArray> {
        val context = RuntimeEnvironment.getApplication()
        val root = ThemeFrameLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val children = (1..3).map { index ->
            View(context).also {
                root.addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 40 * index))
            }
        }
        root.setPadding(12, 0, 12, 0)
        root.setFrame(frame, 0xFF336699.toInt(), 3f, if (frame) 48f else 0f)
        root.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        return listOf(intArrayOf(root.measuredWidth, root.measuredHeight)) +
            children.map { intArrayOf(it.left, it.top, it.right, it.bottom) }
    }

    @Test
    fun frameDoesNotChangeMeasureOrPositions() {
        val off = layoutOf(false)
        val on = layoutOf(true)
        assertEquals(off.size, on.size)
        for (i in off.indices) {
            assertEquals("view $i", off[i].toList(), on[i].toList())
        }
    }
}
