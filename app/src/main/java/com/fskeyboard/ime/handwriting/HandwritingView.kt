package com.fskeyboard.ime.handwriting

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.fskeyboard.ime.emoji.panelHeightPx
import com.fskeyboard.ime.ink.InkPoint
import com.fskeyboard.ime.ink.InkStroke
import com.fskeyboard.ime.keyboard.KeyboardHeight
import com.fskeyboard.ime.pen.PenAction
import com.fskeyboard.ime.pen.PenSources
import com.fskeyboard.ime.pen.PenTool
import com.fskeyboard.ime.ui.PanelColors
import com.fskeyboard.ime.ui.setPanelKeyFill
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.isNightMode

/**
 * Handwriting panel laid over the key stage. Candidates are shown in the normal candidate bar.
 * A stroke that pauses for [IDLE_MS] is handed to [onIdle]. The service owns the recognizers.
 */
internal class HandwritingView(context: Context) : LinearLayout(context) {

    var rowHeightDp: Int = KeyboardHeight.DEFAULT_ROW_DP
        set(value) {
            val next = KeyboardHeight.clamp(value)
            if (field == next) return
            field = next
            requestLayout()
        }

    var landscapeRowDp: Int = KeyboardHeight.DEFAULT_LANDSCAPE_ROW_DP
        set(value) {
            val next = KeyboardHeight.clampLandscape(value)
            if (field == next) return
            field = next
            requestLayout()
        }

    /** Strokes so far and the canvas size, once the pen has paused. */
    var onIdle: ((List<InkStroke>, Float, Float) -> Unit)? = null
    var onClear: (() -> Unit)? = null
    var onSpace: (() -> Unit)? = null
    var onDelete: (() -> Unit)? = null
    var onEnter: (() -> Unit)? = null
    var onExit: (() -> Unit)? = null
    var onRetryDownload: (() -> Unit)? = null

    /** Panel colors from the theme. The pen color stays [INK_COLOR] territory and is not touched here. */
    var colors: PanelColors = PanelColors.stock(isNightMode())
        set(value) {
            if (field == value) return
            field = value
            applyColors()
        }
    private val palette: PanelColors get() = colors
    private val buttons = ArrayList<TextView>()
    private val handler = Handler(Looper.getMainLooper())
    private val canvasView = InkCanvas(context)
    private val notice: TextView
    private val retry: TextView
    private val debug: TextView

    private val idle = Runnable {
        val strokes = canvasView.snapshot()
        if (strokes.isNotEmpty()) onIdle?.invoke(strokes, canvasView.width.toFloat(), canvasView.height.toFloat())
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(palette.surface)
        debug = TextView(context).apply {
            textSize = 11f
            setTextColor(palette.hint)
            setPadding(dp(8), dp(2), dp(8), dp(2))
            visibility = GONE
        }
        addView(debug, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val noticeRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = GONE
        }
        notice = TextView(context).apply {
            textSize = 13f
            setTextColor(palette.text)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        retry = button("重試") { onRetryDownload?.invoke() }
        noticeRow.addView(notice, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        noticeRow.addView(retry)
        noticeRow.addView(button("注音") { onExit?.invoke() })
        addView(noticeRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        noticeRow.tag = "notice"

        addView(canvasView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        val bottom = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun add(label: String, block: () -> Unit) {
            bottom.addView(button(label, block), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        add("清除") { clearInk(); onClear?.invoke() }
        add("空白") { clearInk(); onSpace?.invoke() }
        add("刪除") { clearInk(); onDelete?.invoke() }
        add("換行") { clearInk(); onEnter?.invoke() }
        add("注音") { onExit?.invoke() }
        addView(bottom, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun button(label: String, block: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 15f
        gravity = Gravity.CENTER
        setTextColor(palette.text)
        setPadding(dp(8), dp(10), dp(8), dp(10))
        setPanelKeyFill(palette)
        isClickable = true
        setOnClickListener { block() }
        buttons += this
    }

    private fun applyColors() {
        setBackgroundColor(colors.surface)
        debug.setTextColor(colors.hint)
        notice.setTextColor(colors.text)
        for (button in buttons) {
            button.setTextColor(colors.text)
            button.setPanelKeyFill(colors)
        }
        canvasView.applyColors()
    }

    /** Wipes the ink and any pending recognition. */
    fun clearInk() {
        handler.removeCallbacks(idle)
        canvasView.clear()
    }

    /** Shows [message] above the canvas. Null hides it. [canRetry] shows the retry button. */
    fun showNotice(message: String?, canRetry: Boolean = false) {
        val row = findViewWithTag<View>("notice")
        row?.visibility = if (message == null) GONE else VISIBLE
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

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val metrics = resources.displayMetrics
        val height = panelHeightPx(
            landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
            rowDp = rowHeightDp,
            landscapeRowDp = landscapeRowDp,
            screenHeightPx = metrics.heightPixels,
            density = metrics.density,
        )
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
        setMeasuredDimension(width, height)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(idle)
        super.onDetachedFromWindow()
    }

    private inner class InkCanvas(context: Context) : View(context) {
        private val strokes = ArrayList<MutableList<InkPoint>>()
        private val paths = ArrayList<Path>()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = palette.text
            strokeWidth = dp(3).toFloat()
        }
        private var current: MutableList<InkPoint>? = null

        init {
            setBackgroundColor(colors.inkPad)
        }

        fun applyColors() {
            setBackgroundColor(colors.inkPad)
            paint.color = colors.text
            invalidate()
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
                        handler.removeCallbacks(idle)
                        clear()
                        onClear?.invoke()
                    }
                    continue
                }
                when (sample.action) {
                    PenAction.DOWN -> {
                        handler.removeCallbacks(idle)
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
                        handler.postDelayed(idle, IDLE_MS)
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

        override fun onDraw(canvas: Canvas) {
            for (path in paths) canvas.drawPath(path, paint)
        }
    }

    companion object {
        const val IDLE_MS = 600L
    }
}
