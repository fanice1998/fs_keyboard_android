package com.fskeyboard.ime.candidate

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import android.widget.Button
import com.fskeyboard.ime.R
import com.fskeyboard.ime.keyboard.KeyIcon
import com.fskeyboard.ime.keyboard.KeyIcons
import com.fskeyboard.ime.ui.AppearanceOverrides
import com.fskeyboard.ime.ui.CandidateRules
import com.fskeyboard.ime.ui.CandidateStyle
import com.fskeyboard.ime.ui.CandidateChrome
import com.fskeyboard.ime.ui.candidateFaceFill
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.drawHaloText
import com.fskeyboard.ime.scene.SceneChip
import com.fskeyboard.ime.scene.SceneHost
import com.fskeyboard.ime.scene.SceneRow
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.ceil

/**
 * One scrolling row of candidates, drawn in a single pass.
 * A chip per [TextView] would be measured again on every key, and that measure
 * walks the whole keyboard before the frame can show the new row.
 * [HOST] is the strip itself; each chip is a virtual accessibility child.
 */
internal class CandidateStrip(context: Context) : View(context), SceneRow {
    var onCandidate: (Candidate) -> Unit = {}

    /** Long-press on the clipboard chip. A tap still pastes. */
    var onClipboardHold: () -> Unit = {}

    /** Long-press on any other chip. A tap still chooses the word. */
    var onCandidateHold: (Candidate) -> Unit = {}

    init {
        isClickable = true
        isLongClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    private var candidates: List<Candidate> = emptyList()
    private var openSyllables = 0
    private var chrome = CandidateChrome.resolve(night = false, overrides = AppearanceOverrides.NONE)
    private val labels = ArrayList<String>()
    private val slots = ArrayList<RectF>()
    private var contentWidth = 0

    /** The candidates as the scene of the theme sees them. Empty without a scene. */
    override val sceneChips = ArrayList<SceneChip>()
    private var chipHeight = 0f
    private var corner = 0f
    private var laidOutHeight = 0
    private val lineRect = RectF()
    private var pressed = NONE
    private var downX = 0f
    private var downY = 0f
    private var holdArmed = false
    private var holdConsumed = false
    private var accessFocus = HOST
    private val holdCandidate = Runnable {
        holdArmed = false
        val candidate = candidates.getOrNull(pressed) ?: return@Runnable
        holdConsumed = true
        pressed = NONE
        invalidate()
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        if (candidate.source == CandidateSource.CLIPBOARD) onClipboardHold() else onCandidateHold(candidate)
    }
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isSubpixelText = true
    }
    private var preview: Bitmap? = null
    private var previewUri: String? = null
    private var previewLoading = false
    private var previewGeneration = 0

    fun show(next: List<Candidate>, nextChrome: CandidateChrome, syllables: Int = 0) {
        val sameList = candidates == next
        val sameChrome = chrome == nextChrome
        val sameSyllables = openSyllables == syllables
        if (sameList && sameChrome && sameSyllables) return
        // Size, height and corner come from the look, so a new look measures the chips again.
        val sameLook = chrome.look == nextChrome.look
        chrome = nextChrome
        openSyllables = syllables
        if (!sameLook && sameList) layoutChips()
        if (!sameList) {
            candidates = next
            if (accessFocus >= candidates.size) accessFocus = HOST
            requestPreview(next.singleOrNull()?.clipboardImageUri)
            layoutChips()
            SceneHost.of(this)?.chipsChanged()
        }
        invalidate()
    }

    /** Another scene has other text and other room around it. */
    override fun sceneChanged() {
        layoutChips()
        requestLayout()
        invalidate()
    }

    /** The row was scrolled, so the chips are somewhere else on the keyboard. */
    fun scrolled() {
        if (sceneChips.isEmpty()) return
        invalidate()
        SceneHost.of(this)?.wake()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (h > 0 && h != oldh && (preview != null || sceneChips.isNotEmpty())) layoutChips()
    }

    override fun onDetachedFromWindow() {
        previewGeneration++
        previewLoading = false
        preview?.recycle()
        preview = null
        super.onDetachedFromWindow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val uri = previewUri
        if (uri != null && preview == null) {
            previewUri = null
            previewLoading = false
            requestPreview(uri)
            layoutChips()
        }
    }

    /** Loads a thumbnail for an image clip. A failed load keeps the 圖片 label. */
    private fun requestPreview(uri: String?) {
        if (uri == previewUri && (uri == null || preview != null || previewLoading)) return
        previewGeneration++
        previewUri = uri
        previewLoading = false
        preview?.recycle()
        preview = null
        if (uri.isNullOrEmpty()) return
        previewLoading = true
        val generation = previewGeneration
        val target = (if (height > 0) height else dp(40)).coerceAtLeast(1)
        thread(name = "clipboard-preview") {
            val bitmap = decodeClipboardPreview(context, uri, target)
            post {
                if (generation != previewGeneration) {
                    bitmap?.recycle()
                    return@post
                }
                previewLoading = false
                preview = bitmap
                layoutChips()
                invalidate()
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            contentWidth,
            stripMeasuredHeight(
                MeasureSpec.getMode(heightMeasureSpec),
                MeasureSpec.getSize(heightMeasureSpec),
                chipHeight.toInt(),
            ),
        )
    }

    override fun onDraw(canvas: Canvas) {
        if (slots.isEmpty() || height == 0) return
        val radius = corner
        val look = chrome.look
        val stroke = 1.5f * resources.displayMetrics.density
        val accent = accentIndex(candidates, openSyllables)
        val host = SceneHost.of(this)
        val scene = host?.painter
        if (scene != null) placeSceneChips(host, accent)
        for (index in slots.indices) {
            val candidate = candidates.getOrNull(index)
            val clipboard = candidate?.source == CandidateSource.CLIPBOARD
            if (scene != null && !clipboard) {
                val chip = sceneChips.getOrNull(index) ?: continue
                host.inStage(canvas, this) { scene.drawChip(canvas, chip) }
                continue
            }
            applyTextStyle(index)
            val rect = chipRect(index)
            val face = candidateFaceFill(
                chrome,
                completion = candidate?.completion == true,
                clipboard = clipboard,
                emphasized = index == accent,
            )
            // Without a box the text sits on the bar, so that is the color it is drawn against.
            val resting = if (look.boxed || clipboard) face else CandidateRules.textBackdrop(look.style, face, chrome.bar)
            val behind = if (index == pressed) chrome.pressed else resting
            if (look.boxed || clipboard || index == pressed) {
                fill.style = Paint.Style.FILL
                fill.color = behind
                canvas.drawRoundRect(rect, radius, radius, fill)
            }
            if (look.style == CandidateStyle.LINE && !clipboard && index == accent) {
                val thick = CandidateRules.LINE_DP * resources.displayMetrics.density
                lineRect.set(rect.left + radius / 2f, rect.bottom - thick, rect.right - radius / 2f, rect.bottom)
                fill.style = Paint.Style.FILL
                fill.color = chrome.line
                canvas.drawRoundRect(lineRect, thick / 2f, thick / 2f, fill)
            }
            if (look.style == CandidateStyle.DIVIDER && index < slots.size - 1) {
                val x = rect.right + dp(4)
                val thick = CandidateRules.DIVIDER_DP * resources.displayMetrics.density
                lineRect.set(x - thick / 2f, rect.top + rect.height() * 0.25f, x + thick / 2f, rect.bottom - rect.height() * 0.25f)
                fill.style = Paint.Style.FILL
                fill.color = chrome.hint
                canvas.drawRect(lineRect, fill)
            }
            if (clipboard) {
                fill.style = Paint.Style.STROKE
                fill.strokeWidth = stroke
                fill.color = chrome.hint
                val inset = stroke / 2f
                canvas.drawRoundRect(
                    rect.left + inset,
                    rect.top + inset,
                    rect.right - inset,
                    rect.bottom - inset,
                    radius,
                    radius,
                    fill,
                )
                fill.style = Paint.Style.FILL
            }
            val baseline = rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f
            if (clipboard && preview != null && candidates.getOrNull(index)?.clipboardImageUri != null) {
                drawClipboardPreview(canvas, rect, baseline)
            } else if (clipboard) {
                drawClipboardLabel(canvas, rect, labels[index], baseline, behind)
            } else {
                drawCandidateLabel(canvas, rect, labels[index], baseline, behind)
            }
        }
        textPaint.isFakeBoldText = false
    }

    /** Size and weight of the text of the candidate at [index]. Measuring and drawing both use it. */
    private fun applyTextStyle(index: Int) {
        val look = chrome.look
        textPaint.textSize = sp(look.textSp(index))
        textPaint.isFakeBoldText = look.bold(index)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                pressed = hit(event.x, event.y)
                holdConsumed = false
                cancelHold()
                if (pressed != NONE) {
                    invalidate()
                    if (candidates.getOrNull(pressed)?.source == CandidateSource.CLIPBOARD) {
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    postDelayed(holdCandidate, ViewConfiguration.getLongPressTimeout().toLong())
                    holdArmed = true
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (pressed != NONE && movedPastSlop(event.x, event.y)) {
                    cancelHold()
                    pressed = NONE
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                val index = pressed
                cancelHold()
                if (pressed != NONE) {
                    pressed = NONE
                    invalidate()
                }
                if (!holdConsumed && index != NONE && hit(event.x, event.y) == index) {
                    sceneChips.getOrNull(index)?.let { SceneHost.of(this)?.pick(it) }
                    candidates.getOrNull(index)?.let(onCandidate)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelHold()
                if (pressed != NONE) {
                    pressed = NONE
                    invalidate()
                }
            }
        }
        return true
    }

    private fun movedPastSlop(x: Float, y: Float): Boolean {
        return abs(x - downX) > slop || abs(y - downY) > slop
    }

    private fun cancelHold() {
        if (!holdArmed) return
        holdArmed = false
        removeCallbacks(holdCandidate)
    }

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = nodes

    private fun drawCandidateLabel(canvas: Canvas, rect: RectF, label: String, baseline: Float, behind: Int) {
        textPaint.textAlign = Paint.Align.CENTER
        drawHaloText(
            canvas,
            label,
            rect.centerX(),
            baseline,
            textPaint,
            chrome.text,
            behind,
            resources.displayMetrics.density,
        )
    }

    private fun layoutChips() {
        labels.clear()
        slots.clear()
        sceneChips.clear()
        val host = SceneHost.of(this)
        host?.setRow(this)
        val scene = host?.painter
        val density = resources.displayMetrics.density
        val look = chrome.look
        // The row is as tall as its largest text, so a big first candidate is not cut off.
        textPaint.textSize = sp(look.largestSp)
        textPaint.isFakeBoldText = false
        val padH = dp(12).toFloat()
        val margin = dp(4).toFloat()
        val textChip = textPaint.descent() - textPaint.ascent() + dp(8)
        val showingImage = preview != null && candidates.any { it.clipboardImageUri != null }
        // A scene gets the whole height of the row, and stays inside it by itself.
        chipHeight = if ((showingImage || scene != null) && height > 0) height.toFloat() else textChip
        corner = dp(look.cornerDp).toFloat()
        var x = 0f
        for ((index, candidate) in candidates.withIndex()) {
            val label = candidate.visibleLabel()
            labels += label
            applyTextStyle(index)
            if (scene != null && candidate.source != CandidateSource.CLIPBOARD) {
                val from = if (index == 0) 0f else x + scene.chipGap * density
                val to = from + (scene.chipWidth(label) + scene.chipPad * 2f) * density
                sceneChips += SceneChip(label, index)
                slots += RectF(from, 0f, to, chipHeight)
                x = to
                continue
            }
            val left = x + margin
            val right = left + chipContentWidth(candidate, label) + padH * 2f
            slots += RectF(left, 0f, right, chipHeight)
            x = right + margin
        }
        textPaint.isFakeBoldText = false
        val width = ceil(x.toDouble()).toInt()
        val high = ceil(chipHeight.toDouble()).toInt()
        // Only a real change of size asks for a new layout pass.
        if (width != contentWidth || high != laidOutHeight) {
            contentWidth = width
            laidOutHeight = high
            requestLayout()
        }
    }

    /** Where the chips are on the whole keyboard, which only is known once everything has its place. */
    private fun placeSceneChips(host: SceneHost, accent: Int) {
        val density = resources.displayMetrics.density
        val left = host.leftOf(this)
        for (chip in sceneChips) {
            val slot = slots.getOrNull(chip.index) ?: continue
            chip.x = (left + slot.left) / density
            chip.w = slot.width() / density
            chip.pressed = chip.index == pressed
            chip.chosen = chip.index == accent
        }
    }

    /** The clipboard mark sits in front of the text, or in front of the picture. */
    private fun chipContentWidth(candidate: Candidate, label: String): Float {
        val picture = clipboardPreviewWidth(candidate)
        val body = if (picture > 0f) picture else textPaint.measureText(label)
        if (candidate.source != CandidateSource.CLIPBOARD) return body
        return clipboardMarkSize() + dp(MARK_GAP_DP).toFloat() + body
    }

    /** Width of the scaled picture, or 0 before it has loaded. */
    private fun clipboardPreviewWidth(candidate: Candidate): Float {
        val bitmap = preview ?: return 0f
        if (candidate.clipboardImageUri.isNullOrEmpty()) return 0f
        return clipboardPreviewSize(bitmap.width, bitmap.height, previewMaxHeight()).first
    }

    /** The picture stays inside the chip, which is at most the candidate row. */
    private fun previewMaxHeight(): Float {
        val row = if (chipHeight > 0f) chipHeight else if (height > 0) height.toFloat() else dp(40).toFloat()
        return (row - dp(8)).coerceAtLeast(1f)
    }

    private fun clipboardMarkSize(): Float = sp(chrome.look.sp.toFloat())

    /** A clipboard glyph in the hint color. Returns the width it occupies. */
    private fun drawClipboardMark(canvas: Canvas, rect: RectF, x: Float): Float {
        val size = clipboardMarkSize()
        val top = rect.centerY() - size / 2f
        KeyIcons.draw(
            canvas,
            KeyIcon.CLIPBOARD,
            RectF(x, top, x + size, top + size),
            chrome.hint,
            iconPaint,
            scale = 1f,
        )
        return size
    }

    private fun drawClipboardLabel(canvas: Canvas, rect: RectF, label: String, baseline: Float, behind: Int) {
        val gap = dp(MARK_GAP_DP).toFloat()
        val markWidth = clipboardMarkSize()
        var x = rect.centerX() - (markWidth + gap + textPaint.measureText(label)) / 2f
        x += drawClipboardMark(canvas, rect, x) + gap
        textPaint.textAlign = Paint.Align.LEFT
        drawHaloText(canvas, label, x, baseline, textPaint, chrome.text, behind, resources.displayMetrics.density)
        textPaint.textAlign = Paint.Align.CENTER
    }

    /** The clipboard glyph plus the picture, scaled to fit inside [rect]. */
    private fun drawClipboardPreview(canvas: Canvas, rect: RectF, baseline: Float) {
        val bitmap = preview ?: return
        val maxHeight = (rect.height() - dp(8)).coerceAtLeast(1f)
        val (width, height) = clipboardPreviewSize(bitmap.width, bitmap.height, maxHeight)
        if (width <= 0f || height <= 0f) return
        val gap = dp(MARK_GAP_DP).toFloat()
        val markWidth = clipboardMarkSize()
        var x = rect.centerX() - (markWidth + gap + width) / 2f
        x += drawClipboardMark(canvas, rect, x) + gap
        val top = rect.centerY() - height / 2f
        canvas.drawBitmap(bitmap, null, RectF(x, top, x + width, top + height), imagePaint)
    }

    /** Chip bounds centered in the row. [slots] store the horizontal span only. */
    private fun chipRect(index: Int): RectF {
        val slot = slots[index]
        val top = ((height - chipHeight) / 2f).coerceAtLeast(0f)
        return RectF(slot.left, top, slot.right, top + chipHeight)
    }

    private fun hit(x: Float, y: Float): Int {
        for (index in slots.indices) {
            if (chipRect(index).contains(x, y)) return index
        }
        return NONE
    }

    private fun hostNode(): AccessibilityNodeInfo {
        val host = newNode(HOST)
        onInitializeAccessibilityNodeInfo(host)
        host.className = CandidateStrip::class.java.name
        host.contentDescription = null
        for (index in candidates.indices) {
            host.addChild(this, index)
        }
        return host
    }

    private fun chipNode(index: Int): AccessibilityNodeInfo? {
        val candidate = candidates.getOrNull(index) ?: return null
        val info = newNode(index)
        info.className = Button::class.java.name
        info.packageName = context.packageName
        val clipboard = candidate.source == CandidateSource.CLIPBOARD
        info.text = labels.getOrNull(index) ?: candidate.text
        info.contentDescription = if (clipboard) {
            context.getString(R.string.clipboard_description, candidate.text)
        } else {
            candidate.text
        }
        info.isClickable = true
        info.isLongClickable = true
        info.addAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
        info.isEnabled = true
        info.isFocusable = true
        info.isVisibleToUser = true
        info.setParent(this)
        info.setSource(this, index)
        info.addAction(AccessibilityNodeInfo.ACTION_CLICK)
        info.addAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
        if (accessFocus == index) {
            info.addAction(AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS)
            info.isAccessibilityFocused = true
        }
        val rect = chipRect(index)
        val bounds = Rect(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
        @Suppress("DEPRECATION")
        info.setBoundsInParent(bounds)
        val screen = Rect(bounds)
        val origin = IntArray(2)
        getLocationOnScreen(origin)
        screen.offset(origin[0], origin[1])
        info.setBoundsInScreen(screen)
        return info
    }

    private fun newNode(virtualId: Int): AccessibilityNodeInfo {
        return if (android.os.Build.VERSION.SDK_INT >= 30) {
            AccessibilityNodeInfo(this, virtualId)
        } else {
            @Suppress("DEPRECATION")
            AccessibilityNodeInfo.obtain(this, virtualId)
        }
    }

    private fun sendVirtual(index: Int, eventType: Int) {
        val parent = parent ?: return
        val event = if (android.os.Build.VERSION.SDK_INT >= 30) {
            AccessibilityEvent(eventType)
        } else {
            @Suppress("DEPRECATION")
            AccessibilityEvent.obtain(eventType)
        }
        event.packageName = context.packageName
        event.className = Button::class.java.name
        event.contentDescription = candidates.getOrNull(index)?.text
        event.isEnabled = true
        event.setSource(this, index)
        parent.requestSendAccessibilityEvent(this, event)
    }

    private val nodes = object : AccessibilityNodeProvider() {
        override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? {
            return if (virtualViewId == HOST) hostNode() else chipNode(virtualViewId)
        }

        override fun performAction(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
            when (action) {
                AccessibilityNodeInfo.ACTION_CLICK -> {
                    val candidate = candidates.getOrNull(virtualViewId) ?: return false
                    onCandidate(candidate)
                    return true
                }
                AccessibilityNodeInfo.ACTION_LONG_CLICK -> {
                    val candidate = candidates.getOrNull(virtualViewId) ?: return false
                    if (candidate.source == CandidateSource.CLIPBOARD) onClipboardHold() else onCandidateHold(candidate)
                    return true
                }
                AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> {
                    if (virtualViewId !in candidates.indices) return false
                    if (accessFocus == virtualViewId) return true
                    val previous = accessFocus
                    accessFocus = virtualViewId
                    if (previous in candidates.indices) sendVirtual(previous, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
                    sendVirtual(virtualViewId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
                    return true
                }
                AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS -> {
                    if (accessFocus != virtualViewId) return false
                    accessFocus = HOST
                    sendVirtual(virtualViewId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
                    return true
                }
            }
            return false
        }
    }

    private fun sp(value: Float): Float {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)
    }

    private companion object {
        const val HOST = AccessibilityNodeProvider.HOST_VIEW_ID
        const val NONE = -2
        const val MARK_GAP_DP = 6
    }
}

/**
 * Height of the candidate row.
 * [View.MeasureSpec.AT_MOST] is the space the window offered, often the whole screen.
 * The clipboard row hides the expand arrow, so this strip is then the bar's only
 * visible child and a match-parent height would become the screen. The chip stays
 * in the bar: content height for an upper bound, and the given size only when the
 * bar itself has already fixed the row.
 */
internal fun stripMeasuredHeight(mode: Int, size: Int, contentHeight: Int): Int {
    val content = contentHeight.coerceAtLeast(1)
    return when (mode) {
        View.MeasureSpec.EXACTLY -> size.coerceAtLeast(1)
        View.MeasureSpec.AT_MOST -> content.coerceAtMost(size).coerceAtLeast(1)
        else -> content
    }
}
