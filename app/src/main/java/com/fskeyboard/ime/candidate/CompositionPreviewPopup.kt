package com.fskeyboard.ime.candidate

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.PopupWindow
import com.fskeyboard.ime.keyboard.KeyIcon
import com.fskeyboard.ime.keyboard.KeyIcons
import com.fskeyboard.ime.ui.PanelColors
import com.fskeyboard.ime.ui.dp
import kotlin.math.roundToInt

/**
 * A translucent reading bubble in its own window, so it can hang above the
 * keyboard on the candidate bar's top-left corner. The window stays
 * translucent; the bubble draws the rounded card. Touches pass through.
 */
internal class CompositionPreviewPopup(private val anchor: View) {
    private val bubble = Bubble(anchor.context)
    private val measure = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val window = PopupWindow(bubble).apply {
        isClippingEnabled = false
        isTouchable = false
        isFocusable = false
        inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        animationStyle = 0
    }
    /** The bubble's fill and text. Stock colors until the keyboard hands it a theme. */
    var colors: PanelColors = PanelColors.stock(false)
        set(value) {
            if (field == value) return
            field = value
            bubble.colors = value
            bubble.invalidate()
        }
    /** How far a rounded keyboard corner pushes the bubble to the right, in pixels. */
    var cornerInsetPx: Int = 0
        set(value) {
            val next = value.coerceAtLeast(0)
            if (field == next) return
            field = next
            if (text.isNotEmpty() && window.isShowing) place()
        }
    private var text: String = ""
    private var placedText: String = ""
    private var placedLeft = Int.MIN_VALUE
    private var placedTop = Int.MIN_VALUE
    private var placedWidth = Int.MIN_VALUE
    private var placedHeight = Int.MIN_VALUE
    private val onLayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        if (text.isNotEmpty()) place()
    }
    private val onAttach = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) {
            if (text.isNotEmpty()) view.post { if (text.isNotEmpty()) place() }
        }

        override fun onViewDetachedFromWindow(view: View) {
            dismiss()
        }
    }

    /** Trackpad gliding fades the bubble with the candidate bar. */
    var faded: Boolean = false
        set(value) {
            field = value
            bubble.alpha = if (value) 0.35f else 1f
        }

    init {
        anchor.addOnLayoutChangeListener(onLayout)
        anchor.addOnAttachStateChangeListener(onAttach)
    }

    /**
     * Shows [next], or hides the bubble when the composition is empty. [icon] stands in front of the
     * text. A [hint] is drawn fainter, for a place where nothing is typed yet. [caret] is drawn
     * inside the text.
     */
    fun show(next: String, icon: KeyIcon? = null, hint: Boolean = false, caret: Int? = null) {
        if (next.isEmpty()) {
            hide()
            return
        }
        val same = next == text && icon == bubble.icon && hint == bubble.hint && window.isShowing
        text = next
        if (caret != bubble.caret) {
            bubble.caret = caret
            bubble.invalidate()
        }
        if (icon != bubble.icon || hint != bubble.hint) placedText = ""
        bubble.icon = icon
        bubble.hint = hint
        if (same) return
        if (!canShow()) return
        place()
    }

    /** Drops the window but keeps [text], so the next layout can put it back. */
    fun dismiss() {
        if (!window.isShowing) return
        try {
            window.dismiss()
        } catch (_: RuntimeException) {
            // The window token is already gone.
        }
        placedText = ""
    }

    fun hide() {
        text = ""
        dismiss()
    }

    fun release() {
        anchor.removeOnLayoutChangeListener(onLayout)
        anchor.removeOnAttachStateChangeListener(onAttach)
        hide()
    }

    /** A layout pass after the keyboard hides must not put the bubble back. */
    private fun canShow(): Boolean {
        return anchor.isAttachedToWindow &&
            anchor.windowToken != null &&
            anchor.windowVisibility == View.VISIBLE
    }

    private fun place() {
        if (text.isEmpty()) return
        if (!canShow()) return
        val root = anchor.rootView
        if (root.width <= 0) return
        val metrics = anchor.resources.displayMetrics
        val textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16f, metrics)
        measure.textSize = textSize
        val padX = anchor.dp(10)
        val padY = anchor.dp(4)
        val font = (measure.descent() - measure.ascent()).roundToInt().coerceAtLeast(1)
        val iconSpace = if (bubble.icon == null) 0 else (textSize * ICON_SPACE).roundToInt()
        val desiredWidth = measure.measureText(text).roundToInt() + padX * 2 + iconSpace
        val desiredHeight = font + padY * 2
        val rootAt = IntArray(2)
        val anchorAt = IntArray(2)
        root.getLocationInWindow(rootAt)
        anchor.getLocationInWindow(anchorAt)
        val margin = anchor.dp(8)
        val frame = CompositionPreview.place(
            anchorLeft = anchorAt[0],
            anchorTop = anchorAt[1],
            bubbleWidth = desiredWidth,
            bubbleHeight = desiredHeight,
            boundsLeft = rootAt[0],
            boundsRight = rootAt[0] + root.width,
            margin = margin,
            cornerInset = cornerInsetPx,
        )
        if (frame.width < 1 || frame.height < 1) return
        val samePlace = window.isShowing &&
            text == placedText &&
            frame.left == placedLeft &&
            frame.top == placedTop &&
            frame.width == placedWidth &&
            frame.height == placedHeight
        if (samePlace) return
        bubble.label = text
        bubble.textSizePx = textSize
        bubble.padX = padX.toFloat()
        bubble.iconSpace = iconSpace.toFloat()
        bubble.cornerPx = anchor.dp(8).toFloat()
        bubble.invalidate()
        try {
            if (window.isShowing) {
                window.update(frame.left, frame.top, frame.width, frame.height)
            } else {
                window.width = frame.width
                window.height = frame.height
                window.showAtLocation(anchor, Gravity.NO_GRAVITY, frame.left, frame.top)
            }
            placedText = text
            placedLeft = frame.left
            placedTop = frame.top
            placedWidth = frame.width
            placedHeight = frame.height
        } catch (_: RuntimeException) {
            // The window token is gone when the keyboard closes on this frame.
        }
    }

    private class Bubble(context: android.content.Context) : View(context) {
        var label: String = ""
        var textSizePx: Float = 0f
        var padX: Float = 0f
        var icon: KeyIcon? = null
        var iconSpace: Float = 0f
        var hint = false
        var caret: Int? = null
        var cornerPx: Float = 0f
        var colors: PanelColors = PanelColors.stock(false)

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = CompositionPreview.TEXT
        }
        private val card = RectF()
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG)
        private val iconBox = RectF()

        init {
            setWillNotDraw(false)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: Canvas) {
            if (label.isEmpty() || width == 0 || height == 0) return
            card.set(0f, 0f, width.toFloat(), height.toFloat())
            fill.color = colors.bubbleFill
            canvas.drawRoundRect(card, cornerPx, cornerPx, fill)
            text.textSize = textSizePx
            text.color = colors.bubbleText
            icon?.let {
                iconBox.set(padX, 0f, padX + textSizePx, height.toFloat())
                KeyIcons.draw(canvas, it, iconBox, colors.bubbleText, stroke, scale = 1f)
            }
            if (hint) text.alpha = text.alpha * HINT_PERCENT / 100
            val start = padX + iconSpace
            val available = (width - start - padX).coerceAtLeast(0f)
            val baseline = height / 2f - (text.ascent() + text.descent()) / 2f
            if (icon == null) {
                ReadingCaret.draw(canvas, label, caret, start, available, baseline, text)
                return
            }
            val shown = TextUtils.ellipsize(label, text, available, TextUtils.TruncateAt.END)
            canvas.drawText(shown, 0, shown.length, start, baseline, text)
            // Something is being typed here and not in the field, so the cursor is here too.
            val caret = if (hint) start - padX * CARET_GAP else start + text.measureText(shown, 0, shown.length) + padX * CARET_GAP
            stroke.style = Paint.Style.STROKE
            stroke.strokeWidth = textSizePx * CARET_WIDTH
            stroke.color = colors.bubbleText
            canvas.drawLine(caret, baseline + text.ascent() * CARET_HEIGHT, caret, baseline + text.descent(), stroke)
        }
    }

    private companion object {
        /** An icon as large as the text, and the gap after it. */
        const val ICON_SPACE = 1.4f
        const val HINT_PERCENT = 70

        /** Of the text's own size, except the gap, which is part of the bubble's side padding. */
        const val CARET_WIDTH = 0.08f
        const val CARET_HEIGHT = 0.95f
        const val CARET_GAP = 0.3f
    }
}
