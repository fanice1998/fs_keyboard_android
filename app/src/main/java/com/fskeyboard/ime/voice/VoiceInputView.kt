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
import kotlin.math.asin
import kotlin.math.hypot

/**
 * Replaces the keys without changing their height. The microphone ends a session
 * while listening and starts one while idle. Listening has cancel and done; idle has one
 * button back to the keys. On top is the switch between the two engines, always one tap away.
 * While the offline model is not on the phone, [model] takes the place of the microphone.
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
            getButton.invalidate()
            engineSwitch.paint(value)
        }
    var onMic: () -> Unit = {}
    var onCancel: () -> Unit = {}
    var onDone: () -> Unit = {}
    var onBack: () -> Unit = {}
    var onGet: () -> Unit = {}
    var onEngine: (VoiceEngine) -> Unit = {}

    /** Which engine listens. Null hides the switch, where there is only one. */
    var engine: VoiceEngine? = null
        set(value) {
            if (field == value) return
            field = value
            engineSwitch.visibility = if (value != null) VISIBLE else GONE
            engineSwitch.chosen = value
            requestLayout()
            invalidate()
        }

    /** Where the offline model stands, while it is wanted and not there. Null shows the microphone. */
    var model: VoiceModelState? = null
        set(value) {
            if (field == value) return
            val buttons = value?.offers != field?.offers || (value == null) != (field == null)
            field = value
            nameGetButton()
            if (buttons) {
                showButtons()
                requestLayout()
            }
            placeKeys()
            invalidate()
        }

    /** How big the download is, for its button. */
    var downloadMegabytes: Int = 0
        set(value) {
            field = value
            nameGetButton()
        }

    private fun nameGetButton() {
        getButton.label =
            if (model == VoiceModelState.Failed) context.getString(R.string.voice_get_again) else context.getString(R.string.voice_get, downloadMegabytes)
    }

    /** Whether there is something to press for it. */
    private val VoiceModelState.offers: Boolean get() = this == VoiceModelState.Missing || this == VoiceModelState.Failed

    /** True while preparing or listening: the two buttons are cancel and done. Otherwise one button goes back. */
    var listening: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            showButtons()
            requestLayout()
            invalidate()
        }

    private fun showButtons() {
        cancelButton.visibility = if (listening) VISIBLE else GONE
        doneButton.visibility = if (listening) VISIBLE else GONE
        backButton.visibility = if (listening) GONE else VISIBLE
        getButton.visibility = if (!listening && model?.offers == true) VISIBLE else GONE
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
            invalidate()
        }

    private val cancelButton = ButtonFace(context, ButtonKind.CANCEL)
    private val doneButton = ButtonFace(context, ButtonKind.DONE)
    private val backButton = ButtonFace(context, ButtonKind.BACK)
    private val getButton = ButtonFace(context, ButtonKind.GET)
    private val engineSwitch = EngineSwitch(context) { onEngine(it) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply { 
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val progress = RectF()
    private val arc = RectF()
    private val messagePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    // The layout centers the words. A centered paint on top of that would move them half their width left.
    private val partialPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var partialLayout: StaticLayout? = null
    private var partialWidth = 0
    private var partialSingle = false
    private var wordsSize = 0f
    private var oneLine = 0f
    private var twoLines = 0f
    private val detailPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var micX = 0f
    private var micY = 0f
    private var micRadius = 0f

    /** Where the message stands, and the lowest line of everything above the microphone. */
    private var messageX = 0f
    private var messageBaseline = 0f
    private var messageRoom = 0f
    private var headerBottom = 0f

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
                else -> if (listening) onDone() else onGet()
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
        engineSwitch.paint(colors)
        for (button in arrayOf(cancelButton, doneButton, backButton, getButton)) button.invalidate()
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
        keys.placed = when {
            // What one came for takes the theme's Enter color: sending the words, or getting the model.
            listening -> listOf(mic, button(cancelButton, CANCEL, KeyRole.NORMAL), button(doneButton, KeyAction.Enter, KeyRole.ACTION))
            model?.offers == true -> listOf(button(backButton, BACK, KeyRole.NORMAL), button(getButton, KeyAction.Enter, KeyRole.ACTION))
            model != null -> listOf(button(backButton, BACK, KeyRole.ACTION))
            else -> listOf(mic, button(backButton, BACK, KeyRole.ACTION))
        }
    }

    init {
        setWillNotDraw(false)
        isClickable = true
        cancelButton.setOnClickListener { onCancel() }
        doneButton.setOnClickListener { onDone() }
        backButton.setOnClickListener { onBack() }
        getButton.setOnClickListener { onGet() }
        showButtons()
        addView(cancelButton)
        addView(doneButton)
        addView(backButton)
        addView(getButton)
        addView(keys)
        // Over the keys of a theme, which would take its taps.
        addView(engineSwitch)
        engineSwitch.visibility = GONE
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        for (child in arrayOf(cancelButton, doneButton, backButton, getButton, engineSwitch)) {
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
        if (getButton.visibility == VISIBLE) {
            backButton.layout(l, t, l + half, t + buttonH)
            getButton.layout(l + half + gap, t, l + total, t + buttonH)
        } else {
            val single = (width * 0.56f).toInt().coerceAtLeast(1)
            val sl = (width - single) / 2
            backButton.layout(sl, t, sl + single, t + buttonH)
        }
        placeHeader(width)
        placeMic()
        keys.layout(0, 0, width, height)
        placeKeys()
    }

    override fun onDraw(canvas: Canvas) {
        val palette = colors
        canvas.drawColor(palette.surface)
        placeHeader(width)
        placeMic()
        // On a low screen no line fits under the microphone. Then the words take the place of the message.
        val onTop = partial.isNotEmpty() && partialRoom() < wordsHigh(1)
        if (onTop) {
            val words = TextUtils.ellipsize(partial, partialPaint, messageRoom, TextUtils.TruncateAt.START).toString()
            partialPaint.color = palette.text
            canvas.drawText(words, messageX - partialPaint.measureText(words) / 2f, messageBaseline, partialPaint)
        } else if (message.isNotEmpty()) {
            messagePaint.color = palette.hint
            canvas.drawText(message, messageX, messageBaseline, messagePaint)
        }
        val waiting = model
        if (waiting != null && !listening) {
            if (waiting is VoiceModelState.Coming) drawProgress(canvas, palette, waiting.percent)
            drawDetail(canvas, palette)
            return
        }
        if (ready) drawWaves(canvas)
        if (keyLook == null) drawMic(canvas, palette)
        if (!onTop) drawPartial(canvas, palette)
        if (!listening && partial.isEmpty()) drawDetail(canvas, palette)
        if (ready && isAttachedToWindow) postInvalidateOnAnimation()
    }

    /** How much of the model has come, where the microphone will be. */
    private fun drawProgress(canvas: Canvas, palette: PanelColors, percent: Int) {
        val half = minOf(dp(120).toFloat(), width * 0.3f)
        val thick = dp(3).toFloat()
        progress.set(micX - half, micY - thick, micX + half, micY + thick)
        fill.color = palette.keyAction
        canvas.drawRoundRect(progress, thick, thick, fill)
        progress.right = progress.left + maxOf(thick * 2, progress.width() * percent / 100f)
        fill.color = palette.wave
        canvas.drawRoundRect(progress, thick, thick, fill)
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
        if (event.actionMasked == MotionEvent.ACTION_UP && (model == null || listening) && nearMic(event.x, event.y)) onMic()
        return true
    }

    /**
     * The switch and the message. They stand under each other, and on a wide and low screen side by side. The
     * message gets smaller before it runs into something.
     */
    private fun placeHeader(width: Int) {
        val shown = engineSwitch.visibility != GONE
        val wide = width > height * 2
        val side = dp(16)
        val switchW = if (shown) engineSwitch.measuredWidth else 0
        val switchH = if (shown) engineSwitch.measuredHeight else 0
        val top = if (shown) dp(2) else 0
        val left = if (wide) side else (width - switchW) / 2
        if (shown) engineSwitch.layout(left, top, left + switchW, top + switchH)
        messagePaint.textSize = sp(14f)
        // In the middle of the screen, or of what the switch leaves when the middle is too narrow.
        val beside = wide && shown
        val from = if (beside) left + switchW + dp(12) else side
        var center = width / 2f
        var room = 2 * minOf(center - from, width - side - center)
        val need = messagePaint.measureText(message)
        if (beside && need > room) {
            center = (from + width - side) / 2f
            room = (width - side - from).toFloat()
        }
        if (need > room) messagePaint.textSize *= (room / need).coerceAtLeast(0.6f)
        messageX = center
        messageRoom = room
        val line = messagePaint.descent() - messagePaint.ascent()
        val messageTop = when {
            beside -> top + (switchH - line) / 2f
            shown -> (top + switchH).toFloat()
            else -> dp(8).toFloat()
        }
        messageBaseline = messageTop - messagePaint.ascent()
        headerBottom = maxOf(messageTop + line, (top + switchH).toFloat())
    }

    private fun placeMic() {
        val room = (if (listening) cancelButton.top else backButton.top).coerceAtLeast(0).toFloat()
        // On a low keyboard the microphone gets smaller, so it covers neither the message above it
        // nor the two lines below it.
        partialPaint.textSize = sp(16f)
        val lines = wordsHigh(2) + dp(10)
        val above = headerBottom + dp(6)
        micRadius = minOf(dp(28).toFloat(), (room - above - lines) / 2f).coerceAtLeast(dp(16).toFloat())
        micX = width / 2f
        // With more room than it needs, it stands in the middle of it.
        micY = above + micRadius + ((room - above - lines) / 2f - micRadius).coerceIn(0f, dp(8).toFloat())
    }

    /** How high one or two lines of Chinese are. That font is taller than the one the paint itself knows. */
    private fun wordsHigh(lines: Int): Float {
        if (wordsSize != partialPaint.textSize) {
            wordsSize = partialPaint.textSize
            val two = centered("\u570b\n\u570b", partialPaint, width.coerceAtLeast(1))
            oneLine = two.getLineBottom(0).toFloat()
            twoLines = two.height.toFloat()
        }
        return if (lines == 1) oneLine else twoLines
    }

    /** Ripples to both sides, no higher than the microphone, so they never run through the words above and below it. */
    private fun drawWaves(canvas: Canvas) {
        wave.color = colors.wave
        wave.strokeWidth = dp(2).toFloat()
        val phase = (SystemClock.uptimeMillis() % WAVE_MS) / WAVE_MS.toFloat()
        for (index in 0 until 3) {
            val t = (phase + index / 3f) % 1f
            val radius = micRadius * (1.25f + t * 1.25f)
            val reach = Math.toDegrees(asin((micRadius * 0.9f / radius).toDouble())).toFloat()
            wave.alpha = ((1f - t) * 150f).toInt().coerceIn(0, 150)
            arc.set(micX - radius, micY - radius, micX + radius, micY + radius)
            canvas.drawArc(arc, -reach, reach * 2, false, wave)
            canvas.drawArc(arc, 180f - reach, reach * 2, false, wave)
        }
    }

    /** How high the words may stand between the microphone and the buttons. */
    private fun partialRoom(): Float {
        partialPaint.textSize = sp(16f)
        return (if (listening) cancelButton.top else backButton.top) - dp(4) - partialTop()
    }

    private fun partialTop(): Float = micY + micRadius + dp(6)

    /** As many of the last lines as there is room for: what was just said is what one wants to see. */
    private fun drawPartial(canvas: Canvas, palette: PanelColors) {
        if (partial.isEmpty()) return
        val available = partialRoom()
        partialPaint.color = palette.text
        val layoutWidth = (width - dp(32)).coerceAtLeast(1)
        // With one line only, it is the end of the words that fills it, not what happens to be left for the last line.
        val single = available < wordsHigh(2)
        val layout = partialLayout?.takeIf { partialWidth == layoutWidth && partialSingle == single }
            ?: centered(
                if (single) TextUtils.ellipsize(partial, partialPaint, layoutWidth.toFloat(), TextUtils.TruncateAt.START) else partial,
                partialPaint,
                layoutWidth,
            ).also {
                partialLayout = it
                partialWidth = layoutWidth
                partialSingle = single
            }
        drawLines(canvas, layout, partialTop(), available, last = true)
    }

    private fun drawDetail(canvas: Canvas, palette: PanelColors) {
        if (detail.isEmpty()) return
        val waiting = model != null && !listening
        val top = when {
            waiting && model is VoiceModelState.Coming -> micY + dp(12)
            waiting -> headerBottom + dp(6)
            else -> micY + micRadius + dp(8)
        }
        val available = backButton.top - dp(4) - top
        detailPaint.color = palette.hint
        val layoutWidth = minOf(width - dp(32), dp(440)).coerceAtLeast(1)
        // Large text gets smaller rather than lose its end.
        var layout: StaticLayout
        var size = if (waiting) 14f else 12f
        while (true) {
            detailPaint.textSize = sp(size)
            layout = centered(detail, detailPaint, layoutWidth)
            if (layout.height <= available || detailPaint.textSize <= dp(11)) break
            size -= 0.5f
        }
        // Alone in the middle it stands between the message and the buttons.
        val down = if (waiting && model !is VoiceModelState.Coming) ((available - layout.height) / 2f).coerceAtLeast(0f) else 0f
        drawLines(canvas, layout, top + down, available - down, last = false)
    }

    private fun centered(text: CharSequence, paint: TextPaint, width: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setAlignment(Layout.Alignment.ALIGN_CENTER).build()

    /** Only whole lines, the [last] ones or the first. */
    private fun drawLines(canvas: Canvas, layout: StaticLayout, top: Float, available: Float, last: Boolean) {
        val all = layout.lineCount
        var count = 0
        while (count < all) {
            val height = if (last) layout.height - layout.getLineTop(all - count - 1) else layout.getLineBottom(count)
            if (height > available) break
            count++
        }
        if (count == 0) return
        val first = if (last) all - count else 0
        val from = layout.getLineTop(first)
        canvas.save()
        canvas.translate((width - layout.width) / 2f, top - from)
        canvas.clipRect(0, from, layout.width, layout.getLineBottom(first + count - 1))
        layout.draw(canvas)
        canvas.restore()
    }

    private fun nearMic(x: Float, y: Float): Boolean {
        return hypot(x - micX, y - micY) <= micRadius * 1.25f
    }

    private fun sp(value: Float): Float {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)
    }

    private enum class ButtonKind { CANCEL, DONE, BACK, GET }

    private inner class ButtonFace(context: Context, private val kind: ButtonKind) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        private val rect = RectF()
        var label: String = context.getString(
            when (kind) {
                ButtonKind.CANCEL -> R.string.voice_cancel
                ButtonKind.DONE -> R.string.voice_done
                ButtonKind.BACK -> R.string.voice_keyboard
                ButtonKind.GET -> R.string.voice_get_again
            },
        )
            set(value) {
                if (field == value) return
                field = value
                contentDescription = value
                invalidate()
            }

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
            val quiet = kind == ButtonKind.CANCEL || (kind == ButtonKind.BACK && getButton.visibility == VISIBLE)
            paint.color = if (quiet) palette.key else palette.keyAction
            canvas.drawRoundRect(rect, radius, radius, paint)
            text.color = palette.text
            text.textSize = sp(16f)
            val room = width - dp(16)
            val need = text.measureText(label)
            if (need > room) text.textSize *= room / need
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
