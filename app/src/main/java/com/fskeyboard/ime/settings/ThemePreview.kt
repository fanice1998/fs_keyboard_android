package com.fskeyboard.ime.settings

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.CandidateBarView
import com.fskeyboard.ime.ui.IdleTools
import com.fskeyboard.ime.ui.ReadingPlace
import com.fskeyboard.ime.candidate.CandidatePanelView
import com.fskeyboard.ime.candidate.CandidateUiState
import com.fskeyboard.ime.candidate.CompositionPreviewPopup
import com.fskeyboard.ime.emoji.EmojiKeyboardView
import com.fskeyboard.ime.handwriting.HandwritingView
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.KeyboardView
import com.fskeyboard.ime.ui.BackdropParams
import com.fskeyboard.ime.ui.PatternSpec
import com.fskeyboard.ime.ui.BackgroundSpacing
import com.fskeyboard.ime.ui.BackdropSource
import com.fskeyboard.ime.ui.BackgroundKind
import com.fskeyboard.ime.ui.KeyGroup
import com.fskeyboard.ime.ui.ThemeBackdropDrawable
import com.fskeyboard.ime.ui.ThemeFrame
import com.fskeyboard.ime.pet.PetKeeper
import com.fskeyboard.ime.pet.PetView
import com.fskeyboard.ime.pet.Pets
import com.fskeyboard.ime.scene.Scenes
import com.fskeyboard.ime.ui.ThemeFrameLayout
import com.fskeyboard.ime.ui.ThemeSpec
import com.fskeyboard.ime.ui.applyLookToPanels
import com.fskeyboard.ime.ui.ownImageFile
import com.fskeyboard.ime.ui.presetAssetPath
import com.fskeyboard.ime.voice.VoiceInputView
import java.io.File
import kotlin.math.roundToInt

/** What the preview shows under the candidate bar. [mode] is the keyboard it stands for, if it is one. */
internal enum class PreviewPanel(val mode: KeyboardMode?) {
    ZHUYIN(KeyboardMode.ZHUYIN),
    ENGLISH(KeyboardMode.LATIN),
    NUMBER(KeyboardMode.NUMBER),
    SYMBOLS(KeyboardMode.SYMBOLS),
    SYMBOLS_MORE(KeyboardMode.SYMBOLS_MORE),
    EMOJI(KeyboardMode.EMOJI),
    HANDWRITING(KeyboardMode.HANDWRITING),
    VOICE(null),
    CANDIDATES(null),
}

/** Where the picture of [night]'s side comes from, or null when this side has none to draw. */
internal fun themeBackdropSource(spec: ThemeSpec, night: Boolean, dir: File): BackdropSource? {
    if (spec.shape.backgroundKind != BackgroundKind.IMAGE) return null
    val preset = spec.image(night).presetId
    if (preset != null) return BackdropSource.Asset(presetAssetPath(preset, night))
    val file = ownImageFile(dir, night)
    return if (file.isFile) BackdropSource.Disk(file, file.lastModified()) else null
}

/**
 * The real keyboard views, drawn with the theme being edited. The picture comes from the same
 * [ThemeBackdropDrawable] and the border from the same [ThemeFrameLayout] the keyboard uses.
 *
 * The keyboard is laid out as wide as a real screen ([virtualWidthPx]) and scaled to fit, so a
 * narrow preview keeps the proportions of the real keyboard. It takes no touch.
 */
internal class ThemePreview(context: Context) : FrameLayout(context) {
    private val stack = ThemeFrameLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
    }
    private val bar = CandidateBarView(context)
    private val content = FrameLayout(context)
    private val keyboard = KeyboardView(context)
    private val candidatePanel = CandidatePanelView(context)
    /** The theme's bottom space, as the real keyboard has under its keys. */
    private val bottomSpace = View(context)
    private var emoji: EmojiKeyboardView? = null
    private var ink: HandwritingView? = null
    private var voice: VoiceInputView? = null
    private var pet: PetView? = null

    /** Shows the pet that is out as well. Not on the small pictures of themes: it is not part of one. */
    var withPet = false

    private val bubble = CompositionPreviewPopup(bar)
    private var bubbleOn = true
    private var bubbleShown = true
    private var released = false

    val backdrop = ThemeBackdropDrawable(context)

    /** Width the keyboard is laid out at. 0 lays it out at the width it is given. */
    var virtualWidthPx: Int = 0
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    /** Tallest the preview may be. A taller keyboard is shrunk and centered. 0 is no limit. */
    var maxHeightPx: Int = 0
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    var rowDp: Int = 0
    var landscapeRowDp: Int = 0

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        stack.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        content.addView(keyboard, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        candidatePanel.visibility = View.GONE
        content.addView(
            candidatePanel,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )
        stack.addView(content, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        stack.addView(bottomSpace, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0))
        stack.background = backdrop
        stack.scene.keysView = content
        addView(stack, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        keyboard.vibrationEnabled = false
        keyboard.keyPreviewEnabled = false
    }

    /** How much the layout is shrunk or grown to fit. Touch positions divide by this. */
    fun scale(): Float = if (stack.scaleX > 0f) stack.scaleX else 1f

    /** Size of the keyboard in its own (unscaled) pixels. */
    fun virtualWidth(): Int = stack.width

    fun virtualHeight(): Int = stack.height

    /** Keys and chips, used by the position screen to show the picture behind them. */
    var keysAlpha: Float = 1f
        set(value) {
            field = value
            content.alpha = value
            bar.alpha = value
        }

    fun bind(
        spec: ThemeSpec,
        night: Boolean,
        landscape: Boolean,
        panel: PreviewPanel,
        candidatesExpanded: Boolean,
        dir: File,
        /** The tools tab shows the bar as it is while nothing is typed, so the tools can be seen. */
        idle: Boolean = false,
    ) {
        if (released) return
        val resolved = spec.resolved(night, dir)
        val chrome = spec.candidateChrome(night)
        val density = resources.displayMetrics.density
        val corner = if (spec.shape.frameEnabled) spec.shape.frameCornerDp * density else 0f

        if (rowDp > 0) {
            keyboard.rowHeightDp = rowDp
            emoji?.rowHeightDp = rowDp
        }
        if (landscapeRowDp > 0) {
            keyboard.landscapeRowDp = landscapeRowDp
            emoji?.landscapeRowDp = landscapeRowDp
        }
        keyboard.split = landscape
        val space = BackgroundSpacing.bottomPx(spec.shape.bottomPaddingDp, density)
        if (bottomSpace.layoutParams.height != space) {
            bottomSpace.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, space)
        }
        stack.scene.use(Scenes.of(spec.scene), night)
        keyboard.applyAppearance(resolved, night)
        keyboard.backdropOutside = true
        val expanded = panel == PreviewPanel.CANDIDATES && candidatesExpanded
        showPanel(panel, expanded)
        val look = spec.panelLook(night, resolved)
        content.applyLookToPanels(look)
        bar.expanded = expanded
        val place = spec.shape.readingPlace
        bar.render(
            CandidateUiState(candidates = if (idle) emptyList() else SAMPLE_CANDIDATES.take(BAR_COUNT)),
            chrome,
            place = place,
            readingText = if (idle) "" else BUBBLE_TEXT,
            idle = if (idle) IdleTools.visible(spec.shape.idleTools, password = false, handwritingOn = true) else emptyList(),
            mic = idle,
        )
        if (expanded) candidatePanel.render(SAMPLE_CANDIDATES, 0, chrome)

        val image = spec.image(night)
        val source = themeBackdropSource(spec, night, dir)
        val kind = if (spec.shape.backgroundKind == BackgroundKind.IMAGE && source == null) {
            BackgroundKind.SOLID
        } else {
            spec.shape.backgroundKind
        }
        val side = spec.side(night)
        backdrop.alpha = (resolved.alphaPercent.coerceIn(0, 100) * 255) / 100
        backdrop.configure(
            BackdropParams(
                kind = kind,
                night = night,
                landscape = landscape,
                bottomPx = 0,
                background = side.background,
                backgroundEnd = side.backgroundEnd,
                dimPercent = spec.shape.dimPercent,
                blur = spec.shape.blur,
                source = source,
                position = image.position(landscape),
                cornerPx = corner,
                gradientAngle = spec.shape.gradientAngle,
                pattern = PatternSpec.of(spec.shape, side, density),
            ),
        )
        stack.setFrame(
            spec.shape.frameEnabled,
            side.frame,
            ThemeFrame.strokePx(spec.shape.frameDp, density),
            corner,
        )
        bindPet(night)
        bubble.colors = look.colors
        bubble.cornerInsetPx = corner.toInt()
        bubbleShown = place == ReadingPlace.BUBBLE && !idle
        if (bubbleOn && bubbleShown) bubble.show(BUBBLE_TEXT) else bubble.dismiss()
    }

    private fun bindPet(night: Boolean) {
        if (!withPet || Pets.all.isEmpty()) return
        val keeper = PetKeeper(context)
        val out = keeper.pet
        if (out == null && pet == null) return
        val view = pet ?: PetView(context).also {
            pet = it
            content.addView(it, content.indexOfChild(keyboard) + 1, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            keyboard.guest = it
        }
        if (out == null) view.show(null, 0, 0, 0, night) else view.show(out, keeper.count(out), keeper.coat(out), keeper.look(out), night)
    }

    /** The pet was just put there, or got another coat. */
    fun greetPet() {
        pet?.greet()
    }

    private fun showPanel(panel: PreviewPanel, expanded: Boolean) {
        // The voice screen lies over the keys and takes their height, as on the real keyboard.
        val covered = expanded || panel == PreviewPanel.VOICE
        // The open list covers the keys. They keep their height, so the preview does not jump.
        keyboard.visibility = when {
            covered -> View.INVISIBLE
            panel == PreviewPanel.EMOJI -> View.GONE
            else -> View.VISIBLE
        }
        val mode = panel.mode?.takeIf { it != KeyboardMode.EMOJI } ?: KeyboardMode.ZHUYIN
        keyboard.setMode(mode, base = if (mode.isLetters) mode else KeyboardMode.ZHUYIN)
        candidatePanel.visibility = if (expanded) View.VISIBLE else View.GONE
        if (panel == PreviewPanel.EMOJI && emoji == null) {
            emoji = EmojiKeyboardView(context).also {
                // Coming into view opens a page with emoji on it. A new view would show its empty history.
                it.visibility = View.GONE
                content.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            }
        }
        if (panel == PreviewPanel.HANDWRITING && ink == null) {
            ink = HandwritingView(context, keyboard).also {
                content.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
        }
        if (panel == PreviewPanel.VOICE && voice == null) {
            voice = VoiceInputView(context).also {
                content.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
        }
        voice?.visibility = if (panel == PreviewPanel.VOICE) View.VISIBLE else View.GONE
        emoji?.visibility = if (panel == PreviewPanel.EMOJI) View.VISIBLE else View.GONE
        ink?.visibility = if (panel == PreviewPanel.HANDWRITING) View.VISIBLE else View.GONE
    }

    /** The bubble is a separate window, so it has to be taken down when the page is not showing. */
    fun setActive(active: Boolean) {
        bubbleOn = active
        if (released) return
        if (active && bubbleShown) bubble.show(BUBBLE_TEXT) else bubble.dismiss()
    }

    /** The choice of keys. It is kept with the keyboard settings, not with the theme. */
    fun applyRows(prefs: KeyboardPreferences) {
        keyboard.zhuyinComputerLayout = prefs.zhuyinComputerLayout()
        keyboard.latinTopNumberRow = prefs.latinTopNumberRow()
        keyboard.computerKeys = prefs.computerKeys()
        keyboard.fullWidthSymbols = prefs.fullWidthSymbols()
    }

    /** One click at [percent], so the strength can be felt while it is being set. */
    fun playVibrationSample(percent: Int) {
        keyboard.vibrationScale = percent / 100f
        keyboard.playVibrationSample()
    }

    fun playAnimationSample() {
        keyboard.playAnimationSample()
    }

    /** One sound at the volume the theme says, even if the sound is off in the ringer. */
    fun playSoundSample() {
        keyboard.playSoundSample()
    }

    /** Call when the page is left for good. */
    fun release() {
        if (released) return
        released = true
        bubble.release()
        backdrop.release()
        stack.scene.release()
        pet?.release()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec)
        val virtual = if (virtualWidthPx > 0) virtualWidthPx else available
        stack.measure(
            MeasureSpec.makeMeasureSpec(virtual, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        var factor = if (virtual > 0) available.toFloat() / virtual else 1f
        if (maxHeightPx > 0 && stack.measuredHeight * factor > maxHeightPx) {
            factor = maxHeightPx.toFloat() / stack.measuredHeight
        }
        stack.scene.previewScale = factor
        stack.pivotX = 0f
        stack.pivotY = 0f
        stack.scaleX = factor
        stack.scaleY = factor
        stack.translationX = (available - virtual * factor) / 2f
        setMeasuredDimension(available, (stack.measuredHeight * factor).roundToInt())
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        stack.layout(0, 0, stack.measuredWidth, stack.measuredHeight)
    }

    /**
     * Called when the preview is tapped, with the kind of key that was tapped when it was a key.
     * Without a listener the preview takes no touch.
     */
    var onTapTarget: ((PreviewTarget, KeyGroup?) -> Unit)? = null

    /** Plays the key animation on the key at the tap, if there is one. True when it did. */
    var tapPlaysAnimation: Boolean = false

    /** With this on the keys answer a finger as if they were typed on, but nothing is typed. In place of [onTapTarget]. */
    var keysAnswer = false

    /** What the scene does when something is sent. */
    fun showEnter() {
        keyboard.showEnter()
    }

    private var downX = 0f
    private var downY = 0f
    private var tracking = false

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (keysAnswer) return answer(event)
        val listener = onTapTarget ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                tracking = true
            }
            MotionEvent.ACTION_MOVE -> {
                val slop = TAP_SLOP_DP * resources.displayMetrics.density
                if (tracking && (kotlin.math.abs(event.x - downX) > slop || kotlin.math.abs(event.y - downY) > slop)) {
                    tracking = false
                }
            }
            MotionEvent.ACTION_UP -> {
                if (tracking) tapAt(event.x, event.y, listener)
                tracking = false
            }
            MotionEvent.ACTION_CANCEL -> tracking = false
        }
        return true
    }

    /** The key answers when the finger lands, as on the real keyboard. A finger that lands elsewhere scrolls the page. */
    private fun answer(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_DOWN) return true
        val x = (event.x - stack.translationX) / scale()
        val y = event.y / scale()
        return keyboard.showTap(x - content.left - keyboard.left, y - content.top - keyboard.top, aloud = true)
    }

    private fun tapAt(x: Float, y: Float, listener: (PreviewTarget, KeyGroup?) -> Unit) {
        val factor = scale()
        val sx = (x - stack.translationX) / factor
        val sy = y / factor
        val target = targetAt(sx, sy)
        if (target == PreviewTarget.KEY && tapPlaysAnimation) {
            val kx = sx - content.left - keyboard.left
            val ky = sy - content.top - keyboard.top
            keyboard.playAnimationAt(kx, ky)
        }
        val group = if (target == PreviewTarget.KEY) {
            keyboard.keyGroupAt(sx - content.left - keyboard.left, sy - content.top - keyboard.top)
        } else {
            null
        }
        listener(target, group)
    }

    /** What is at [sx], [sy], in the unscaled keyboard's own pixels. */
    private fun targetAt(sx: Float, sy: Float): PreviewTarget {
        if (sy >= bar.top && sy < bar.bottom) return PreviewTarget.CANDIDATE
        if (candidatePanel.visibility == View.VISIBLE &&
            sy >= content.top + candidatePanel.top && sy < content.top + candidatePanel.bottom
        ) {
            return PreviewTarget.CANDIDATE
        }
        if (keyboard.visibility == View.VISIBLE) {
            val kx = sx - content.left - keyboard.left
            val ky = sy - content.top - keyboard.top
            if (keyboard.hasKeyAt(kx, ky)) return PreviewTarget.KEY
        }
        return PreviewTarget.GAP
    }

    companion object {
        private const val TAP_SLOP_DP = 8f
        private const val BUBBLE_TEXT = "ㄨㄢㄕㄤ"
        private const val BAR_COUNT = 6
        private val SAMPLE_CANDIDATES: List<Candidate> = listOf(
            "晚上", "萬象", "完", "彎", "萬", "晚", "碗", "玩", "灣", "丸", "挽", "宛",
        ).map { Candidate(it) }
    }
}
