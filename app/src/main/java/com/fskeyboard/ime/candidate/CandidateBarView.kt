package com.fskeyboard.ime.candidate

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.ui.CandidateChrome
import com.fskeyboard.ime.ui.CandidateRules
import com.fskeyboard.ime.ui.IdleTool
import com.fskeyboard.ime.ui.IdleTools
import com.fskeyboard.ime.ui.ReadingPlace
import com.fskeyboard.ime.ui.dp

/**
 * Candidates in one scrolling row. The composition stays underlined in the field,
 * and a separate bubble hangs on this bar's top-left corner.
 * The text on the left is a status message, shown only when there is one.
 * The arrow on the right opens every candidate over the keys.
 * The bar is at least 40dp tall; chips are 18sp with 4dp above and below.
 * The chips are one [CandidateStrip], not a view apiece.
 */
internal class CandidateBarView(context: Context) : LinearLayout(context) {
    var onCandidate: (Candidate) -> Unit = {}
    var onExpand: () -> Unit = {}

    /** Clears the system clipboard after the user confirms the long-press prompt. */
    var onClearClipboard: () -> Unit = {}

    /** Long-press on a word opens the weight menu. The clipboard chip does not. */
    var onCandidateHold: (View, Candidate) -> Unit = { _, _ -> }

    /** Whether the candidate panel is open; flips the arrow. */
    var expanded: Boolean = false
        set(value) {
            val changed = field != value
            field = value
            expand.text = if (value) "▴" else "▾"
            expand.contentDescription = if (value) "收合候選字" else "展開候選字"
            if (!changed) return
            scroll.locked = value
            // Reset first, then stop any fling, or the old fling drags the row away again.
            scroll.scrollTo(0, 0)
            scroll.fling(0)
        }

    /** A tool button was tapped in the idle bar. */
    var onTool: (IdleTool) -> Unit = {}

    private val status = TextView(context)
    /** The reading, in front of the candidates, while the theme puts it in the bar. */
    private val reading = TextView(context)
    /** Tools shown while nothing is typed. Never over a candidate, and the bar does not change height. */
    private val tools = LinearLayout(context)
    private var toolsBuilt: List<IdleTool> = emptyList()
    private var toolColor = 0
    private val strip = CandidateStrip(context)
    private val scroll = LockableScrollView(context)
    private val expand = TextView(context)
    /** System inline autofill suggestions, in front of the candidates. */
    private val inline = LinearLayout(context)
    private var shown: List<Candidate> = emptyList()
    private val clipboardPrompt = ClipboardPrompt(this) { onClearClipboard() }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val pad = dp(8)
        setPadding(pad, dp(2), pad, dp(2))
        minimumHeight = dp(CandidateRules.barMinDp(com.fskeyboard.ime.ui.CandidateLook.STOCK, hasTools = false))

        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        status.maxLines = 1
        status.visibility = GONE
        inline.orientation = HORIZONTAL
        inline.gravity = Gravity.CENTER_VERTICAL
        inline.visibility = GONE
        addView(inline, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(status, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        reading.setTextSize(TypedValue.COMPLEX_UNIT_SP, CandidateRules.READING_SP.toFloat())
        reading.maxLines = 1
        reading.visibility = GONE
        reading.setPadding(dp(4), 0, dp(8), 0)
        addView(reading, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        tools.orientation = HORIZONTAL
        tools.gravity = Gravity.CENTER_VERTICAL
        tools.visibility = GONE
        addView(tools, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))

        strip.onCandidate = { onCandidate(it) }
        strip.onClipboardHold = { clipboardPrompt.show() }
        strip.onCandidateHold = { candidate -> onCandidateHold(strip, candidate) }
        scroll.isHorizontalScrollBarEnabled = false
        scroll.addView(strip, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        addView(scroll, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))

        sideKey(expand, "▾", "展開候選字") { onExpand() }
        expand.visibility = INVISIBLE
    }

    /**
     * [place] and [readingText] decide whether the reading sits in front of the candidates.
     * [idle] are the tools to show when the row has nothing else to say, already filtered for the field.
     * [composing] is true while there is unconfirmed text.
     */
    fun render(
        state: CandidateUiState,
        chrome: CandidateChrome,
        place: ReadingPlace = ReadingPlace.BUBBLE,
        readingText: String = "",
        idle: List<IdleTool> = emptyList(),
        composing: Boolean = false,
    ) {
        setBackgroundColor(chrome.barFill)
        val wantedMin = dp(CandidateRules.barMinDp(chrome.look, hasTools = idle.isNotEmpty()))
        if (minimumHeight != wantedMin) minimumHeight = wantedMin
        val barReading = CandidateRules.readingForBar(readingText)
        val readingOn = CandidateRules.barReadingShown(place, barReading) && state.message.isEmpty()
        reading.text = barReading
        reading.setTextColor(chrome.text)
        reading.visibility = if (readingOn) VISIBLE else GONE
        val toolsOn = IdleTools.showing(
            tools = idle,
            candidatesEmpty = state.candidates.isEmpty(),
            messageEmpty = state.message.isEmpty(),
            inlineSuggestions = hasInlineSuggestions,
            composing = composing,
        )
        showTools(idle, chrome, toolsOn)
        status.setTextColor(chrome.hint)
        status.text = state.message
        status.visibility = if (state.message.isEmpty()) GONE else VISIBLE
        // The empty strip gives its width to the tools while they show.
        scroll.visibility = if (state.message.isEmpty() && !toolsOn) VISIBLE else GONE
        expand.setTextColor(chrome.text)
        (expand.background as? GradientDrawable)?.setColor(chrome.selected)
        val clipboard = state.candidates.singleOrNull()?.source == CandidateSource.CLIPBOARD
        val chipsOnly = state.candidates.isNotEmpty() && state.candidates.all {
            it.source == CandidateSource.CLIPBOARD || it.source == CandidateSource.OTP
        }
        expand.visibility = when {
            clipboard || chipsOnly -> GONE
            state.candidates.isEmpty() -> INVISIBLE
            else -> VISIBLE
        }
        placeStrip(clipboard)
        if (!clipboard) clipboardPrompt.dismiss()
        val changed = shown != state.candidates
        shown = state.candidates
        strip.show(state.candidates, chrome, state.openSyllables)
        if (changed) scroll.scrollTo(0, 0)
    }

    val hasInlineSuggestions: Boolean get() = inline.childCount > 0

    private fun showTools(list: List<IdleTool>, chrome: CandidateChrome, visible: Boolean) {
        if (list != toolsBuilt) {
            toolsBuilt = list
            tools.removeAllViews()
            // New buttons start in the system's text color, so they are colored below even when the theme is the same.
            toolColor = 0
            for (tool in list) tools.addView(toolButton(tool), LayoutParams(dp(IdleTools.MIN_WIDTH_DP), dp(IdleTools.MIN_HEIGHT_DP)))
        }
        if (toolColor != chrome.text) {
            toolColor = chrome.text
            for (i in 0 until tools.childCount) (tools.getChildAt(i) as? TextView)?.setTextColor(chrome.text)
        }
        // GONE on the tool row and the strip are swapped in one pass, so the bar keeps its height.
        tools.visibility = if (visible) VISIBLE else GONE
    }

    private fun toolButton(tool: IdleTool): TextView = TextView(context).apply {
        text = when (tool) {
            IdleTool.EMOJI -> "😀"
            IdleTool.HANDWRITING -> "✍"
            IdleTool.VOICE -> "🎤"
            IdleTool.CLIPBOARD -> "📋"
            IdleTool.SETTINGS -> "⚙"
            IdleTool.HIDE -> "⌄"
            IdleTool.SWITCH_THEME -> "🎨"
        }
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        gravity = Gravity.CENTER
        minWidth = dp(IdleTools.MIN_WIDTH_DP)
        minHeight = dp(IdleTools.MIN_HEIGHT_DP)
        contentDescription = context.getString(
            when (tool) {
                IdleTool.EMOJI -> R.string.idle_tool_emoji
                IdleTool.HANDWRITING -> R.string.idle_tool_handwriting
                IdleTool.VOICE -> R.string.idle_tool_voice
                IdleTool.CLIPBOARD -> R.string.idle_tool_clipboard
                IdleTool.SETTINGS -> R.string.idle_tool_settings
                IdleTool.HIDE -> R.string.idle_tool_hide
                IdleTool.SWITCH_THEME -> R.string.idle_tool_switch_theme
            },
        )
        isClickable = true
        setOnClickListener { onTool(tool) }
    }

    /** Replaces the inline autofill suggestion views. An empty list removes them. */
    fun setInlineSuggestions(views: List<View>) {
        inline.removeAllViews()
        for (view in views) {
            inline.addView(
                view,
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(4)
                },
            )
        }
        inline.visibility = if (views.isEmpty()) GONE else VISIBLE
    }

    override fun onDetachedFromWindow() {
        clipboardPrompt.dismiss()
        super.onDetachedFromWindow()
    }

    /** A clipboard chip is one short row, so it sits in the middle instead of at the leading edge. */
    private fun placeStrip(clipboard: Boolean) {
        val params = strip.layoutParams as? FrameLayout.LayoutParams ?: return
        val gravity = if (clipboard) Gravity.CENTER else Gravity.CENTER_VERTICAL or Gravity.START
        if (params.gravity == gravity) return
        params.gravity = gravity
        strip.layoutParams = params
    }

    /**
     * A scroll view that can be frozen. While [locked] it neither drags nor flings,
     * and accessibility scroll actions do nothing. Taps still reach the strip.
     */
    private class LockableScrollView(context: Context) : HorizontalScrollView(context) {
        var locked = false

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            return !locked && super.onInterceptTouchEvent(ev)
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            return !locked && super.onTouchEvent(ev)
        }

        override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
            if (locked && action in SCROLL_ACTIONS) return false
            return super.performAccessibilityAction(action, arguments)
        }

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            if (!locked) return
            info.isScrollable = false
            for (action in SCROLL_ACTIONS) {
                info.removeAction(AccessibilityNodeInfo.AccessibilityAction(action, null))
            }
        }

        private companion object {
            val SCROLL_ACTIONS = intArrayOf(
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD,
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT.id,
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.id,
            )
        }
    }

    private fun sideKey(view: TextView, label: String, description: String, onClick: () -> Unit) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        view.gravity = Gravity.CENTER
        view.minWidth = dp(40)
        view.setPadding(dp(8), dp(4), dp(8), dp(4))
        view.background = CandidateChips.rounded(this, 0)
        view.text = label
        view.contentDescription = description
        view.setOnClickListener { onClick() }
        addView(
            view,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(4)
            },
        )
    }
}
