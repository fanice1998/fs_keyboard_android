package com.fskeyboard.ime.candidate

import android.view.View
import com.fskeyboard.ime.ui.CandidateChrome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CenterCandidateViewTest {
    private val context = RuntimeEnvironment.getApplication()
    private val chrome = CandidateChrome(
        bar = 0xFFFFFFFF.toInt(),
        selected = 0xFF3366FF.toInt(),
        unselected = 0xFFEEEEEE.toInt(),
        text = 0xFF000000.toInt(),
        prediction = 0xFF888888.toInt(),
        pressed = 0xFFCCCCCC.toInt(),
        hint = 0xFF666666.toInt(),
    )

    private fun view(width: Int = 400, height: Int = 300) = CenterCandidateView(context).also {
        it.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        it.layout(0, 0, width, height)
    }

    private fun relayout(v: View, width: Int = 400, height: Int = 300) {
        v.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        v.layout(0, 0, width, height)
    }

    private fun state(vararg texts: String) = CandidateUiState(
        candidates = texts.map { Candidate(it, engineIndex = 0) },
    )

    @Test
    fun twoCellsPerRow() {
        val v = view()
        v.render(state("一", "二", "三"), "", "", chrome)
        relayout(v)
        val chips = v.visibleChips
        assertEquals(3, chips.size)
        assertEquals(chips[0].top, chips[1].top)
        assertTrue(chips[2].top > chips[0].top)
        assertEquals(chips[0].left, chips[2].left)
    }

    @Test
    fun wideWordTakesTheRow() {
        // Robolectric measures every glyph as one pixel, so the view is narrow enough
        // for the long word to be wider than one cell.
        val v = view(width = 60)
        v.render(state("一", "這是一個非常非常非常非常長的候選詞", "二"), "", "", chrome)
        relayout(v, width = 60)
        val chips = v.visibleChips
        assertTrue(chips[1].width > chips[0].width)
        assertTrue(chips[1].top > chips[0].top)
        assertTrue(chips[2].top > chips[1].top)
    }

    @Test
    fun clickReturnsTheCandidate() {
        val v = view()
        var picked: Candidate? = null
        v.onCandidate = { picked = it }
        v.render(state("甲", "乙"), "", "", chrome)
        v.visibleChips[1].performClick()
        assertEquals("乙", picked?.text)
    }

    @Test
    fun longPressReturnsTheCandidate() {
        val v = view()
        var held: Candidate? = null
        v.onCandidateHold = { _, c -> held = c }
        v.render(state("甲", "乙"), "", "", chrome)
        v.visibleChips[0].performLongClick()
        assertEquals("甲", held?.text)
    }

    @Test
    fun clearedStateLeavesNoChips() {
        val v = view()
        v.render(state("甲", "乙"), "ㄅ", "", chrome)
        v.render(CandidateUiState(), "", "", chrome)
        assertTrue(v.visibleChips.isEmpty())
    }

    @Test
    fun changedListScrollsBackToTop() {
        val v = view(height = 120)
        val many = (1..30).map { "字$it" }.toTypedArray()
        v.render(state(*many), "", "", chrome)
        relayout(v, height = 120)
        val scroll = (0 until v.childCount).map { v.getChildAt(it) }
            .first { it is android.widget.ScrollView } as android.widget.ScrollView
        scroll.scrollTo(0, 200)
        v.render(state("新"), "", "", chrome)
        assertEquals(0, scroll.scrollY)
    }

}
