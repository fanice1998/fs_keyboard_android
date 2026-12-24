package com.fskeyboard.ime.handwriting

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.ink.InkPoint
import com.fskeyboard.ime.ink.InkStroke
import com.fskeyboard.ime.keyboard.KeyboardView
import com.fskeyboard.ime.pen.PenAction
import com.fskeyboard.ime.pen.PenSources
import com.fskeyboard.ime.pen.PenTool
import com.fskeyboard.ime.ui.PanelColors
import com.fskeyboard.ime.ui.PanelLook
import com.fskeyboard.ime.ui.ThemedPanel
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.isNightMode
import com.fskeyboard.ime.ui.setPanelKeyFill

/**
 * The writing area of the handwriting keyboard. It lies over [keys], in the blank that
 * [KeyboardView.writingArea] gives, and lets every touch outside that blank through to the keys.
 * Candidates are shown in the normal candidate bar. A stroke that pauses for [IDLE_MS] is handed
 * to [onIdle]. The service owns the recognizers. A finger and a pen write the same way.
 */
internal class HandwritingView(context: Context, private val keys: KeyboardView) : ViewGroup(context), ThemedPanel {

    /** Strokes so far and the canvas size, once the pen has paused. */
    var onIdle: ((List<InkStroke>, Float, Float) -> Unit)? = null

    /** A new stroke began, so candidates on screen no longer cover all the ink. */
    var onStroke: (() -> Unit)? = null

    /** The eraser end of the pen wiped the page. */
    var onClear: (() -> Unit)? = null
    var onRetryDownload: (() -> Unit)? = null

    /** Colors of the notice and its button. The writing area itself follows [KeyboardView.writingLook]. */
    var colors: PanelColors = PanelColors.stock(isNightMode())
        set(value) {
            if (field == value) return
            field = value
            applyColors()
        }
    private val timer = Handler(Looper.getMainLooper())
    private val canvasView = InkCanvas(context)
    private val noticeRow: LinearLayout
    private val notice: TextView
    private val retry: TextView
    private val debug: TextView

    private val idle = Runnable { flush() }

    init {
        addView(canvasView)
        notice = TextView(context).apply {
            textSize = 13f
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        retry = TextView(context).apply {
            setText(R.string.handwriting_retry)
            textSize = 15f
            gravity = Gravity.CENTER
            minHeight = dp(44)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            isClickable = true
            setOnClickListener { onRetryDownload?.invoke() }
        }
        noticeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = GONE
            addView(notice, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(retry)
        }
        addView(noticeRow)
        debug = TextView(context).apply {
            textSize = 11f
            setPadding(dp(8), dp(2), dp(8), dp(2))
            visibility = GONE
        }
        addView(debug)
        applyColors()
    }

    override fun applyLook(look: PanelLook) {
        colors = look.colors
        refresh()
    }

    private fun applyColors() {
        debug.setTextColor(colors.hint)
        notice.setTextColor(colors.text)
        retry.setTextColor(colors.text)
        retry.setPanelKeyFill(colors)
        canvasView.invalidate()
    }

    /** The theme or the layout of [keys] changed. */
    fun refresh() {
        requestLayout()
        canvasView.invalidate()
    }

    /** Strokes are on the page. */
    val hasInk: Boolean get() = canvasView.hasInk

    /** A finger or pen is down on the page right now. */
    val drawing: Boolean get() = canvasView.drawing

    /** Hands the strokes to [onIdle] now instead of after the pause. */
    fun flush() {
        timer.removeCallbacks(idle)
        val strokes = canvasView.snapshot()
        if (strokes.isNotEmpty()) onIdle?.invoke(strokes, canvasView.width.toFloat(), canvasView.height.toFloat())
    }

    /** Starts the pause again, for strokes whose candidates were dropped. */
    fun recheck() {
        timer.removeCallbacks(idle)
        if (hasInk) timer.postDelayed(idle, IDLE_MS)
    }

    /** Wipes the ink and any pending recognition. */
    fun clearInk() {
        timer.removeCallbacks(idle)
        canvasView.clear()
    }

    /** Shows [message] at the top of the page. Null hides it. [canRetry] shows the retry button. */
    fun showNotice(message: String?, canRetry: Boolean = false) {
        noticeRow.visibility = if (message == null) GONE else VISIBLE
        notice.text = message.orEmpty()
        retry.visibility = if (canRetry) VISIBLE else GONE
    }

    /** Debug strip: each model's own candidates. Null hides it. */
    fun showDebug(text: String?) {
        debug.visibility = if (text == null) GONE else VISIBLE
        debug.text = text.orEmpty()
    }

    /** True once a pen (not a finger) has touched the panel. */
    val penDetected: Boolean get() = sources.detected.hasPen

    private val sources = PenSources()

    /** As large as the stage. On its own it asks for no height, so the keys decide how tall that is. */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val exact = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY
        val height = if (exact) MeasureSpec.getSize(heightMeasureSpec) else 0
        val area = keys.writingArea(width, height)
        if (area != null) {
            val across = MeasureSpec.makeMeasureSpec(area.width().toInt().coerceAtLeast(0), MeasureSpec.EXACTLY)
            val most = MeasureSpec.makeMeasureSpec(area.height().toInt().coerceAtLeast(0), MeasureSpec.AT_MOST)
            canvasView.measure(across, MeasureSpec.makeMeasureSpec(area.height().toInt().coerceAtLeast(0), MeasureSpec.EXACTLY))
            noticeRow.measure(across, most)
            debug.measure(across, most)
        }
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val area = keys.writingArea(r - l, b - t) ?: return
        val left = area.left.toInt()
        val top = area.top.toInt()
        canvasView.layout(left, top, left + canvasView.measuredWidth, top + canvasView.measuredHeight)
        noticeRow.layout(left, top, left + noticeRow.measuredWidth, top + noticeRow.measuredHeight)
        val under = if (noticeRow.visibility == GONE) top else top + noticeRow.measuredHeight
        debug.layout(left, under, left + debug.measuredWidth, under + debug.measuredHeight)
    }

    override fun onDetachedFromWindow() {
        timer.removeCallbacks(idle)
        super.onDetachedFromWindow()
    }

    private inner class InkCanvas(context: Context) : View(context) {
        private val strokes = ArrayList<MutableList<InkPoint>>()
        private val paths = ArrayList<Path>()
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = 15f * resources.displayMetrics.scaledDensity
        }
        private val hintText = context.getString(R.string.handwriting_hint)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = dp(3).toFloat()
        }
        private var current: MutableList<InkPoint>? = null

        val hasInk: Boolean get() = strokes.isNotEmpty()
        val drawing: Boolean get() = current != null

        init {
            contentDescription = context.getString(R.string.handwriting_area)
        }

        fun snapshot(): List<InkStroke> = strokes.map { InkStroke(it.toList()) }

        fun clear() {
            strokes.clear()
            paths.clear()
            current = null
            invalidate()
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val samples = sources.normalize(event)
            if (samples.isEmpty()) return false
            parent?.requestDisallowInterceptTouchEvent(true)
            for (sample in samples) {
                if (sample.tool == PenTool.ERASER) {
                    // The eraser end wipes the page.
                    if (sample.action == PenAction.DOWN) {
                        timer.removeCallbacks(idle)
                        clear()
                        onClear?.invoke()
                    }
                    continue
                }
                when (sample.action) {
                    PenAction.DOWN -> {
                        timer.removeCallbacks(idle)
                        onStroke?.invoke()
                        val points = mutableListOf(InkPoint(sample.x, sample.y, sample.timeMillis))
                        strokes.add(points)
                        current = points
                        paths.add(Path().apply { moveTo(sample.x, sample.y) })
                    }
                    PenAction.MOVE -> {
                        val points = current ?: continue
                        points.add(InkPoint(sample.x, sample.y, sample.timeMillis))
                        paths.lastOrNull()?.lineTo(sample.x, sample.y)
                    }
                    PenAction.UP -> {
                        val points = current ?: continue
                        points.add(InkPoint(sample.x, sample.y, sample.timeMillis))
                        paths.lastOrNull()?.lineTo(sample.x, sample.y)
                        current = null
                        timer.postDelayed(idle, IDLE_MS)
                    }
                    PenAction.CANCEL -> {
                        current = null
                        if (strokes.isNotEmpty()) {
                            strokes.removeAt(strokes.lastIndex)
                            paths.removeAt(paths.lastIndex)
                        }
                    }
                    else -> Unit
                }
            }
            invalidate()
            return true
        }

        private fun shape(canvas: Canvas, rect: RectF, corner: Float, path: Path?) {
            if (path != null) canvas.drawPath(path, fill) else canvas.drawRoundRect(rect, corner, corner, fill)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val look = keys.writingLook(w, h)
            val under = look.under
            fill.style = Paint.Style.FILL
            if (under != null) {
                fill.color = look.side
                shape(canvas, under, look.cornerPx, look.underPath)
            }
            fill.color = look.fill
            shape(canvas, look.face, look.cornerPx, look.facePath)
            val line = look.line
            if (line != null) {
                fill.style = Paint.Style.STROKE
                fill.strokeWidth = look.borderPx
                fill.color = look.border
                shape(canvas, line, look.lineCornerPx, look.linePath)
            }
            if (paths.isEmpty() && noticeRow.visibility == GONE) {
                hintPaint.color = look.hint
                hintPaint.typeface = look.typeface
                canvas.drawText(hintText, w / 2f, h / 2f - (hintPaint.ascent() + hintPaint.descent()) / 2f, hintPaint)
            }
            paint.color = look.ink
            for (path in paths) canvas.drawPath(path, paint)
        }
    }

    companion object {
        const val IDLE_MS = 600L
    }
}
