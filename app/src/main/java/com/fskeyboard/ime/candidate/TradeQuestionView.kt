package com.fskeyboard.ime.candidate

import android.content.Context
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.trade.Trade
import com.fskeyboard.ime.ui.CandidateChrome
import com.fskeyboard.ime.ui.dp

/** Asks in the candidate bar whether the words of a trade that is typed often should come forward. */
internal class TradeQuestionView(context: Context) : LinearLayout(context) {
    var onAnswer: (Boolean) -> Unit = {}

    private val question = TextView(context).apply {
        id = R.id.trade_question
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(4), 0, dp(4), 0)
    }
    private val yes = button(R.id.trade_question_yes, R.string.trade_ask_yes) { onAnswer(true) }
    private val no = button(R.id.trade_question_no, R.string.trade_ask_no) { onAnswer(false) }

    init {
        gravity = Gravity.CENTER_VERTICAL
        addView(question, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        for (button in listOf(yes, no)) {
            addView(button, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT).apply { marginStart = dp(6) })
        }
    }

    private fun button(name: Int, label: Int, onClick: () -> Unit) = TextView(context).apply {
        id = name
        setText(label)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        gravity = Gravity.CENTER
        minWidth = dp(48)
        setPadding(dp(12), 0, dp(12), 0)
        setOnClickListener { onClick() }
    }

    fun show(trade: Trade, chrome: CandidateChrome) {
        question.text = context.getString(R.string.trade_ask, context.getString(trade.title))
        question.setTextColor(chrome.text)
        val corner = chrome.look.cornerDp
        yes.background = CandidateChips.rounded(this, chrome.selected, corner)
        yes.setTextColor(chrome.text)
        no.background = CandidateChips.rounded(this, chrome.unselected, corner)
        no.setTextColor(chrome.text)
    }
}
