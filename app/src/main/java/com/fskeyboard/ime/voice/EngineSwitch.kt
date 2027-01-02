package com.fskeyboard.ime.voice

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.ui.PanelColors
import com.fskeyboard.ime.ui.dp
import kotlin.math.max

/** The phone's voice typing or the offline one, on top of the voice screen. Each half is as tall as a finger needs. */
@SuppressLint("ViewConstructor")
internal class EngineSwitch(context: Context, private val onChoose: (VoiceEngine) -> Unit) : LinearLayout(context) {
    private val parts = mapOf(
        VoiceEngine.PHONE to part(R.string.voice_engine_phone),
        VoiceEngine.OWN to part(R.string.voice_engine_own),
    )
    private var colors: PanelColors? = null

    var chosen: VoiceEngine? = null
        set(value) {
            field = value
            colors?.let { paint(it) }
        }

    init {
        orientation = HORIZONTAL
        for ((engine, part) in parts) {
            part.setOnClickListener { if (engine != chosen) onChoose(engine) }
            addView(part)
        }
    }

    private fun part(text: Int) = object : TextView(context) {
        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.className = "android.widget.RadioButton"
            info.isCheckable = true
            @Suppress("DEPRECATION")
            info.isChecked = isSelected
        }
    }.apply {
        setText(text)
        textSize = TEXT_SP
        gravity = Gravity.CENTER
        maxLines = 1
        minHeight = context.dp(HEIGHT_DP)
        setPadding(context.dp(16), 0, context.dp(16), 0)
        if (Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = true
        isClickable = true
        isFocusable = true
    }

    /** Both halves are as wide as the wider one. On a narrow screen with large text they share what there is. */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        for (part in parts.values) part.measure(free, free)
        val wanted = parts.values.maxOf { it.measuredWidth }
        val most = (MeasureSpec.getSize(widthMeasureSpec) - context.dp(16)) / 2
        for (part in parts.values) part.layoutParams.width = minOf(wanted, max(most, 1))
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /** From the panel's own colors: the half in use is the lighter of the two key colors, as a raised key is. */
    fun paint(palette: PanelColors) {
        colors = palette
        val light = listOf(palette.key, palette.keyAction).sortedBy { android.graphics.Color.luminance(it) }
        val radius = context.dp(SHOWN_DP / 2).toFloat()
        val inset = context.dp((HEIGHT_DP - SHOWN_DP) / 2)
        background = InsetDrawable(round(light[0], radius), 0, inset, 0, inset)
        // The inset of a background becomes padding, which would make the halves that much taller again.
        setPadding(0, 0, 0, 0)
        for ((engine, part) in parts) {
            val on = engine == chosen
            part.isSelected = on
            val gap = context.dp(3)
            part.background = if (on) InsetDrawable(round(light[1], radius - gap), gap, inset + gap, gap, inset + gap) else null
            part.setPadding(context.dp(16), 0, context.dp(16), 0)
            part.setTextColor(if (on) palette.text else palette.text and 0xFFFFFF or (QUIET shl 24))
            part.typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }

    private fun round(color: Int, radius: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
    }

    private companion object {
        const val TEXT_SP = 13f

        /** What takes a tap, and what is seen of it. */
        const val HEIGHT_DP = 44
        const val SHOWN_DP = 32
        const val QUIET = 0xB3
    }
}
