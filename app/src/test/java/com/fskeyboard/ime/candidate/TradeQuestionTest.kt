package com.fskeyboard.ime.candidate

import android.view.View
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.trade.Trade
import com.fskeyboard.ime.ui.AppearanceOverrides
import com.fskeyboard.ime.ui.CandidateChrome
import com.fskeyboard.ime.ui.IdleTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW")
class TradeQuestionTest {
    private val context = RuntimeEnvironment.getApplication()
    private val chrome = CandidateChrome.resolve(night = false, AppearanceOverrides.NONE)
    private val bar = CandidateBarView(context).apply { asking = Trade.SALES }

    private fun chip(source: CandidateSource) = CandidateUiState(candidates = listOf(Candidate(text = "字", source = source, span = 0)))

    private fun height(): Int {
        bar.measure(View.MeasureSpec.makeMeasureSpec(768, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        return bar.measuredHeight
    }

    @Test
    fun itAsksWhileNothingIsTyped() {
        bar.render(CandidateUiState(), chrome, idle = listOf(IdleTool.SETTINGS), mic = true)
        assertTrue(bar.asks)
        assertEquals("你常打業務行銷的詞，要排前面嗎？", bar.findViewById<TextView>(R.id.trade_question).text.toString())
        bar.render(chip(CandidateSource.SUGGESTION), chrome)
        assertTrue("the next words can wait", bar.asks)
        bar.render(CandidateUiState(), chrome, composing = true)
        assertFalse(bar.asks)
        bar.asking = null
        bar.render(CandidateUiState(), chrome)
        assertFalse(bar.asks)
    }

    @Test
    fun aCodeOrTheClipboardComesFirst() {
        for (source in listOf(CandidateSource.OTP, CandidateSource.CLIPBOARD, CandidateSource.UPDATE)) {
            bar.render(chip(source), chrome)
            assertFalse(source.name, bar.asks)
        }
    }

    @Test
    fun theBarKeepsItsHeight() {
        bar.asking = null
        bar.render(CandidateUiState(), chrome, mic = true)
        val before = height()
        bar.asking = Trade.SALES
        bar.render(CandidateUiState(), chrome, mic = true)
        assertEquals(before, height())
    }

    @Test
    fun bothAnswersArrive() {
        val answers = ArrayList<Boolean>()
        bar.onTradeAnswer = { answers += it }
        bar.render(CandidateUiState(), chrome)
        bar.findViewById<View>(R.id.trade_question_yes).performClick()
        bar.findViewById<View>(R.id.trade_question_no).performClick()
        assertEquals(listOf(true, false), answers)
    }
}
