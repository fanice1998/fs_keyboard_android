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
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyIcon
import com.fskeyboard.ime.keyboard.KeyIcons
import com.fskeyboard.ime.keyboard.KeyRole
import com.fskeyboard.ime.keyboard.KeySpec
import com.fskeyboard.ime.keyboard.KeyboardView
import com.fskeyboard.ime.keyboard.PlacedKey
import com.fskeyboard.ime.ui.PanelColors
import com.fskeyboard.ime.ui.PanelLook
import com.fskeyboard.ime.ui.ResolvedKeyboard
import com.fskeyboard.ime.ui.ThemedPanel
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.isNightMode
import kotlin.math.hypot

/**
 * Replaces the keys without changing their height. The microphone ends a session
 * while listening and starts one while idle. Listening has cancel and done; idle has one
 * button back to the keys.
 */
internal class VoiceInputView(context: Context) : FrameLayout(context), ThemedPanel {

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
            placeKeys()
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
    // The layout centers the words. A centered paint on top of that would move them half their width left.
    private val partialPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var partialLayout: StaticLayout? = null
    private var partialWidth = 0
    private val detailPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var detailLayout: StaticLayout? = null
    private var detailWidth = 0
    private var micX = 0f
    private var micY = 0f
    private var micRadius = 0f

    /** The look of the keys. Null draws the buttons the way they were before themes. */
    private var keyLook: ResolvedKeyboard? = null

    /** Draws the buttons and the microphone as keys once the theme was changed. */
    private val keys = KeyboardView(context).apply {
        placed = emptyList()
        backdropOutside = true
        vibrationEnabled = false
        keyPreviewEnabled = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = GONE
        onKey = { action ->
            when (action) {
                MIC -> onMic()
                CANCEL -> onCancel()
                BACK -> onBack()
                else -> onDone()
            }
        }
    }

    override fun applyLook(look: PanelLook) {
        keyLook = look.keys
        look.keys?.let { keys.applyAppearance(it, look.night) }
        keys.visibility = if (look.keys != null) VISIBLE else GONE
        colors = look.colors
        placeKeys()
        invalidate()
        for (button in arrayOf(cancelButton, doneButton, backButton)) button.invalidate()
    }

    /** Hands the visible buttons and the microphone to [keys], where they were laid out. */
    private fun placeKeys() {
        if (keyLook == null || width == 0) return
        fun button(face: ButtonFace, action: KeyAction, role: KeyRole) = PlacedKey(
            KeySpec(face.contentDescription.toString(), action, role = role),
            RectF(face.left.toFloat(), face.top.toFloat(), face.right.toFloat(), face.bottom.toFloat()),
        )
        val reach = micRadius * 1.25f
        // The usual gap between keys comes off the cell again.
        val cell = micRadius + dp(3)
        val mic = PlacedKey(
            // Still preparing: the microphone looks held down and does not ripple.
            KeySpec("", MIC, icon = KeyIcon.MICROPHONE, highlighted = listening && !ready),
            RectF(micX - cell, micY - cell, micX + cell, micY + cell),
            RectF(micX - reach, micY - reach, micX + reach, micY + reach),
            round = true,
        )
        keys.placed = if (listening) {
            // Done takes the theme's Enter color: it is what sends the words.
            listOf(mic, button(cancelButton, CANCEL, KeyRole.NORMAL), button(doneButton, KeyAction.Enter, KeyRole.ACTION))
        } else {
            listOf(mic, button(backButton, BACK, KeyRole.ACTION))
        }
    }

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
        addView(keys)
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
        keys.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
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
        keys.layout(0, 0, width, height)
        placeKeys()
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
        if (keyLook == null) drawMic(canvas, palette)
        drawPartial(canvas, palette)
        if (!listening && partial.isEmpty()) drawDetail(canvas, palette)
        if (ready && isAttachedToWindow) postInvalidateOnAnimation()
    }

    private fun drawMic(canvas: Canvas, palette: PanelColors) {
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
            // Themed, the keys over this view draw it. The view stays for a screen reader.
            if (keyLook != null) return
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
        val MIC = KeyAction.Panel("mic")
        val CANCEL = KeyAction.Panel("cancel")
        val BACK = KeyAction.Panel("back")
    }
}
