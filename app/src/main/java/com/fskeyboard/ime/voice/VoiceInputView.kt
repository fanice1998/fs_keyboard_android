package com.fskeyboard.ime.voice

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import com.fskeyboard.ime.R
import com.fskeyboard.ime.keyboard.KeyIcon
import com.fskeyboard.ime.keyboard.KeyIcons
import com.fskeyboard.ime.ui.PanelColors
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.isNightMode
import kotlin.math.hypot

/**
 * Replaces the keys without changing their height. The microphone ends a session
 * while listening and starts one while idle. Listening has cancel and done; idle has one
 * button back to the keys.
 */
internal class VoiceInputView(context: Context) : FrameLayout(context) {

    /** Panel colors from the theme. Nothing here has a color of its own. */
    var colors: PanelColors = PanelColors.stock(isNightMode())
        set(value) {
            if (field == value) return
            field = value
            invalidate()
            cancelButton.invalidate()
            doneButton.invalidate()
            backButton.invalidate()
        }
    var onMic: () -> Unit = {}
    var onCancel: () -> Unit = {}
    var onDone: () -> Unit = {}
    var onBack: () -> Unit = {}

    /** True while preparing or listening: the two buttons are cancel and done. Otherwise one button goes back. */
    var listening: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            cancelButton.visibility = if (value) VISIBLE else GONE
            doneButton.visibility = if (value) VISIBLE else GONE
            backButton.visibility = if (value) GONE else VISIBLE
            requestLayout()
            invalidate()
        }

    /** True once the recognizer can really hear. Only then the waves show. */
    var ready: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var partial: String = ""
        set(value) {
            if (field == value) return
            field = value
            partialLayout = null
            invalidate()
        }

    /** Every change is read out for a screen reader. */
    var message: String = ""
        set(value) {
            if (field == value) return
            field = value
            invalidate()
            if (value.isNotEmpty()) announceForAccessibility(value)
        }

    /** Small print under the microphone while idle, like the error codes of a failure. */
    var detail: String = ""
        set(value) {
            if (field == value) return
            field = value
            detailLayout = null
            invalidate()
        }

    private val cancelButton = ButtonFace(context, ButtonKind.CANCEL)
    private val doneButton = ButtonFace(context, ButtonKind.DONE)
    private val backButton = ButtonFace(context, ButtonKind.BACK)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val messagePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val partialPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private var partialLayout: StaticLayout? = null
    private var partialWidth = 0
    private val detailPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var detailLayout: StaticLayout? = null
    private var detailWidth = 0
    private var micX = 0f
    private var micY = 0f
    private var micRadius = 0f

    init {
        setWillNotDraw(false)
        isClickable = true
        cancelButton.setOnClickListener { onCancel() }
        doneButton.setOnClickListener { onDone() }
        backButton.setOnClickListener { onBack() }
        cancelButton.visibility = GONE
        doneButton.visibility = GONE
        addView(cancelButton)
        addView(doneButton)
        addView(backButton)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        for (child in arrayOf(cancelButton, doneButton, backButton)) {
            child.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST),
            )
        }
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = right - left
        val height = bottom - top
        val buttonH = maxOf(dp(MIN_BUTTON_DP), minOf(dp(52), (height * 0.30f).toInt())).coerceAtMost(height)
        val margin = minOf(dp(12), (height * 0.06f).toInt())
        val t = (height - buttonH - margin).coerceAtLeast(0)
        val gap = dp(12)
        val total = (width * 0.86f).toInt().coerceAtLeast(1)
        val half = ((total - gap) / 2).coerceAtLeast(1)
        val l = (width - total) / 2
        cancelButton.layout(l, t, l + half, t + buttonH)
        doneButton.layout(l + half + gap, t, l + total, t + buttonH)
        val single = (width * 0.56f).toInt().coerceAtLeast(1)
        val sl = (width - single) / 2
        backButton.layout(sl, t, sl + single, t + buttonH)
        placeMic()
    }

    override fun onDraw(canvas: Canvas) {
        val palette = colors
        canvas.drawColor(palette.surface)
        placeMic()
        if (message.isNotEmpty()) {
            messagePaint.color = palette.hint
            messagePaint.textSize = sp(14f)
            val baseline = dp(8) - messagePaint.ascent()
            canvas.drawText(message, width / 2f, baseline, messagePaint)
        }
        if (ready) drawWaves(canvas)
        // Still preparing: the microphone is in the action color and does not ripple.
        fill.color = if (listening && !ready) palette.keyAction else palette.key
        canvas.drawCircle(micX, micY, micRadius, fill)
        KeyIcons.draw(
            canvas,
            KeyIcon.MICROPHONE,
            RectF(micX - micRadius, micY - micRadius, micX + micRadius, micY + micRadius),
            palette.text,
            iconPaint,
            scale = 0.62f,
        )
        drawPartial(canvas, palette)
        if (!listening && partial.isEmpty()) drawDetail(canvas, palette)
        if (ready && isAttachedToWindow) postInvalidateOnAnimation()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP && nearMic(event.x, event.y)) onMic()
        return true
    }

    private fun placeMic() {
        val above = (if (listening) cancelButton.top else backButton.top).toFloat()
        val room = above.coerceAtLeast(0f)
        // On a low keyboard the microphone gets smaller, so it covers neither the message above it
        // nor the line of small print below it.
        messagePaint.textSize = sp(14f)
        val header = dp(12) + messagePaint.descent() - messagePaint.ascent()
        val footer = dp(12) + sp(12f) * 1.4f
        micRadius = minOf(dp(28).toFloat(), room * 0.28f, (room - header - footer) / 2f)
            .coerceAtLeast(dp(16).toFloat())
        micX = width / 2f
        micY = maxOf(room * 0.42f, header + micRadius)
    }

    private fun drawWaves(canvas: Canvas) {
        wave.color = colors.wave
        wave.strokeWidth = dp(2).toFloat()
        val phase = (SystemClock.uptimeMillis() % WAVE_MS) / WAVE_MS.toFloat()
        for (index in 0 until 3) {
            val t = (phase + index / 3f) % 1f
            wave.alpha = ((1f - t) * 96f).toInt().coerceIn(0, 96)
            canvas.drawCircle(micX, micY, micRadius * (1.2f + t * 1.15f), wave)
        }
    }

    private fun drawPartial(canvas: Canvas, palette: PanelColors) {
        if (partial.isEmpty()) return
        val top = (micY + micRadius + dp(8)).toInt()
        val bottom = (if (listening) cancelButton.top else backButton.top) - dp(8)
        val available = bottom - top
        if (available < dp(16)) return
        partialPaint.color = palette.text
        partialPaint.textSize = sp(16f)
        val layoutWidth = (width - dp(32)).coerceAtLeast(1)
        val layout = partialLayout?.takeIf { partialWidth == layoutWidth } ?: StaticLayout.Builder
            .obtain(partial, 0, partial.length, partialPaint, layoutWidth)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
            .also {
                partialLayout = it
                partialWidth = layoutWidth
            }
        canvas.save()
        canvas.translate(dp(16).toFloat(), top.toFloat())
        canvas.clipRect(0, 0, layoutWidth, available)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawDetail(canvas: Canvas, palette: PanelColors) {
        if (detail.isEmpty()) return
        val top = (micY + micRadius + dp(8)).toInt()
        val available = backButton.top - dp(4) - top
        detailPaint.color = palette.hint
        detailPaint.textSize = sp(12f)
        val layoutWidth = (width - dp(32)).coerceAtLeast(1)
        val layout = detailLayout?.takeIf { detailWidth == layoutWidth } ?: StaticLayout.Builder
            .obtain(detail, 0, detail.length, detailPaint, layoutWidth)
            .setMaxLines(3)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
            .also {
                detailLayout = it
                detailWidth = layoutWidth
            }
        if (available < layout.getLineBottom(0)) return
        canvas.save()
        canvas.translate(dp(16).toFloat(), top.toFloat())
        canvas.clipRect(0, 0, layoutWidth, available)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun nearMic(x: Float, y: Float): Boolean {
        return hypot(x - micX, y - micY) <= micRadius * 1.25f
    }

    private fun sp(value: Float): Float {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)
    }

    private enum class ButtonKind { CANCEL, DONE, BACK }

    private inner class ButtonFace(context: Context, private val kind: ButtonKind) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        private val rect = RectF()
        private val label = context.getString(
            when (kind) {
                ButtonKind.CANCEL -> R.string.voice_cancel
                ButtonKind.DONE -> R.string.voice_done
                ButtonKind.BACK -> R.string.voice_keyboard
            },
        )

        init {
            isClickable = true
            contentDescription = label
        }

        override fun onDraw(canvas: Canvas) {
            val palette = colors
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            val radius = dp(10).toFloat()
            // Only panel colors. The key and action fills both carry the panel text color.
            paint.color = if (kind == ButtonKind.CANCEL) palette.key else palette.keyAction
            canvas.drawRoundRect(rect, radius, radius, paint)
            text.color = palette.text
            text.textSize = sp(16f)
            val baseline = height / 2f - (text.ascent() + text.descent()) / 2f
            canvas.drawText(label, width / 2f, baseline, text)
        }
    }

    private companion object {
        const val WAVE_MS = 1200L
        const val MIN_BUTTON_DP = 48
    }
}
