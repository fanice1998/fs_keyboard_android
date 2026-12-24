package com.fskeyboard.ime.settings

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import com.fskeyboard.ime.candidate.CandidateBarView
import com.fskeyboard.ime.candidate.CandidateUiState
import com.fskeyboard.ime.keyboard.KeyIcon
import com.fskeyboard.ime.keyboard.KeyIcons
import com.fskeyboard.ime.ui.BuiltinTheme
import com.fskeyboard.ime.ui.IdleTool
import com.fskeyboard.ime.ui.ThemeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The line icons on the keys and on the tool row, drawn with the real views. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LineIconTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val paper = BuiltinTheme.PAPER.spec()

    private fun draw(view: View): Bitmap {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        return bitmap
    }

    private fun lay(view: View, width: Int) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        view.layout(0, 0, width, view.measuredHeight)
    }

    private fun keyboard(spec: ThemeSpec, panel: PreviewPanel): Bitmap {
        val preview = ThemePreview(activity)
        preview.setActive(false)
        preview.virtualWidthPx = 720
        preview.bind(spec, false, false, panel, false, activity.filesDir)
        lay(preview, 720)
        return draw(preview)
    }

    @Test
    fun everyIconIsDrawnInsideItsSquareAndLooksLikeNoOther() {
        val seen = ArrayList<Pair<KeyIcon, Bitmap>>()
        for (icon in KeyIcon.values()) {
            val bitmap = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
            KeyIcons.draw(Canvas(bitmap), icon, RectF(10f, 10f, 110f, 110f), Color.RED, Paint(Paint.ANTI_ALIAS_FLAG), scale = 1f)
            var inside = 0
            for (x in 0 until 120) for (y in 0 until 120) {
                if (Color.alpha(bitmap.getPixel(x, y)) == 0) continue
                assertTrue("$icon at $x,$y", x in 10 until 110 && y in 10 until 110)
                inside += 1
            }
            assertTrue("$icon", inside > 200)
            for ((other, picture) in seen) assertFalse("$icon and $other", bitmap.sameAs(picture))
            seen += icon to bitmap
        }
    }

    @Test
    fun theSpaceBarShowsTheIconTheWordsOrNothing() {
        fun with(words: String?) = keyboard(paper.copy(shape = paper.shape.copy(spaceText = words)), PreviewPanel.ZHUYIN)
        val pictures = listOf(with(null), with("空格"), with(""))
        for (a in pictures.indices) for (b in 0 until a) assertFalse("$a $b", pictures[a].sameAs(pictures[b]))
        // A blank bar still holds nothing after the change from words to an icon.
        assertTrue(with("").sameAs(with(" ")))
    }

    private fun toolRow(bar: CandidateBarView): List<View> {
        fun named(view: View): List<View> = when {
            view.isClickable && view.visibility == View.VISIBLE && view.contentDescription != null -> listOf(view)
            view is ViewGroup && view.visibility == View.VISIBLE -> (0 until view.childCount).flatMap { named(view.getChildAt(it)) }
            else -> emptyList()
        }
        return named(bar)
    }

    @Test
    fun theToolsAreNamedWorkAndHaveNoColorOfTheirOwn() {
        val chrome = paper.candidateChrome(false).copy(bar = Color.WHITE, text = Color.BLACK, barFill = Color.WHITE)
        for (some in IdleTool.values().toList().chunked(4)) {
            val pressed = ArrayList<IdleTool>()
            val bar = CandidateBarView(activity)
            bar.onTool = { pressed += it }
            bar.render(CandidateUiState(), chrome, idle = some)
            lay(bar, 720)
            val row = toolRow(bar)
            assertEquals(some.size, row.size)
            assertEquals(some.size, row.map { it.contentDescription }.toSet().size)
            for (tool in row) tool.performClick()
            assertEquals(some, pressed)
            for (tool in row) {
                val picture = draw(tool)
                var ink = 0
                for (x in 0 until picture.width) for (y in 0 until picture.height) {
                    val pixel = picture.getPixel(x, y)
                    if (Color.alpha(pixel) == 0) continue
                    ink += 1
                    assertEquals(0, Color.red(pixel) or Color.green(pixel) or Color.blue(pixel))
                }
                assertTrue("${tool.contentDescription}", ink > 100)
            }
        }
    }
}
