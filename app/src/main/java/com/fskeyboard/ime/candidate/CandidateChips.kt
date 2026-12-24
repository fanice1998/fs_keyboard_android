package com.fskeyboard.ime.candidate

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.TextView
import com.fskeyboard.ime.ui.CandidateChrome
import com.fskeyboard.ime.ui.CandidateLook
import com.fskeyboard.ime.ui.CandidateRules
import com.fskeyboard.ime.ui.CandidateStyle
import com.fskeyboard.ime.ui.candidateFaceFill
import com.fskeyboard.ime.ui.colorsMatch
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.haloColor

/** The candidate button shared by the bar and the expanded panel. */
internal object CandidateChips {
    fun create(host: View): TextView {
        return HaloChip(host.context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(host.dp(8), 0, host.dp(8), 0)
            background = rounded(host, 0)
        }
    }

    fun bind(
        view: TextView,
        candidate: Candidate,
        emphasized: Boolean,
        chrome: CandidateChrome,
        onClick: (Candidate) -> Unit,
        onLongClick: ((Candidate) -> Unit)? = null,
    ) {
        val fill = candidateFaceFill(
            chrome,
            completion = candidate.completion,
            clipboard = candidate.source == CandidateSource.CLIPBOARD,
            emphasized = emphasized,
        )
        val look = chrome.look
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, CandidateRules.panelSp(look))
        view.setTextColor(chrome.text)
        // Without a box the text sits on the bar, and that is what the halo has to compare with.
        val boxed = look.boxed || candidate.source == CandidateSource.CLIPBOARD
        val face = if (boxed) fill else chrome.bar
        if (view is HaloChip) {
            view.chipFill = face
            view.lineColor = if (look.style == CandidateStyle.LINE && emphasized && !boxed) chrome.line else 0
        }
        view.text = labelOf(candidate)
        view.contentDescription = candidate.text
        view.setOnClickListener { onClick(candidate) }
        if (onLongClick == null || candidate.source == CandidateSource.CLIPBOARD) {
            view.setOnLongClickListener(null)
            view.isLongClickable = false
        } else {
            view.isLongClickable = true
            view.setOnLongClickListener {
                onLongClick(candidate)
                true
            }
        }
        (view.background as? GradientDrawable)?.apply {
            setColor(if (boxed) fill else 0x00000000)
            cornerRadius = view.dp(look.cornerDp).toFloat()
        }
    }

    fun labelOf(candidate: Candidate): String = candidate.visibleLabel()

    fun rounded(host: View, color: Int, cornerDp: Int = CandidateLook.DEFAULT_CORNER_DP): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = host.dp(cornerDp).toFloat()
            setColor(color)
        }
    }
}

/** Strokes the label, then fills it, when the chip face and the text are too close. */
private class HaloChip(context: Context) : TextView(context) {
    var chipFill: Int = 0

    /** The accent line under the chosen word. 0 draws none. */
    var lineColor: Int = 0
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    private val linePaint = Paint()

    override fun onDraw(canvas: Canvas) {
        drawText(canvas)
        if (lineColor != 0) {
            val thick = CandidateRules.LINE_DP * resources.displayMetrics.density
            linePaint.color = lineColor
            canvas.drawRect(width * 0.1f, height - thick, width * 0.9f, height.toFloat(), linePaint)
        }
    }

    private fun drawText(canvas: Canvas) {
        val user = currentTextColor
        val textLayout = layout
        if (textLayout == null || !colorsMatch(user, chipFill)) {
            super.onDraw(canvas)
            return
        }
        // TextView.onDraw paints with the current text color, so the halo has to be drawn here.
        val paint = paint
        val savedStyle = paint.style
        val savedWidth = paint.strokeWidth
        val savedJoin = paint.strokeJoin
        val savedColor = paint.color
        drawLabel(canvas, textLayout, haloColor(chipFill), stroke = true)
        drawLabel(canvas, textLayout, user, stroke = false)
        paint.style = savedStyle
        paint.strokeWidth = savedWidth
        paint.strokeJoin = savedJoin
        paint.color = savedColor
    }

    private fun drawLabel(canvas: Canvas, textLayout: android.text.Layout, color: Int, stroke: Boolean) {
        val paint = paint
        paint.color = color
        if (stroke) {
            paint.style = Paint.Style.STROKE
            paint.strokeJoin = Paint.Join.ROUND
            paint.strokeWidth = 3f * resources.displayMetrics.density
        } else {
            paint.style = Paint.Style.FILL
            paint.strokeWidth = 0f
        }
        val inner = height - extendedPaddingTop - extendedPaddingBottom
        val dy = extendedPaddingTop + (inner - textLayout.height) / 2f
        canvas.save()
        canvas.translate(compoundPaddingLeft.toFloat(), dy)
        textLayout.draw(canvas)
        canvas.restore()
    }
}
