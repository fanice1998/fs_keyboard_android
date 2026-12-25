package com.fskeyboard.ime.settings

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.view.View
import com.fskeyboard.ime.ui.dp

/** A short line of text with one vector stroke on it. [play] draws the stroke once. */
internal class GestureDemoView(context: Context) : View(context) {
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = android.util.TypedValue.applyDimension(
            android.util.TypedValue.COMPLEX_UNIT_SP,
            24f,
            resources.displayMetrics,
        )
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = dp(3).toFloat()
    }
    private val full = Path()
    private val partial = Path()

    init {
        toned(TonePart.TEXT) {
            textPaint.color = it.text
            strokePaint.color = it.accent
            invalidate()
        }
    }

    private var length = 0f
    private var progress = 1f
    private var animator: ValueAnimator? = null
    private var demo: GestureDemo? = null

    fun bind(demo: GestureDemo, description: CharSequence) {
        this.demo = demo
        contentDescription = description
        requestLayout()
        invalidate()
    }

    /** Draws the stroke once. Without system animations the finished drawing stays up. */
    fun play() {
        animator?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) {
            progress = 1f
            invalidate()
            return
        }
        progress = 0f
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val metrics = textPaint.fontMetrics
        val height = (metrics.descent - metrics.ascent).toInt() + dp(16)
        setMeasuredDimension(getDefaultSize(0, widthMeasureSpec), resolveSize(height, heightMeasureSpec))
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        progress = 1f
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val demo = this.demo ?: return
        val text = demo.text
        val textWidth = textPaint.measureText(text)
        val left = (width - textWidth) / 2f
        val metrics = textPaint.fontMetrics
        val lineTop = (height - (metrics.descent - metrics.ascent)) / 2f
        val baseline = lineTop - metrics.ascent
        canvas.drawText(text, left, baseline, textPaint)

        val from = left + textPaint.measureText(text, 0, demo.from)
        val to = left + textPaint.measureText(text, 0, demo.to)
        val lineHeight = metrics.descent - metrics.ascent
        full.rewind()
        val p = demo.points
        var i = 0
        while (i + 1 < p.size) {
            val x = from + p[i] * (to - from)
            val y = lineTop + p[i + 1] * lineHeight
            if (i == 0) full.moveTo(x, y) else full.lineTo(x, y)
            i += 2
        }
        if (progress >= 1f) {
            canvas.drawPath(full, strokePaint)
            return
        }
        val measure = PathMeasure(full, false)
        length = measure.length
        partial.rewind()
        measure.getSegment(0f, length * progress, partial, true)
        canvas.drawPath(partial, strokePaint)
    }
}
