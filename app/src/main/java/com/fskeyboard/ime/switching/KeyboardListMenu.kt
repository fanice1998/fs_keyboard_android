package com.fskeyboard.ime.switching

import android.graphics.Color
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.ui.CandidateChrome
import com.fskeyboard.ime.ui.CandidateLook
import com.fskeyboard.ime.ui.dp

/**
 * The list a long press on the globe key opens: our keyboards, then the way to the others.
 * Portrait lists them in a column above the key. Landscape has little height, so there they are
 * in a row. A tap outside closes it.
 */
internal class KeyboardListMenu {
    private var popup: PopupWindow? = null

    fun dismiss() {
        popup?.dismiss()
        popup = null
    }

    fun show(
        anchor: View,
        globe: RectF,
        keyboards: List<KeyboardMode>,
        current: KeyboardMode,
        landscape: Boolean,
        chrome: CandidateChrome,
        onPick: (KeyboardMode) -> Unit,
        onOthers: () -> Unit,
    ) {
        dismiss()
        if (anchor.windowToken == null) return
        val list = content(anchor, keyboards, current, landscape, chrome, onPick, onOthers)
        list.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val window = PopupWindow(list, list.measuredWidth, list.measuredHeight, true)
        window.isOutsideTouchable = true
        window.elevation = anchor.dp(8).toFloat()
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        val place = IntArray(2)
        anchor.getLocationInWindow(place)
        val spot = KeyboardListPlace.of(
            globeLeft = globe.left,
            globeTop = globe.top,
            anchorWidth = anchor.width,
            menuWidth = list.measuredWidth,
            menuHeight = list.measuredHeight,
            margin = anchor.dp(4),
        )
        try {
            window.showAtLocation(anchor, Gravity.TOP or Gravity.START, place[0] + spot.first, place[1] + spot.second)
            popup = window
        } catch (_: RuntimeException) {
            window.dismiss()
        }
    }

    /** The list itself. Separate from the window, so a test can draw it. */
    fun content(
        anchor: View,
        keyboards: List<KeyboardMode>,
        current: KeyboardMode,
        landscape: Boolean,
        chrome: CandidateChrome,
        onPick: (KeyboardMode) -> Unit,
        onOthers: () -> Unit,
    ): LinearLayout {
        val context = anchor.context
        val corner = if (chrome.look.cornerDp == CandidateLook.DEFAULT_CORNER_DP) ROW_CORNER_DP else chrome.look.cornerDp
        val column = LinearLayout(context).apply {
            orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            val pad = dp(6)
            setPadding(pad, pad, pad, pad)
            // It floats over the keys, so it stays solid even where the candidates let the background through.
            background = rounded(chrome.unselected or 0xFF000000.toInt(), dp(corner + 5).toFloat())
        }
        fun row(text: String, chosen: Boolean, act: () -> Unit) {
            val view = TextView(context).apply {
                this.text = if (chosen) "$text  ✓" else text
                contentDescription = if (chosen) context.getString(R.string.keyboard_list_current, text) else text
                textSize = 16f
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(chrome.text)
                if (chosen) typeface = Typeface.DEFAULT_BOLD
                background = rounded(if (chosen) chrome.selected else Color.TRANSPARENT, dp(corner).toFloat())
                minHeight = dp(44)
                minWidth = dp(if (landscape) 72 else 168)
                setPadding(dp(14), 0, dp(14), 0)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dismiss()
                    act()
                }
            }
            column.addView(
                view,
                LinearLayout.LayoutParams(
                    if (landscape) LinearLayout.LayoutParams.WRAP_CONTENT else LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        for (mode in keyboards) {
            val name = when (mode) {
                KeyboardMode.LATIN -> R.string.keyboard_list_english
                KeyboardMode.HANDWRITING -> R.string.keyboard_list_handwriting
                else -> R.string.keyboard_list_zhuyin
            }
            row(context.getString(name), mode == current) { onPick(mode) }
        }
        row(context.getString(R.string.keyboard_list_others), false, onOthers)
        return column
    }

    private fun rounded(color: Int, corner: Float) = GradientDrawable().apply {
        cornerRadius = corner
        setColor(color)
    }

    private companion object {
        const val ROW_CORNER_DP = 9
    }
}

/** Where the list goes, as an offset from the key area. It sits just above the globe key. */
internal object KeyboardListPlace {
    fun of(
        globeLeft: Float,
        globeTop: Float,
        anchorWidth: Int,
        menuWidth: Int,
        menuHeight: Int,
        margin: Int,
    ): Pair<Int, Int> {
        val most = (anchorWidth - margin - menuWidth).coerceAtLeast(margin)
        val left = globeLeft.toInt().coerceIn(margin, most)
        return left to globeTop.toInt() - menuHeight - margin
    }
}
