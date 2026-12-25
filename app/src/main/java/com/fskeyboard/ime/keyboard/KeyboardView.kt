package com.fskeyboard.ime.keyboard

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import com.fskeyboard.ime.R
import com.fskeyboard.ime.candidate.usesCenterCandidates
import com.fskeyboard.ime.glide.GlidePause
import com.fskeyboard.ime.glide.GlideStroke
import com.fskeyboard.ime.glide.GlideTracker
import com.fskeyboard.ime.glide.GlideTrail
import com.fskeyboard.ime.glide.Spot
import com.fskeyboard.ime.latency.KeyStages
import com.fskeyboard.ime.traced
import com.fskeyboard.ime.ui.AppearanceImageCache
import com.fskeyboard.ime.ui.BackgroundSpacing
import com.fskeyboard.ime.ui.EffectGroups
import com.fskeyboard.ime.ui.KeyAnimation
import com.fskeyboard.ime.ui.KeyEffects
import com.fskeyboard.ime.ui.KeyParticles
import com.fskeyboard.ime.ui.ParticleMotion
import com.fskeyboard.ime.ui.VisibleInk
import com.fskeyboard.ime.ui.KeyBorderStyle
import com.fskeyboard.ime.ui.CornerKind
import com.fskeyboard.ime.ui.Corners
import com.fskeyboard.ime.ui.JoinCell
import com.fskeyboard.ime.ui.JoinFlags
import com.fskeyboard.ime.ui.KeyBounds
import com.fskeyboard.ime.ui.KeyColoring
import com.fskeyboard.ime.ui.CornerHint
import com.fskeyboard.ime.ui.KeyFonts
import com.fskeyboard.ime.ui.KeyText
import com.fskeyboard.ime.ui.LabelAlign
import com.fskeyboard.ime.ui.LabelBacking
import com.fskeyboard.ime.ui.QwertyHints
import com.fskeyboard.ime.ui.KeyGroup
import com.fskeyboard.ime.ui.KeyKind
import com.fskeyboard.ime.ui.KeySound
import com.fskeyboard.ime.ui.KeyLayout
import com.fskeyboard.ime.ui.KeyLook
import com.fskeyboard.ime.ui.OwnDefaults
import com.fskeyboard.ime.ui.PathOp
import com.fskeyboard.ime.ui.ShadowLayer
import com.fskeyboard.ime.ui.KeyShape
import com.fskeyboard.ime.ui.KeyboardPalette
import com.fskeyboard.ime.ui.KeyboardTheme
import com.fskeyboard.ime.ui.ResolvedKeyboard
import com.fskeyboard.ime.ui.colorsMatch
import com.fskeyboard.ime.ui.drawHaloText
import com.fskeyboard.ime.ui.haloColor
import com.fskeyboard.ime.ui.mix
import com.fskeyboard.ime.ui.pulse
import com.fskeyboard.ime.ui.resolveKeyboard
import com.fskeyboard.ime.ui.smoothstep
import com.fskeyboard.ime.ui.AppearanceOverrides
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.isNightMode
import com.fskeyboard.ime.pet.SpaceGuest
import com.fskeyboard.ime.scene.SceneBoard
import com.fskeyboard.ime.scene.SceneHost
import com.fskeyboard.ime.scene.SceneKey
import com.fskeyboard.ime.scene.SceneKeyKind
import com.fskeyboard.ime.scene.ScenePainter
import kotlin.math.hypot

internal class KeyboardView(context: Context) : View(context), SceneBoard {
    var onKey: (KeyAction) -> Unit = {}

    /** A stylus hovers over the keys with its barrel button held. */
    var onPenSideButton: () -> Unit = {}

    override fun onGenericMotionEvent(event: android.view.MotionEvent): Boolean {
        val hover = event.actionMasked == android.view.MotionEvent.ACTION_HOVER_ENTER ||
            event.actionMasked == android.view.MotionEvent.ACTION_HOVER_MOVE
        if (hover && event.pointerCount > 0 &&
            event.getToolType(0) == android.view.MotionEvent.TOOL_TYPE_STYLUS &&
            event.buttonState and android.view.MotionEvent.BUTTON_STYLUS_PRIMARY != 0
        ) {
            onPenSideButton()
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    /**
     * True while a stroke is being drawn on the writing area above this view. A hand resting on
     * the keys then types nothing.
     */
    var writing: () -> Boolean = { false }

    /** False when the last backspace changed nothing. A hold then stops. */
    var backspaceProgress: () -> Boolean = { true }

    /** A new press that may delete. A stall in the editor only holds within one hold. */
    var onDeletePress: () -> Unit = {}

    /** The hold timer is about to send another backspace. Runs before each repeat of one hold. */
    var onDeleteHold: () -> Unit = {}

    /** The press ended: the finger lifted, slid off, or the view went away. Once per press. */
    var onDeleteRelease: () -> Unit = {}

    /** Null unless the delete record is on. Holds no text from the field. */
    var deleteLog: DeleteLog? = null

    /** Colors, corner, border, and preview linger. Does not change what a key types. */
    var theme: KeyboardTheme = KeyboardTheme.paper()
        set(value) {
            if (field == value) return
            field = value
            if (!explicitAppearance) paintResolved = defaultFromTheme()
            invalidate()
        }

    /** Locks a modifier after a long press, or unlocks it when its key is tapped again. */
    var onModifierHold: (ComputerKey, Boolean) -> Unit = { _, _ -> }

    /** After a touch-fired key is handled, with that touch's event time. Not for repeat or long press. */
    var onTyped: (eventUptimeMillis: Long) -> Unit = {}

    /** Layer 2: how likely each zhuyin key is next, by label, for what else a touch may have meant. Null counts only the place. */
    var keyPrior: () -> Map<String, Float>? = { null }

    /** The same with the words typed so far, for which key a touch is. Null leaves touch sensing as it is. */
    var touchPrior: () -> Map<String, Float>? = { null }

    /**
     * Layer 3: a zhuyin touch, as the key it was judged to be and its offset from that key's centre
     * in key widths and heights. The listener decides whether anything is kept.
     */
    var onTouchSample: (label: String, dx: Float, dy: Float) -> Unit = { _, _, _ -> }

    /** The zhuyin key cells as last laid out. */
    internal val currentZhuyinAreas: List<KeyArea> get() = zhuyinAreas

    /** A space tap, then a still hold, asks for the voice screen. */
    var onVoice: () -> Unit = {}

    /** False when a space glide should stay a tap, for example while the keyboard is closed. */
    var trackpadAllowed: () -> Boolean = { false }

    /** Opens the cursor track. False keeps the gesture a space tap. */
    var onTrackpadStart: () -> Boolean = { false }

    /**
     * Pixels from where the glide engaged, right and down.
     * Returns whether the snapped caret moved.
     */
    var onCursorGlide: (dxPx: Float, dyPx: Float) -> Boolean = { _, _ -> false }

    /** Whether a finger that goes on from a letter key draws words. Asked at every touch on a letter. */
    var glideAllowed: () -> Boolean = { false }

    /** A finger draws words. True when it lifted, or passed the space bar behind a word. */
    var onGlide: (GlideStroke, ended: Boolean) -> Unit = { _, _ -> }

    /** A glide was broken off. */
    var onGlideDropped: () -> Unit = {}

    /** How long a resting finger ends a syllable. */
    var glidePauseMs: Long = GlidePause.DEFAULT.millis

    /** Whether a line follows the gliding finger. */
    var glideTrailShown: Boolean = true

    /** The keys are blank and the candidate bar should fade while this is true. */
    var onTrackpadActive: (Boolean) -> Unit = {}
    var rowHeightDp: Int = KeyboardHeight.DEFAULT_ROW_DP
        set(value) {
            val next = KeyboardHeight.rowDpOrDefault(value)
            if (field == next) return
            field = next
            requestLayout()
        }

    /** Row height in dp used when [split] is on. */
    var landscapeRowDp: Int = KeyboardHeight.DEFAULT_LANDSCAPE_ROW_DP
        set(value) {
            val next = KeyboardHeight.clampLandscape(value)
            if (field == next) return
            field = next
            requestLayout()
        }

    /** Label of the enter key for the field that is open. A newline keeps the return arrow. */
    var enterChoice: EnterChoice = EnterChoice()
        set(value) {
            if (field == value) return
            field = value
            rebuild()
        }

    /** Full-width Chinese punctuation on the symbol pages opened from zhuyin. */
    var fullWidthSymbols: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            rebuild()
        }

    /** Whether Latin keyboard top row keys have secondary numbers. */
    var latinTopNumberRow: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            rebuild()
        }

    /** Landscape rows sit in two clusters with a gap between them. */
    var split: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            rebuild()
        }

    /**
     * Daiqian zhuyin in ten columns. Off keeps the staggered zhuyin rows.
     * Latin ignores this.
     */
    var zhuyinComputerLayout: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            rebuild()
        }

    /** Whether a swipe on an English letter sends the computer key assigned to that direction. */
    var computerKeys: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            rebuild()
        }

    /** Assignments for the eight swipe directions. Used when [computerKeys] is on. */
    var computerMap: ComputerKeyMap = ComputerKeyMap.DEFAULT
        set(value) {
            if (field == value) return
            field = value
            rebuild()
        }

    /**
     * When set, a tap on a letter, digit, comma, period, or delete reports that key and does not type.
     * Swipes, long-press, and the space trackpad stay off.
     */
    var onLetterPick: ((Char) -> Unit)? = null

    /** Letter drawn pressed, so the settings editor can show which key is being edited. */
    var markedLetter: Char? = null
        set(value) {
            val next = value?.lowercaseChar()
            if (field == next) return
            field = next
            invalidate()
        }

    /** One-shot and locked modifiers. Their labels stay highlighted. */
    var armedComputerKeys: Set<ComputerKey> = emptySet()
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** Modifiers that stay down after the finger lifts, until their key is tapped. */
    var lockedComputerKeys: Set<ComputerKey> = emptySet()

    /** Whether key presses produce haptic vibration feedback. */
    var vibrationEnabled: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            isHapticFeedbackEnabled = value
        }

    /**
     * Key-tap strength, from 0 to 1. 0.6 matches the lighter click shipped before the slider.
     * Cursor glides keep [tick] and do not read this.
     */
    var vibrationScale: Float = DEFAULT_TAP_SCALE
        set(value) {
            field = value.coerceIn(0f, 1f)
        }

    /** Whether a press floats that key's label above the key. */
    var keyPreviewEnabled: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            if (!value) endPreview(linger = false)
        }

    init {
        isHapticFeedbackEnabled = vibrationEnabled
    }

    /** Parsed outside of drawing. [onDraw] does not read preferences or the night mode. */
    fun applyAppearance(resolved: ResolvedKeyboard, night: Boolean) {
        explicitAppearance = true
        resolvedNight = night
        if (paintResolved == resolved) return
        val sideChanged = paintResolved.sidePaddingDp != resolved.sidePaddingDp
        defaultEffect = VisibleInk.of(resolved.palette.accent, listOf(resolved.palette.key, resolved.palette.background))
        paintResolved = resolved
        // The side space moves every key, so the keys are laid out again.
        if (sideChanged && width > 0 && height > 0) layoutKeys(width, height)
        invalidate()
    }

    /** Editor path: paper again, including after the last key override is removed. */
    fun clearAppearance() {
        explicitAppearance = false
        paintResolved = defaultFromTheme()
        backgroundBitmap = null
        invalidate()
    }

    /**
     * True when the container behind this view draws the background, so this view stays clear and
     * the picture runs unbroken under the bar, the keys and the system-bar strip.
     */
    var backdropOutside: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    fun setBackgroundBitmap(bitmap: Bitmap?, mtime: Long) {
        if (backgroundBitmap === bitmap && backgroundMtime == mtime) return
        backgroundBitmap = bitmap?.takeUnless { it.isRecycled }
        backgroundMtime = mtime
        invalidate()
    }

    /** Plays [paintResolved]'s animation on a letter key. One in the middle leaves room for pieces that fly. */
    fun playAnimationSample() {
        val letters = boxes.filter { sampleKey(it.spec) }
        val box = if (KeyEffects.overlay(paintResolved.animation)) {
            letters.minByOrNull { hypot(it.face.centerX() - width / 2f, it.face.centerY() - height / 2f) }
        } else {
            letters.firstOrNull()
        } ?: return
        val copy = RectF(box.face)
        post { startAnim(copy) }
    }

    /** One key sound at the theme's volume, ignoring the ringer mode. Used by the editor. */
    fun playSoundSample() {
        val resolved = paintResolved
        if (resolved.keySound != KeySound.NONE &&
            SceneHost.of(this)?.playSound(sceneKeys.firstOrNull(), resolved.keySoundVolume, force = true) == true
        ) {
            return
        }
        sounds.play(resolved.keySound, resolved.keySoundVolume, force = true)
    }

    /** Whether [x], [y] (in this view) is on a drawn key. Used by the editor preview. */
    fun hasKeyAt(x: Float, y: Float): Boolean = boxes.any { it.face.contains(x, y) }

    /** The kind of key at [x], [y] (in this view), or null when no key is there. Used by the editor preview. */
    fun keyGroupAt(x: Float, y: Float): KeyGroup? {
        val box = boxes.firstOrNull { it.face.contains(x, y) } ?: return null
        val spec = box.spec
        return KeyGroup.of(spec.keyKind(), spec.role == KeyRole.ACTION || spec.role == KeyRole.MODIFIER)
    }

    /** Plays the key animation on the key at [x], [y]. False when no key is there. */
    fun playAnimationAt(x: Float, y: Float): Boolean {
        val box = boxes.firstOrNull { it.face.contains(x, y) } ?: return false
        val copy = RectF(box.face)
        post { startAnim(copy) }
        return true
    }

    /**
     * Shows a short press of the key at [x], [y], with the theme's own sound when [aloud]. It types nothing. For a
     * keyboard that is only there to be looked at. False when no key is there.
     */
    fun showTap(x: Float, y: Float, aloud: Boolean): Boolean = showTap(boxes.firstOrNull { it.face.contains(x, y) }, aloud)

    /** The same for the enter key, on which every scene does the most. */
    fun showEnter(): Boolean = showTap(boxes.indices.firstOrNull { draws.getOrNull(it)?.kind == KeyKind.ENTER }?.let { boxes[it] }, aloud = false)

    private fun showTap(box: KeyBox?, aloud: Boolean): Boolean {
        if (box == null) return false
        down = box
        pressInScene(box)
        if (aloud) playSoundOf(box)
        startAnim(RectF(box.face))
        invalidate()
        postDelayed({
            if (down === box) down = null
            SceneHost.of(this)?.wake()
            invalidate()
        }, SHOWN_TAP_MS)
        return true
    }

    /**
     * Keys a panel puts where it wants, in place of the rows. The emoji and voice panels lay a view
     * like this over themselves, so their keys are drawn, pressed and heard the same way as every
     * other key and no theme option has to be repeated there. A finger beside the keys goes through
     * to the panel. Null is a normal keyboard.
     */
    var placed: List<PlacedKey>? = null
        set(value) {
            if (field == value) return
            field = value
            if (width > 0 && height > 0) layoutKeys(width, height)
            invalidate()
        }

    /** The theme's key sound, for something a panel draws itself, like an emoji. */
    fun playKeySound() {
        playSoundOf(null)
    }

    /** The sound of [box], or of no key in particular. A scene may have its own; whether there is any sound is the theme's choice. */
    private fun playSoundOf(box: KeyBox?) {
        val resolved = paintResolved
        if (resolved.keySound == KeySound.NONE) return
        val key = sceneKeys.getOrNull(boxes.indexOf(box))
        if (SceneHost.of(this)?.playSound(key, resolved.keySoundVolume) == true) return
        sounds.play(resolved.keySound, resolved.keySoundVolume)
    }

    /** An effect that floats over [face]. The other animations move or cover a key face, which an emoji has not. */
    fun playFloating(face: RectF) {
        if (KeyEffects.overlay(paintResolved.animation)) startAnim(face)
    }

    /** The keys as the scene of the theme sees them, by their place in [boxes]. Empty without a scene. */
    override val sceneKeys = ArrayList<SceneKey>()
    private val knownSceneKeys = HashMap<Int, SceneKey>()

    private var mode = KeyboardMode.ZHUYIN
    private var base = KeyboardMode.ZHUYIN
    private var home = KeyboardMode.ZHUYIN
    private var numberPad = NumberPad.NONE
    private val shiftLock = ShiftLock()
    private var rows = KeyboardLayouts.rows(
        mode,
        base = base,
        fullWidth = fullWidthSymbols,
        latinTopNumberRow = latinTopNumberRow,
    )
    private val boxes = ArrayList<KeyBox>()
    private var down: KeyBox? = null
    private var downPointer = NO_POINTER
    private var downX = 0f
    private var downY = 0f
    private val keyPreview = KeyPreviewPopup(this)
    private var previewBox: KeyBox? = null
    private var previewLinger = false
    private var previewFramePosted = false
    private var spaceCursor: SpaceCursor? = null
    private var lastSpaceTapAt = VoiceGesture.NONE
    private var voiceArmed = false
    private var swipe: KeySwipe? = null
    private var swipeDirection: SwipeDirection? = null
    /** The finger on a letter key, as long as it may still draw words, and the key it is over when it does. */
    private var glide: GlideTracker? = null
    private var glideOver: KeyBox? = null
    private var glideKeys: Map<Char, Spot> = emptyMap()
    private var glideUnit = 0f
    private var glideShift = ShiftMode.OFF
    private var glideGuessedAt = 0L
    private val glideTrail = GlideTrail()
    private val glideRest = Runnable { restGlide() }

    private var backspaceSent = false

    /** [onDeletePress] or [onDeleteHold] ran and [onDeleteRelease] has not yet. */
    private var deletePressed = false

    /** The action the hold timer is already sending, so key-up does not send it once more. */
    private var repeating: KeyAction? = null

    /** A one-shot shift stayed up for a letter burst and clears when the finger lifts. */
    private var burstShift = false
    private val modifierHolds = ArrayList<Pair<Int, ComputerKey>>()
    private var trackpad = false
    private var zhuyinAreas: List<KeyArea> = emptyList()
    private val textBounds = android.graphics.Rect()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val secondaryLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
    }
    private val cornerHintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
    }
    private val swipeLabel = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bitmapMatrix = Matrix()
    private val layerPaint = Paint()
    private val animPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var explicitAppearance = false
    private var resolvedNight = false
    private val draws = ArrayList<KeyDraw>()
    private val shadowShapes = ArrayList<ShadowShape>()

    /** Every face, to keep the shadow out from behind see-through keys. Null when they are opaque. */
    private var shadowHole: Path? = null
    private var shadowLayers: List<ShadowLayer> = emptyList()

    /** How far past the face the shadow reaches, for the redraw rectangle. */
    private var shadowReach = 0f
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL_AND_STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Every drawing shape is worked out when the layout or the theme changes, never in [onDraw]. */
    private var paintResolved: ResolvedKeyboard = defaultFromTheme()
        set(value) {
            field = value
            writingLook = null
            rebuildDraws()
        }

    /** Kept, because the page is drawn again for every bit of a stroke. */
    private var writingLook: WritingLook? = null
    private var backgroundBitmap: Bitmap? = null
    private var backgroundMtime = Long.MIN_VALUE
    private var loggedBlitMtime = Long.MIN_VALUE
    private var animFace: RectF? = null
    private var animKind = KeyAnimation.NONE
    private var animStart = 0L
    private var animT = 1f

    /** The effects drawn above every key. They may overlap. */
    private val fxGroups = EffectGroups()
    private var fxKind = KeyAnimation.NONE
    private val particles = KeyParticles()
    private val fxDirty = RectF()
    /** The theme's accent, strong enough to be seen on the keys and between them. */
    private var defaultEffect = 0
    /** A six-armed snowflake one unit in radius, drawn as lines. */
    private val flakePath = Path().apply {
        for (i in 0 until 6) {
            val a = Math.PI * i / 3.0
            val x = kotlin.math.sin(a).toFloat()
            val y = -kotlin.math.cos(a).toFloat()
            moveTo(0f, 0f)
            lineTo(x, y)
            for (side in intArrayOf(-1, 1)) {
                val b = a + side * Math.PI / 4.0
                moveTo(x * 0.55f, y * 0.55f)
                lineTo(x * 0.55f + 0.34f * kotlin.math.sin(b).toFloat(), y * 0.55f - 0.34f * kotlin.math.cos(b).toFloat())
            }
        }
    }
    private val flakePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 0.2f
    }
    private val sounds by lazy { KeySoundPlayer(context) }

    /** A still hold after a recent space tap. A slide cancels it before this runs. */
    private val voiceHold = Runnable { engageVoice() }

    private val repeat = object : Runnable {
        override fun run() {
            val action = currentRepeat() ?: return
            repeating = action
            if (action == KeyAction.Backspace) backspaceSent = true
            val firing = if (action is KeyAction.Computer && action.key.modifier) {
                action.copy(repeating = true)
            } else {
                action
            }
            if (action == KeyAction.Backspace) {
                traceDelete("repeat", 0f, 0f, swipeDirection, true, DeleteLog.SENT_DELETE)
                deletePressed = true
                onDeleteHold()
            }
            dispatch(firing)
            if (action == KeyAction.Backspace && !backspaceProgress()) {
                repeating = null
                return
            }
            val interval = KeyRepeat.interval(action) ?: return
            postDelayed(this, interval)
        }
    }

    private val longPress = Runnable {
        val spec = down?.spec ?: return@Runnable
        val hold = spec.holdKey
        if (hold != null && swipeDirection == null) {
            beginHold(hold)
            return@Runnable
        }
        val action = spec.secondary ?: return@Runnable
        val face = animCopy()
        release()
        buzz()
        fire(action, animFace = face)
    }

    /** A modifier swipe becomes a hold when the finger stays in that direction. */
    private val holdSwipe = Runnable {
        val direction = swipeDirection ?: return@Runnable
        val action = down?.spec?.swipeAction(direction) ?: return@Runnable
        val key = (action as? KeyAction.Computer)?.key ?: return@Runnable
        if (!key.modifier) return@Runnable
        beginHold(key)
    }

    /** A still finger on space becomes a trackpad, the way a hold does on iOS. */
    private val holdTrackpad = Runnable {
        val cursor = spaceCursor ?: return@Runnable
        if (cursor.tracking || down?.spec?.action != KeyAction.Space) return@Runnable
        cursor.hold()
        if (onTrackpadStart()) showTrackpad() else spaceCursor = null
    }

    /** [base] is the letter keyboard that the symbol pages return to. */
    /** English dictation uses en-US. Zhuyin, and the symbol page opened from it, uses zh-TW. */
    fun voiceLanguageTag(): String {
        if (mode == KeyboardMode.HANDWRITING || home == KeyboardMode.HANDWRITING) return "zh-TW"
        val letters = if (mode.isLetters) mode else base
        return if (letters == KeyboardMode.LATIN) "en-US" else "zh-TW"
    }

    /** Height the landscape keys take back from the bottom spacer. Zero until the view has a width. */
    fun splitGrowthPx(): Int {
        if (!split || width <= 0 || rows.isEmpty()) return 0
        return dp(SplitLayout.GROWTH_DP)
    }

    private fun splitMetrics(width: Float, rowCount: Int): SplitLayout.Metrics {
        val metrics = resources.displayMetrics
        val sized = SplitLayout.metrics(
            width,
            metrics.heightPixels.toFloat(),
            rowCount,
            metrics.density,
            centered = usesCenterCandidates(landscape = split, mode = mode),
            settingDp = landscapeRowDp.toFloat(),
        )
        if (mode != KeyboardMode.HANDWRITING || rowCount <= 0) return sized
        // The candidate bar stays above these rows, so together they are as tall as zhuyin.
        val panel = SplitLayout.panelDp(metrics.heightPixels / metrics.density, landscapeRowDp.toFloat())
        return sized.copy(rowHeight = panel * metrics.density / rowCount)
    }

    /**
     * Where the writing area goes in a view this size, in px. Null on every other keyboard.
     * It is the blank the rows leave, minus the gap that keys keep between them.
     */
    fun writingArea(width: Int, height: Int): RectF? {
        if (mode != KeyboardMode.HANDWRITING || rows.isEmpty() || width <= 0 || height <= 0) return null
        val gapX = writingGap(paintResolved.gapXDp) / 2f
        val gapY = writingGap(paintResolved.gapYDp) / 2f
        val rowHeight = height.toFloat() / rows.size
        // Grid keys draw their outer line inside their own edge. The area reaches over it, so both share one line.
        val shared = if (paintResolved.layout == KeyLayout.GRID) writingBorderPx() else 0f
        if (split) {
            val (left, right) = SplitLayout.blank(rows, splitMetrics(width.toFloat(), rows.size)) ?: return null
            return RectF(left + gapX - shared, gapY, right - gapX + shared, height - gapY)
        }
        val pad = dp(3).toFloat() + sideSpacePx()
        val first = rows.first()
        val units = first.keys.sumOf { it.weight.toDouble() }.toFloat() + first.leading
        val right = pad + (width - 2f * pad) * first.leading / units
        return RectF(pad + gapX, gapY, right - gapX + shared, KeyboardLayouts.WRITING_ROWS * rowHeight - gapY + shared)
    }

    private fun writingGap(dp: Int): Float {
        // Grid keys touch, so the writing area is one more cell of the grid.
        if (paintResolved.layout == KeyLayout.GRID) return 0f
        val density = resources.displayMetrics.density
        // Bare and joined keys may sit edge to edge. The writing area still needs an outline of its own.
        return KeyLook.gapPx(dp, dp(6).toFloat(), density).coerceAtLeast(dp(3).toFloat())
    }

    private fun writingBorderPx(): Float = KeyShape.borderPx(paintResolved.borderDp, resources.displayMetrics.density)

    private fun writingCornerPx(): Float {
        val resolved = paintResolved
        val corner = when (resolved.layout) {
            KeyLayout.GRID -> 0f
            KeyLayout.BARE -> KeyLook.BARE_CORNER_DP
            else -> resolved.cornerDp.toFloat().coerceAtMost(MAX_WRITING_CORNER_DP)
        }
        return corner * resources.displayMetrics.density
    }

    private fun writingRadii(width: Float, height: Float): FloatArray = KeyLook.radii(
        paintResolved.cornerKind,
        writingCornerPx(),
        width,
        height,
        KeyLook.LEAF_SMALL_MAX_DP * resources.displayMetrics.density,
    )

    /**
     * How the writing area looks at this size: a big key of the theme, with its corners, border and
     * cap side. Only the gloss is left out, because dark ink has to be read on it from top to bottom.
     * The shadow is drawn by this view, under everything.
     */
    fun writingLook(width: Float, height: Float): WritingLook {
        writingLook?.takeIf { it.width == width && it.height == height }?.let { return it }
        val resolved = paintResolved
        val density = resources.displayMetrics.density
        val layout = resolved.layout
        val bare = layout == KeyLayout.BARE
        val grid = layout == KeyLayout.GRID
        val cap = layout == KeyLayout.CAP
        val key = resolved.palette.key
        val lined = resolved.borderStyle == KeyBorderStyle.FULL || grid || bare
        val layers = KeyShape.layers(
            cell = KeyBounds(0f, 0f, width, height),
            style = when {
                cap -> KeyBorderStyle.BOTTOM
                lined -> KeyBorderStyle.FULL
                else -> resolved.borderStyle
            },
            borderDp = when {
                cap -> resolved.capDepthDp.toFloat()
                bare -> 1f
                else -> resolved.borderDp
            },
            cornerDp = writingCornerPx() / density,
            density = density,
            split = false,
        )
        val kind = if (grid || bare) CornerKind.ROUND else resolved.cornerKind
        val radii = writingRadii(layers.face.width, layers.face.height)
        val plain = kind == CornerKind.ROUND
        val under = layers.under
        val line = layers.line
        return WritingLook(
            // Bare keys have no face, so the area is only a faint one over the background, with a thin edge.
            fill = if (bare) (key and 0x00FFFFFF) or (KeyLook.bareFaceAlpha() shl 24) else key,
            ink = resolved.labelColor,
            hint = resolved.palette.hint,
            border = if (bare) (resolved.palette.hint and 0x00FFFFFF) or (BARE_WRITING_EDGE_ALPHA shl 24) else resolved.borderColor,
            borderPx = layers.lineWidth,
            side = if (cap) KeyLook.capSide(key, resolved.capDarken) else resolved.borderColor,
            face = rectOf(layers.face),
            facePath = if (plain) null else pathOf(KeyLook.outline(kind, layers.face, radii)),
            under = under?.let { rectOf(it) },
            underPath = if (plain || under == null) null else pathOf(KeyLook.outline(kind, under, radii)),
            line = line?.let { rectOf(it) },
            linePath = if (plain || line == null) {
                null
            } else {
                pathOf(KeyLook.outline(kind, line, KeyLook.shrunk(radii, layers.lineWidth / 2f)))
            },
            cornerPx = layers.radius,
            lineCornerPx = layers.lineRadius,
            typeface = if (resolved.text.isStock) null else KeyFonts.forText(context, resolved.text, context.getString(R.string.handwriting_hint)),
            width = width,
            height = height,
        ).also { writingLook = it }
    }

    /** The globe key in this view, so its list can open above it. Null when there is none. */
    fun globeFace(): RectF? =
        boxes.firstOrNull { it.spec.action == KeyAction.NextKeyboard }?.let { RectF(it.face) }

    /**
     * The blank between the two key groups as (left bound, right bound) in px of this
     * view. Null when this is not landscape or the keyboard has no groups.
     */
    fun splitBlank(): Pair<Float, Float>? = splitBlank(width)

    /** [splitBlank] for a view [widthPx] wide, before this view has been laid out. */
    fun splitBlank(widthPx: Int): Pair<Float, Float>? {
        if (!split || widthPx <= 0 || rows.isEmpty()) return null
        return SplitLayout.blank(rows, splitMetrics(widthPx.toFloat(), rows.size))
    }

    /** [home] is where the symbol pages return to when that is not [base]. */
    fun setMode(
        mode: KeyboardMode,
        base: KeyboardMode = this.base,
        numberPad: NumberPad = NumberPad.NONE,
        home: KeyboardMode = base,
    ) {
        val pad = if (mode == KeyboardMode.NUMBER) numberPad else NumberPad.NONE
        if (this.mode == mode && this.base == base && this.numberPad == pad && this.home == home) return
        this.home = home
        this.mode = mode
        this.base = base
        this.numberPad = pad
        shiftLock.clear()
        rebuild()
    }

    /** The letters type into the emoji search, see [emojiSearchRows]. */
    var emojiSearch = false
        set(value) {
            if (field == value) return
            field = value
            rebuild()
        }

    /** Caps lock does not survive a newly opened keyboard. */
    fun clearShiftLock() {
        if (shiftLock.clear()) rebuild()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        if (placed != null) {
            setMeasuredDimension(width, MeasureSpec.getSize(heightMeasureSpec))
            return
        }
        val height = if (split && width > 0 && rows.isNotEmpty()) {
            (rows.size * splitMetrics(width.toFloat(), rows.size).rowHeight).toInt().coerceAtLeast(1)
        } else {
            // Empty rows still reserve a key area. A non-positive row height uses the default.
            KeyboardHeight.keyAreaHeightPx(
                rows.size,
                rowHeightDp,
                resources.displayMetrics.density,
            )
        }
        setMeasuredDimension(width, height)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        layoutKeys(w, h)
        endPreview(linger = false)
        animFace = null
        AppearanceImageCache.noteSize(this, w, h)
    }

    override fun onDetachedFromWindow() {
        releaseAllHolds()
        stopRepeat()
        glide = null
        removeCallbacks(glideRest)
        glideTrail.clear()
        previewFramePosted = false
        endPreview(linger = false)
        animFace = null
        fxGroups.clear()
        sounds.release()
        SceneHost.of(this)?.removeBoard(this)
        AppearanceImageCache.detach(this)
        super.onDetachedFromWindow()
    }

    /** What lives on the space key, or null. */
    var guest: SpaceGuest? = null
        set(value) {
            field = value
            value?.onKeysShown(visibility == VISIBLE)
            tellGuest()
        }

    /** The space key may be somewhere else, or look different. */
    private fun tellGuest() {
        val guest = guest ?: return
        val space = boxes.indexOfFirst { it.spec.role == KeyRole.SPACE }
        val look = draws.getOrNull(space)
        if (look == null) guest.onSpaceKey(null, 0f, null) else guest.onSpaceKey(look.face, look.radius, look.facePath)
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (changedView === this) guest?.onKeysShown(visibility == VISIBLE)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!explicitAppearance) {
            paintResolved = defaultFromTheme()
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        guest?.onSpaceHeld(boxes.any { it.spec.role == KeyRole.SPACE && looksPressed(it) })
        val host = SceneHost.of(this)
        val scene = host?.painter
        if (scene != null) {
            drawScene(canvas, host, scene)
            return
        }
        val resolved = paintResolved
        val palette = resolved.palette
        val coloring = resolved.coloring
        prepareAnim()
        drawBackdrop(canvas, resolved)
        // All shadows go under all faces, or one key's shadow would darken the key before it.
        drawShadows(canvas)
        val density = resources.displayMetrics.density
        for (index in boxes.indices) {
            val box = boxes[index]
            val d = draws.getOrNull(index) ?: continue
            val pressed = looksPressed(box)
            val stockFace = when {
                trackpad -> palette.key
                pressed -> palette.keyPressed
                box.spec.role == KeyRole.ACTION || box.spec.role == KeyRole.MODIFIER -> palette.keyAction
                else -> palette.key
            }
            // A kind of key that carries its own color draws it, even where keys have no face.
            val ownFace = if (trackpad) KeyColoring.NONE else coloring.face(d.kind, d.group, pressed)
            val face = if (ownFace != KeyColoring.NONE) ownFace else stockFace
            val ownInk = coloring.ink(d.kind, d.group)
            val draw = d.face
            val radius = d.radius
            val bare = resolved.layout == KeyLayout.BARE
            val kind = if (animFace != null && animFace == box.face) animKind else KeyAnimation.NONE
            if (kind == KeyAnimation.POP || kind == KeyAnimation.SINK) {
                canvas.save()
                if (kind == KeyAnimation.POP) {
                    val scale = 1f + 0.08f * pulse(animT)
                    canvas.scale(scale, scale, draw.centerX(), draw.centerY())
                } else {
                    canvas.translate(0f, dp(2).toFloat() * pulse(animT))
                }
            }
            fill.style = Paint.Style.FILL
            val under = d.under
            if (under != null) {
                fill.color = if (resolved.layout == KeyLayout.CAP) {
                    KeyLook.capSide(face, resolved.capDarken)
                } else {
                    resolved.borderColor
                }
                drawShape(canvas, under, radius, d.underPath, fill)
            }
            if (bare && ownFace == KeyColoring.NONE) {
                // No face until a finger is down, and then only a faint one.
                if (pressed) {
                    fill.color = (face and 0x00FFFFFF) or (KeyLook.bareFaceAlpha() shl 24)
                    drawShape(canvas, draw, radius, d.facePath, fill)
                }
            } else {
                fill.color = face
                drawShape(canvas, draw, radius, d.facePath, fill)
            }
            val gloss = d.gloss
            if (gloss != null) {
                glossPaint.shader = gloss
                drawShape(canvas, draw, radius, d.facePath, glossPaint)
            }
            val line = d.line
            if (line != null) {
                // Drawn on the face, so a see-through key does not show the border color under it.
                stroke.color = resolved.borderColor
                stroke.strokeWidth = d.lineWidth
                drawShape(canvas, line, d.lineRadius, d.linePath, stroke)
            }
            val seam = d.seam
            if (seam != null) {
                fill.color = KeyLook.seamColor(resolved.labelColor)
                canvas.drawRect(seam, fill)
            }
            if (d.grid.isNotEmpty()) {
                fill.color = resolved.borderColor
                for (bar in d.grid) canvas.drawRect(bar, fill)
            }
            val chosen = box == down && swipeDirection != null &&
                (box.spec.swipes.isNotEmpty() || box.spec.extraSwipes.isNotEmpty())
            if (chosen) {
                stroke.color = swipeInk()
                stroke.strokeWidth = dp(2).toFloat()
                drawShape(canvas, draw, radius, d.facePath, stroke)
            }
            if (!trackpad) {
                val icon = d.icon
                val ink = when {
                    ownInk != KeyColoring.NONE -> ownInk
                    box.spec.role == KeyRole.SPACE && !resolved.labelOverridden -> palette.hint
                    else -> resolved.labelColor
                }
                val iconInk = if (box.spec.role == KeyRole.SPACE || ownInk != KeyColoring.NONE) ink else resolved.labelColor
                val style = resolved.text
                label.typeface = d.typeface
                label.isFakeBoldText = d.fakeBold
                if (icon != null) {
                    val halo = if (colorsMatch(iconInk, face)) haloColor(face) else null
                    val iconScale = if (style.iconDp == KeyText.ICON_UNSET) {
                        ICON_SCALE
                    } else {
                        (dp(style.iconDp).toFloat() / minOf(draw.width(), draw.height())).coerceIn(0.1f, ICON_SCALE_MAX)
                    }
                    KeyIcons.draw(canvas, icon, draw, iconInk, iconPaint, scale = iconScale, halo = halo)
                } else if (box.spec.diagonal != null) {
                    drawDiagonalKey(canvas, box.spec.diagonal!!, draw, ink, palette, face)
                } else if (d.text.isNotEmpty()) {
                    drawMainLabel(canvas, box, d, draw, ink, face, style, density)
                    drawSmallLabels(canvas, box, d, ink, palette.hint)
                }
                drawSwipeLabels(canvas, box, draw, palette)
            }
            if (kind == KeyAnimation.SINK) {
                animPaint.style = Paint.Style.FILL
                animPaint.color = palette.keyPressed
                animPaint.alpha = 102
                drawShape(canvas, draw, radius, d.facePath, animPaint)
                animPaint.alpha = 255
            } else if (kind == KeyAnimation.RIPPLE) {
                val span = hypot(draw.width().toDouble(), draw.height().toDouble()).toFloat()
                val mixed = resolved.effectColor ?: mix(resolved.labelColor, Color.WHITE, 0.5f)
                val alpha = (180f * (1f - smoothstep(animT))).toInt().coerceIn(0, 255)
                animPaint.style = Paint.Style.FILL
                animPaint.color = (mixed and 0x00FFFFFF) or (alpha shl 24)
                val clip = d.facePath
                if (clip != null) {
                    canvas.save()
                    canvas.clipPath(clip)
                }
                canvas.drawCircle(draw.centerX(), draw.centerY(), smoothstep(animT) * span, animPaint)
                if (clip != null) canvas.restore()
            } else if (kind == KeyAnimation.FLASH) {
                val alpha = (90f * (1f - smoothstep(animT))).toInt().coerceIn(0, 255)
                animPaint.style = Paint.Style.FILL
                animPaint.color = 0x00FFFFFF or (alpha shl 24)
                drawShape(canvas, draw, radius, d.facePath, animPaint)
            }
            if (kind == KeyAnimation.POP || kind == KeyAnimation.SINK) canvas.restore()
        }
        drawOverlay(canvas)
        val face = animFace
        if (face != null && animT < 1f) {
            // The drawn face is inside its cell, but a shadow reaches out of it.
            var left = face.left - shadowReach
            var top = face.top
            var right = face.right + shadowReach
            var bottom = face.bottom + shadowReach
            if (animKind == KeyAnimation.POP) {
                // 1.08 scale grows each side by 4% of the cap, plus half the border stroke.
                val edge = if (paintResolved.borderStyle == KeyBorderStyle.NONE) {
                    0f
                } else {
                    KeyShape.borderPx(paintResolved.borderDp, resources.displayMetrics.density)
                }
                val extraX = (right - left) * 0.04f + edge
                val extraY = (bottom - top) * 0.04f + edge
                left -= extraX
                top -= extraY
                right += extraX
                bottom += extraY
            } else if (animKind == KeyAnimation.SINK) {
                bottom += dp(2).toFloat()
            }
            postInvalidateOnAnimation(
                left.toInt(),
                top.toInt(),
                right.toInt() + 1,
                bottom.toInt() + 1,
            )
        }
    }

    /** Whether the key is drawn pressed: a finger is on it, or what it switches is on. */
    private fun looksPressed(box: KeyBox): Boolean {
        if (trackpad) return false
        val key = (box.spec.action as? KeyAction.Computer)?.key
        return box == down || box == glideOver || box.spec.highlighted ||
            (markedLetter != null && swipeKeyToken(box.spec) == markedLetter) ||
            (key != null && key in armedComputerKeys) ||
            box.spec.holdKey in lockedComputerKeys ||
            box.spec.swipes.values.any { it in lockedComputerKeys }
    }

    /** The English key in the corner, and what a long press types. */
    private fun drawSmallLabels(canvas: Canvas, box: KeyBox, d: KeyDraw, ink: Int, hint: Int) {
        val draw = d.face
        val hintText = d.cornerHint
        if (hintText != null) {
            cornerHintPaint.typeface = null
            cornerHintPaint.textSize = sp(KeyText.CORNER_HINT_SP)
            cornerHintPaint.color = ink
            // A label at the top leaves the lower corner free, so the hint goes there.
            val hintY = if (paintResolved.text.align == LabelAlign.CENTER) {
                draw.top - cornerHintPaint.ascent() + dp(1)
            } else {
                draw.bottom - cornerHintPaint.descent() - dp(1)
            }
            canvas.drawText(hintText, draw.right - dp(4), hintY, cornerHintPaint)
        }
        val secondary = box.spec.secondary
        if (secondary is KeyAction.Character) {
            secondaryLabel.textAlign = Paint.Align.RIGHT
            secondaryLabel.color = hint
            secondaryLabel.textSize = sp(10f)
            val secX = draw.right - dp(4)
            val secY = draw.top - secondaryLabel.ascent() + dp(2)
            canvas.drawText(secondary.value.toString(), secX, secY, secondaryLabel)
        }
    }

    /** The faces and what is on them come from [scene]. The small signs are the same as in every other theme. */
    private fun drawScene(canvas: Canvas, host: SceneHost, scene: ScenePainter) {
        host.addBoard(this)
        syncSceneKeys(host)
        prepareAnim()
        var moves = false
        host.inStage(canvas, this) {
            for (key in sceneKeys) {
                if (key.held != (key.press == 1f)) moves = true
                scene.drawKey(canvas, key)
            }
        }
        if (!trackpad) {
            for (index in boxes.indices) {
                val box = boxes[index]
                val d = draws.getOrNull(index) ?: continue
                val ink = scene.hintInk(sceneKeys[index])
                val palette = paintResolved.palette.copy(hint = ink)
                val chosen = box == down && swipeDirection != null &&
                    (box.spec.swipes.isNotEmpty() || box.spec.extraSwipes.isNotEmpty())
                if (chosen) {
                    stroke.color = swipeInk()
                    stroke.strokeWidth = dp(2).toFloat()
                    drawShape(canvas, d.face, d.radius, d.facePath, stroke)
                }
                if (d.icon == null && box.spec.diagonal != null) {
                    label.typeface = d.typeface
                    label.isFakeBoldText = d.fakeBold
                    drawDiagonalSigns(canvas, box.spec.diagonal!!, d.face, ink)
                    // They are its swipe labels too.
                    continue
                } else if (d.icon == null && d.text.isNotEmpty()) {
                    drawSmallLabels(canvas, box, d, ink, ink)
                }
                drawSwipeLabels(canvas, box, d.face, palette)
            }
        }
        drawOverlay(canvas)
        if (moves) host.wake()
    }

    /** Brings [sceneKeys] up to date with [boxes]. A key that stays keeps its object, and how far down it is. */
    private fun syncSceneKeys(host: SceneHost) {
        val density = resources.displayMetrics.density
        val left = host.leftOf(this)
        val top = host.topOf(this)
        sceneKeys.clear()
        var row = -1
        var rowTop = Float.NaN
        for (index in boxes.indices) {
            val box = boxes[index]
            val d = draws.getOrNull(index) ?: continue
            if (box.face.top != rowTop) {
                rowTop = box.face.top
                row++
            }
            val id = (if (placed != null) KeyboardMode.values().size else mode.ordinal) * SCENE_IDS_PER_MODE + index
            val key = knownSceneKeys.getOrPut(id) { SceneKey(id) }
            key.x = (left + d.face.left) / density
            key.y = (top + d.face.top) / density
            key.w = d.face.width() / density
            key.h = d.face.height() / density
            key.row = row
            key.kind = when (d.kind) {
                KeyKind.TONE -> SceneKeyKind.TONE
                KeyKind.SPACE -> SceneKeyKind.SPACE
                KeyKind.ENTER -> SceneKeyKind.ENTER
                KeyKind.FUNCTION -> SceneKeyKind.FUNCTION
                else -> SceneKeyKind.LETTER
            }
            val blank = trackpad || box.spec.diagonal != null
            key.text = if (blank) "" else d.text
            key.icon = if (blank) null else d.icon
            key.held = looksPressed(box)
            sceneKeys += key
        }
    }

    /** Tells the scene that a finger came down on [box]. */
    private fun pressInScene(box: KeyBox?) {
        val host = SceneHost.of(this) ?: return
        if (host.painter == null || box == null) return
        if (sceneKeys.size != boxes.size) syncSceneKeys(host)
        host.press(sceneKeys.getOrNull(boxes.indexOf(box)) ?: return)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            if (writing()) return false
            if (placed != null && boxes.none { it.rect.contains(event.x, event.y) }) return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val index = event.actionIndex
                val x = event.getX(index)
                val y = event.getY(index)
                // The click leaves before anything else on this touch, including the held
                // key's commit below, so the vibration lands with the finger.
                val onKey = onLetterPick == null && boxes.any { it.rect.contains(x, y) }
                val buzzed = onKey && vibrationEnabled
                if (buzzed) buzz()
                // Only a new touch sounds. A held delete repeating does not come through here.
                if (onKey) playSoundOf(boxes.firstOrNull { it.rect.contains(x, y) })
                // A finger landing before the held one lifts commits the held key first,
                // so fast two-thumb rollover keeps both keys in order.
                commitHeld(event.eventTime)
                press(event.getPointerId(index), x, y, event.eventTime, buzzed)
            }
            MotionEvent.ACTION_MOVE -> {
                if (moveSpace(event)) return true
                if (moveSwipe(event)) return true
                if (moveGlide(event)) return true
                val box = down ?: return true
                val index = event.findPointerIndex(downPointer)
                if (index >= 0 && heldBox(box, event.getX(index), event.getY(index)) != box) {
                    release()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                val index = event.actionIndex
                val pointer = event.getPointerId(index)
                if (modifierHolds.any { it.first == pointer }) {
                    releaseHold(pointer)
                    if (pointer == downPointer) release()
                    return true
                }
                if (pointer != downPointer) return true
                if (glide?.gliding == true) {
                    endGlide(event.getX(index), event.getY(index), event.eventTime)
                    return true
                }
                if (onLetterPick != null) {
                    val box = down
                    val token = box?.spec?.let { swipeKeyToken(it) }
                    val stillOnKey = box != null && box == heldBox(box, event.getX(index), event.getY(index))
                    release()
                    if (stillOnKey && token != null) onLetterPick?.invoke(token)
                    return true
                }
                val box = down
                val released = if (glide != null) {
                    // It went too short a way to draw anything, so it is still the tap it began as.
                    box
                } else if (box == null) {
                    hit(event.getX(index), event.getY(index))
                } else {
                    heldBox(box, event.getX(index), event.getY(index))
                }
                val tracking = trackpad
                val direction = swipe?.move(
                    event.getX(index) - downX,
                    event.getY(index) - downY,
                )
                val tapped = box != null && !tracking && direction == null && box == released
                val unlocked = tapped && unlockLockedModifiers(box.spec)
                val action = if (box == null || tracking || unlocked) {
                    null
                } else {
                    fresh(ReleaseAction.resolve(box.spec, direction, box == released))
                }
                if (box != null && box.spec.action == KeyAction.Backspace) {
                    val dx = event.getX(index) - downX
                    val dy = event.getY(index) - downY
                    val sent = when {
                        action == KeyAction.Backspace -> DeleteLog.SENT_DELETE
                        action is KeyAction.Computer && action.key == ComputerKey.FORWARD_DELETE ->
                            DeleteLog.SENT_FORWARD
                        action != null -> "other"
                        tracking -> "none:cancel"
                        direction != null && box.spec.swipeAction(direction) == null -> "none:unset-direction"
                        box != released -> "none:left-key"
                        else -> "none:already-sent"
                    }
                    traceDelete("up", dx, dy, direction, box == released, sent)
                }
                val linger = action != null && box != null &&
                    (direction != null || (box == released && KeyPreview.visible(box.spec)))
                val face = if (action != null) animCopy() else null
                release(lingerPreview = linger)
                if (action != null) fire(action, event.eventTime, face)
                if (action == KeyAction.Space) lastSpaceTapAt = event.eventTime
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (down?.spec?.action == KeyAction.Backspace) {
                    traceDelete("up", 0f, 0f, swipeDirection, true, "none:cancel")
                }
                animFace = null
                release()
                releaseAllHolds()
            }
        }
        return true
    }

    private fun press(pointer: Int, x: Float, y: Float, eventTime: Long, buzzed: Boolean = false) {
        down = hit(x, y)
        downPointer = pointer
        downX = x
        downY = y
        val spec = down?.spec
        invalidate()
        if (onLetterPick != null) return
        pressInScene(down)
        guest?.let { if (down != null && width > 0) it.onFinger(x / width, onSpace = spec?.role == KeyRole.SPACE) }
        // Feedback on touch, not on release. The key itself still fires on release.
        // The floating label waits until this frame is submitted.
        if (spec != null && vibrationEnabled && !buzzed) buzz()
        armPreview(down)
        val hasSwipes = spec != null && (spec.swipes.isNotEmpty() || spec.extraSwipes.isNotEmpty())
        swipe = if (hasSwipes) KeySwipe(slop = dp(22).toFloat()) else null
        swipeDirection = null
        backspaceSent = false
        repeating = null
        if (spec?.action == KeyAction.Backspace) {
            deletePressed = true
            onDeletePress()
        }
        if (spec?.action != KeyAction.Space) lastSpaceTapAt = VoiceGesture.NONE
        if (!hasSwipes) startGlide(x, y, eventTime)
        when {
            spec?.action == KeyAction.Space -> {
                voiceArmed = VoiceGesture.armed(lastSpaceTapAt, eventTime)
                if (trackpadAllowed()) {
                    spaceCursor = SpaceCursor(slop = dp(10).toFloat())
                    spaceCursor?.down(x, y)
                }
                if (voiceArmed) {
                    postDelayed(voiceHold, VoiceGesture.HOLD_MS)
                } else if (spaceCursor != null) {
                    postDelayed(holdTrackpad, ViewConfiguration.getLongPressTimeout().toLong())
                }
            }
            spec?.action == KeyAction.Backspace && !hasSwipes -> {
                backspaceSent = true
                traceDelete("down", 0f, 0f, null, true, DeleteLog.SENT_DELETE)
                val face = animCopy()
                // Before the first delete, so the time that one takes does not push the hold back.
                postDelayed(repeat, KeyRepeat.DELAY_MS)
                fire(spec.action, eventTime, face)
            }
            spec?.action == KeyAction.Backspace -> {
                traceDelete("down", 0f, 0f, null, true, "none:wait-release")
                postDelayed(repeat, KeyRepeat.DELAY_MS)
            }
            else -> {
                if (spec != null && KeyRepeat.schedules(mode, spec.action)) {
                    postDelayed(repeat, KeyRepeat.DELAY_MS)
                }
                if (spec?.holdKey != null || spec?.secondary != null) postDelayed(longPress, 400L)
            }
        }
    }

    /**
     * True once the space gesture owns the finger, including across the rest of the keyboard.
     * Leaving the space key before the slop still cancels, the same as any other key.
     */
    private fun moveSpace(event: MotionEvent): Boolean {
        val cursor = spaceCursor ?: return false
        val index = event.findPointerIndex(downPointer)
        if (index < 0) return false
        val wasTracking = cursor.tracking
        val travel = cursor.move(event.getX(index), event.getY(index)) ?: return false
        if (!wasTracking) {
            voiceArmed = false
            removeCallbacks(voiceHold)
            if (!onTrackpadStart()) {
                spaceCursor = null
                removeCallbacks(holdTrackpad)
                return false
            }
            showTrackpad()
        }
        val (dx, dy) = travel
        if ((dx != 0f || dy != 0f) && onCursorGlide(dx, dy)) tick()
        return true
    }

    private fun showTrackpad() {
        removeCallbacks(holdTrackpad)
        down = null
        trackpad = true
        swipe = null
        swipeDirection = null
        endPreview(linger = false)
        onTrackpadActive(true)
        invalidate()
    }

    /** Watches a finger that went down on a letter key, in case it draws words. */
    private fun startGlide(x: Float, y: Float, eventTime: Long) {
        val letter = glideLetter(down?.spec ?: return) ?: return
        if (letter !in glideKeys || !glideAllowed()) return
        glideShift = shiftLock.mode
        glide = if (mode == KeyboardMode.ZHUYIN) {
            GlideTracker(glideUnit, x, y, eventTime, pauseMs = glidePauseMs)
        } else {
            GlideTracker(glideUnit, x, y, eventTime, onSpaceBar = ::onSpaceBar)
        }
    }

    /** The glyph or lowercase letter of a key that can be part of a word. A tone is marked by a tap. */
    private fun glideLetter(spec: KeySpec): Char? = when (val action = spec.action) {
        is KeyAction.Bopomofo -> action.label.singleOrNull()?.takeIf { ZhuyinPhonology.classify(it).let { kind -> kind != null && kind != ZhuyinClass.TONE } }
        is KeyAction.Character -> action.value.lowercaseChar().takeIf { mode == KeyboardMode.LATIN && it in 'a'..'z' }
        else -> null
    }

    /** Letters end close above the space bar, so its upper edge does not count. */
    private fun onSpaceBar(x: Float, y: Float): Boolean = boxes.any { box ->
        box.spec.action == KeyAction.Space && x >= box.rect.left && x < box.rect.right &&
            y >= box.rect.top + box.rect.height() * SPACE_BAR_EDGE
    }

    /** True while this finger may draw words, so leaving the key does not cancel it. */
    private fun moveGlide(event: MotionEvent): Boolean {
        val track = glide ?: return false
        val index = event.findPointerIndex(downPointer)
        if (index < 0) return false
        for (at in 0 until event.historySize) {
            glideTo(track, event.getHistoricalX(index, at), event.getHistoricalY(index, at), event.getHistoricalEventTime(at))
        }
        glideTo(track, event.getX(index), event.getY(index), event.eventTime)
        if (!track.gliding) return true
        if (glideTrailShown) glideTrail.moved()
        overKey(boxes.firstOrNull { it.rect.contains(event.getX(index), event.getY(index)) })
        waitForRest(track)
        if (event.eventTime - glideGuessedAt >= GUESS_EVERY_MS) {
            glideGuessedAt = event.eventTime
            strokeOf(track, toSpace = false)?.let { onGlide(it, false) }
        }
        return true
    }

    private fun glideTo(track: GlideTracker, x: Float, y: Float, time: Long) {
        val began = !track.gliding
        track.move(x, y, time, leftKey = down?.rect?.contains(x, y) != true)
        if (began && track.gliding) beginGlide(track, time)
        track.finishedWord?.let { word ->
            tick()
            glideWord(word)
        }
    }

    private fun beginGlide(track: GlideTracker, time: Long) {
        stopRepeat()
        endPreview(linger = false)
        down = null
        glideGuessedAt = time
        if (glideTrailShown) {
            glideTrail.setBounds(0, 0, width, height)
            glideTrail.follow(track, glideUnit, trailInk())
            overlay.remove(glideTrail)
            overlay.add(glideTrail)
        }
        invalidate()
    }

    /** The theme's accent, whatever color its key effects have. Worked out here because a plain theme has no effect color. */
    private fun trailInk(): Int = paintResolved.palette.run { VisibleInk.of(accent, listOf(key, background)) }

    /** The key under a gliding finger is drawn pressed. */
    private fun overKey(box: KeyBox?) {
        val next = box?.takeIf { glideLetter(it.spec) != null }
        if (glideOver == next) return
        glideOver = next
        invalidate()
    }

    private fun waitForRest(track: GlideTracker) {
        removeCallbacks(glideRest)
        val due = track.restDue() ?: return
        postDelayed(glideRest, maxOf(0L, due - SystemClock.uptimeMillis()))
    }

    /** The finger stopped moving, so no event says that it rests. */
    private fun restGlide() {
        val track = glide ?: return
        if (!track.rest(SystemClock.uptimeMillis())) return
        tick()
        if (glideTrailShown) glideTrail.moved()
        strokeOf(track, toSpace = false)?.let { onGlide(it, false) }
    }

    private fun strokeOf(track: GlideTracker, toSpace: Boolean): GlideStroke? {
        if (mode == KeyboardMode.ZHUYIN) return GlideStroke(track.path(), glideKeys)
        return track.word(toSpace)?.let { GlideStroke(it.path, glideKeys, it.fromSpace, it.toSpace, glideShift) }
    }

    /** A word is done. The next one is only a capital with caps lock. */
    private fun glideWord(word: GlideTracker.Word) {
        onGlide(GlideStroke(word.path, glideKeys, word.fromSpace, word.toSpace, glideShift), true)
        if (glideShift == ShiftMode.ONCE) glideShift = ShiftMode.OFF
    }

    /** The finger lifted, or another one came down, which ends the glide just the same. */
    private fun endGlide(x: Float, y: Float, eventTime: Long) {
        val track = glide ?: return
        glideTo(track, x, y, eventTime)
        val last = strokeOf(track, toSpace = false)
        val shifted = shiftLock.mode == ShiftMode.ONCE && glideShift == ShiftMode.OFF || last?.shift == ShiftMode.ONCE
        glide = null
        release()
        if (last != null) onGlide(last, true) else onGlideDropped()
        if (shifted && shiftLock.releaseOnce()) rebuild()
    }

    private fun clearGlide() {
        val dropped = glide?.gliding == true
        glide = null
        removeCallbacks(glideRest)
        if (glideOver != null) {
            glideOver = null
            invalidate()
        }
        glideTrail.fadeOut { overlay.remove(glideTrail) }
        if (dropped) onGlideDropped()
    }

    /**
     * True while this finger is choosing a computer key.
     * The direction is measured from the touch-down point, including after the finger
     * has left the key. A quick slide otherwise crosses the key edge before the slop
     * and the press is cancelled. Releasing outside the key before a direction is
     * chosen still types nothing. A direction with no assignment types nothing.
     */
    private fun moveSwipe(event: MotionEvent): Boolean {
        val gesture = swipe ?: return false
        val index = event.findPointerIndex(downPointer)
        if (index < 0) return false
        val direction = gesture.move(event.getX(index) - downX, event.getY(index) - downY)
        if (direction != swipeDirection) {
            swipeDirection = direction
            repeating = null
            releaseHold(downPointer)
            if (direction != null) {
                removeCallbacks(longPress)
                removeCallbacks(repeat)
                endDeletePress()
                scheduleHoldSwipe(direction)
                scheduleArrowRepeat(direction)
            } else {
                removeCallbacks(holdSwipe)
                val spec = down?.spec
                if (spec != null && KeyRepeat.schedules(mode, spec.action)) {
                    postDelayed(repeat, KeyRepeat.DELAY_MS)
                }
                if (spec?.holdKey != null || spec?.secondary != null) {
                    removeCallbacks(longPress)
                    postDelayed(longPress, 400L)
                }
            }
            updateSwipePreview(direction)
            invalidate()
        }
        return true
    }

    /** A repeating key starts once the finger has stayed in that direction. */
    private fun scheduleArrowRepeat(direction: SwipeDirection) {
        val action = down?.spec?.swipeAction(direction) ?: return
        if (KeyRepeat.interval(action) == null || action == KeyAction.Backspace) return
        postDelayed(repeat, KeyRepeat.DELAY_MS)
    }

    /** Backspace with no direction, or the computer key whose direction the finger is holding. */
    private fun currentRepeat(): KeyAction? {
        val spec = down?.spec ?: return null
        val direction = swipeDirection
        val action = if (direction == null) spec.action else spec.swipeAction(direction)
        if (action == null || KeyRepeat.interval(action) == null) return null
        if (direction != null && action == KeyAction.Backspace) return null
        return action
    }

    /** Drops a key the hold timer already delivered, so release does not send it again. */
    private fun fresh(action: KeyAction?): KeyAction? {
        if (action == null || KeyRepeat.alreadyDelivered(action, repeating, backspaceSent)) return null
        return action
    }

    private fun scheduleHoldSwipe(direction: SwipeDirection) {
        removeCallbacks(holdSwipe)
        val key = (down?.spec?.swipeAction(direction) as? KeyAction.Computer)?.key
        if (key != null && key.modifier) postDelayed(holdSwipe, 400L)
    }

    private fun updateSwipePreview(direction: SwipeDirection?) {
        val box = down
        val action = if (box != null && direction != null) box.spec.swipeAction(direction) else null
        when {
            action is KeyAction.Computer && box != null -> showSwipePreview(box, action.key.label)
            action is KeyAction.SetMode && box != null -> showSwipePreview(
                box,
                KeyboardMark.short(action.mode),
            )
            action is KeyAction.Punctuation && box != null -> showSwipePreview(box, action.text)
            action is KeyAction.Character && box != null -> showSwipePreview(box, action.value.toString())
            direction != null -> {
                previewBox = null
                keyPreview.hide()
            }
            box != null -> armPreview(box)
        }
    }

    private fun showSwipePreview(box: KeyBox, text: String) {
        if (!keyPreviewEnabled || !isAttachedToWindow) return
        previewLinger = false
        previewBox = null
        keyPreview.cancelDismiss()
        showKeyPreview(text, box.face)
    }

    /**
     * Commits the key still under a finger so a second finger can type.
     * A modifier that is already held stays down. A key the hold timer already sent is not sent again.
     */
    private fun commitHeld(eventTime: Long) {
        glide?.takeIf { it.gliding }?.let { track ->
            endGlide(track.x(track.count - 1), track.y(track.count - 1), eventTime)
            return
        }
        if (trackpad) {
            release()
            return
        }
        if (onLetterPick != null) {
            val token = down?.spec?.let { swipeKeyToken(it) }
            release()
            if (token != null) onLetterPick?.invoke(token)
            return
        }
        if (downPointer != NO_POINTER && modifierHolds.any { it.first == downPointer }) {
            detachHeldPointer()
            return
        }
        val spec = down?.spec ?: run {
            release()
            return
        }
        val direction = swipeDirection
        val unlocked = direction == null && unlockLockedModifiers(spec)
        val action = when {
            unlocked -> null
            direction != null -> fresh(spec.swipeAction(direction))
            else -> fresh(spec.action)
        }
        val linger = action != null && (direction != null || KeyPreview.visible(spec))
        val face = if (action != null) animCopy() else null
        release(lingerPreview = linger)
        if (action != null) fire(action, eventTime, face)
    }

    /** Drops the gesture under the current finger without lifting a modifier it is holding. */
    private fun detachHeldPointer() {
        stopRepeat()
        removeCallbacks(holdTrackpad)
        swipe = null
        swipeDirection = null
        down = null
        downPointer = NO_POINTER
        endPreview(linger = false)
        invalidate()
    }

    private fun beginHold(key: ComputerKey) {
        val pointer = downPointer
        if (pointer == NO_POINTER) return
        modifierHolds.removeAll { it.first == pointer }
        modifierHolds += pointer to key
        onModifierHold(key, true)
        removeCallbacks(longPress)
        removeCallbacks(holdSwipe)
        buzz()
        invalidate()
    }

    /** Forgets the finger. A lock stays until the key is tapped again. */
    private fun releaseHold(pointer: Int) {
        modifierHolds.removeAll { it.first == pointer }
    }

    /**
     * A tap on a key that locked Ctrl, Alt, Fn, or ⌘ releases those modifiers and types nothing.
     * Returns true when a lock was released.
     */
    private fun unlockLockedModifiers(spec: KeySpec): Boolean {
        val locked = ArrayList<ComputerKey>()
        val hold = spec.holdKey
        if (hold != null && hold.modifier && hold in lockedComputerKeys) locked += hold
        for (key in spec.swipes.values) {
            if (key.modifier && key in lockedComputerKeys && key !in locked) locked += key
        }
        if (locked.isEmpty()) return false
        for (key in locked) onModifierHold(key, false)
        return true
    }

    private fun releaseAllHolds() {
        val pointers = modifierHolds.map { it.first }.distinct()
        for (pointer in pointers) releaseHold(pointer)
    }

    private fun engageVoice() {
        if (!voiceArmed || spaceCursor?.tracking == true) return
        voiceArmed = false
        lastSpaceTapAt = VoiceGesture.NONE
        removeCallbacks(holdTrackpad)
        onVoice()
        release()
    }

    private fun release(lingerPreview: Boolean = false) {
        val endBurst = burstShift
        burstShift = false
        releaseHold(downPointer)
        stopRepeat()
        clearGlide()
        voiceArmed = false
        removeCallbacks(holdTrackpad)
        val wasTracking = trackpad
        spaceCursor = null
        swipe = null
        swipeDirection = null
        trackpad = false
        down = null
        downPointer = NO_POINTER
        endPreview(lingerPreview && !wasTracking)
        invalidate()
        if (wasTracking) onTrackpadActive(false)
        if (endBurst && shiftLock.releaseOnce()) rebuild()
    }

    /**
     * Shows the floating label after the pressed-key frame is submitted.
     * Adding the popup window talks to the window manager and does not return until that call does,
     * so running it inside the touch handler holds the highlight back.
     */
    private fun armPreview(box: KeyBox?) {
        previewLinger = false
        val next = box?.takeIf { keyPreviewEnabled && KeyPreview.visible(it.spec) }
        if (next == null) {
            previewBox = null
            keyPreview.hide()
            return
        }
        previewBox = next
        keyPreview.cancelDismiss()
        if (previewFramePosted) return
        val observer = viewTreeObserver
        if (!observer.isAlive) {
            presentPreview()
            return
        }
        previewFramePosted = true
        if (Build.VERSION.SDK_INT >= 29) {
            observer.registerFrameCommitCallback { presentPreview() }
            return
        }
        observer.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
            override fun onDraw() {
                post {
                    if (observer.isAlive) observer.removeOnDrawListener(this)
                    presentPreview()
                }
            }
        })
    }

    private fun presentPreview() {
        previewFramePosted = false
        val box = previewBox ?: return
        previewBox = null
        if (!keyPreviewEnabled || !isAttachedToWindow) {
            previewLinger = false
            return
        }
        showKeyPreview(box.spec.label, box.face)
        if (previewLinger || down != box) {
            previewLinger = false
            keyPreview.hideLater(themeLinger())
        }
    }

    private fun endPreview(linger: Boolean) {
        if (linger && (previewFramePosted || keyPreview.isShowing)) {
            previewLinger = true
            if (!previewFramePosted) {
                previewLinger = false
                keyPreview.hideLater(themeLinger())
            }
            return
        }
        previewLinger = false
        previewBox = null
        keyPreview.hide()
    }

    /** One tick per move that actually crossed a character or a line. */
    private fun tick() {
        if (!vibrationEnabled) return
        val effect = if (Build.VERSION.SDK_INT >= 27) {
            HapticFeedbackConstants.TEXT_HANDLE_MOVE
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        performHapticFeedback(effect)
    }

    /**
     * Vibrates for a key the finger just landed on.
     * The click goes to [TapHaptics]' own thread at once, so it starts with the touch and
     * the touch handler does not wait on system_server.
     * A device without a scalable click keeps the system tap. [performHapticFeedback] is a
     * window call on the main thread, so that one still waits until the pressed-key frame
     * is submitted and does not hold the highlight back.
     */
    private fun buzz() {
        if (!vibrationEnabled) return
        if (haptics.tap(vibrationScale)) return
        val observer = viewTreeObserver
        if (!observer.isAlive) {
            systemTap()
            return
        }
        if (Build.VERSION.SDK_INT >= 29) {
            observer.registerFrameCommitCallback {
                systemTap()
            }
            return
        }
        observer.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
            override fun onDraw() {
                post {
                    if (observer.isAlive) observer.removeOnDrawListener(this)
                    systemTap()
                }
            }
        })
    }

    /**
     * A click scaled by [vibrationScale]. A full primitive click is 1.
     * Devices that cannot scale a click keep the system tap.
     */
    private fun playTap() {
        if (!vibrationEnabled) return
        if (haptics.tap(vibrationScale)) return
        systemTap()
    }

    private fun systemTap() {
        if (!vibrationEnabled || vibrationScale <= 0f) return
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    /** One click at the current strength, including while the settings switch is off. */
    internal fun playVibrationSample() {
        val enabled = vibrationEnabled
        vibrationEnabled = true
        try {
            playTap()
        } finally {
            vibrationEnabled = enabled
        }
    }

    /** A zhuyin key from a touch carries the keys that touch may have meant. */
    private fun fire(action: KeyAction, eventTime: Long? = null, animFace: RectF? = null) {
        val stage = action is KeyAction.Bopomofo && eventTime != null
        if (stage) KeyStages.begin(System.nanoTime())
        val typed = if (stage) {
            val areas = zhuyinAreas
            val likely = TouchModel.nearby(downX, downY, areas, keyPrior())
            if (action is KeyAction.Bopomofo) {
                areas.firstOrNull { it.label == action.label }?.let { area ->
                    if (area.width > 0f && area.height > 0f) {
                        onTouchSample(
                            action.label,
                            (downX - area.centerX) / area.width,
                            (downY - area.centerY) / area.height,
                        )
                    }
                }
            }
            action.copy(nearby = TouchModel.withAdjacent(likely, action.label, areas))
        } else {
            action
        }
        dispatch(typed, haptic = false)
        if (stage) KeyStages.closeTail()
        if (stage) KeyStages.armDraw()
        // This key's keyHandled claims the draw. A later key must not keep it.
        eventTime?.let(onTyped)
        if (animFace != null) {
            val copy = animFace
            post { startAnim(copy) }
        }
    }

    private fun themeLinger(): Long {
        val linger = paintResolved.previewLingerMs
        return if (linger > 0) linger.toLong() else KeyPreview.LINGER_MS
    }

    /**
     * The key's own text: size from the theme (shrunk to fit the face), place, font and backing.
     * Nothing here creates an object, so it can run for every key on every frame.
     */
    private fun drawMainLabel(
        canvas: Canvas,
        box: KeyBox,
        d: KeyDraw,
        draw: RectF,
        ink: Int,
        face: Int,
        style: com.fskeyboard.ime.ui.KeyTextStyle,
        density: Float,
    ) {
        val text = d.text
        val hasSwipes = box.spec.swipes.isNotEmpty() || box.spec.extraSwipes.isNotEmpty()
        val tone = box.spec.role == KeyRole.TONE
        val shortKey = split && draw.height() < dp(28)
        val single = text.length == 1 && !hasSwipes
        val stock = when {
            text.length >= 6 -> sp(11f)
            text.length >= 4 -> sp(13f)
            text.length > 1 -> sp(15f)
            hasSwipes -> sp(16f)
            shortKey -> draw.height() * 0.6f
            else -> sp(20f)
        }
        val toneChosen = tone && single && style.toneSp != KeyText.TONE_UNSET
        val wanted = when {
            toneChosen -> sp(style.toneSp.toFloat())
            single && shortKey -> stock
            else -> KeyText.scaled(stock, style.labelSp)
        }
        val align = style.align
        val hint = d.cornerHint
        label.textAlign = if (KeyText.leftAligned(align)) Paint.Align.LEFT else Paint.Align.CENTER
        label.textSize = wanted
        val hintRoom = if (hint != null) dpf(KeyText.HINT_ROOM_DP) else 0f
        // With a hint in the upper corner the label moves down by half of what the hint takes.
        val centerY = draw.centerY() + if (align == LabelAlign.CENTER) hintRoom / 2f else 0f
        val needFit = wanted > stock || align != LabelAlign.CENTER || hint != null
        if (needFit) {
            val fitted = KeyText.fit(
                size = wanted,
                textWidth = label.measureText(text),
                // The hint only keeps off what is drawn, not the empty room a font has above and below.
                glyphHeight = if (hintRoom > 0f) wanted else label.descent() - label.ascent(),
                faceW = draw.width(),
                faceH = draw.height(),
                sideMargin = dpf(KeyText.SIDE_MARGIN_DP),
                align = align,
                hintRoom = hintRoom,
                leftPad = dpf(KeyText.LEFT_PAD_DP),
            )
            // A text that already did not fit in the stock size is not made smaller than it was.
            label.textSize = if (wanted > stock && hint == null) maxOf(fitted, stock) else fitted
        }
        val byGlyph = tone && (style.toneSp != KeyText.TONE_UNSET || split) && align == LabelAlign.CENTER
        val baseline = if (byGlyph) {
            // Tone marks sit at the edge of the em box, so center the glyph itself.
            label.getTextBounds(text, 0, text.length, textBounds)
            centerY - (textBounds.top + textBounds.bottom) / 2f
        } else {
            KeyText.baseline(align, draw.top, centerY, label.ascent(), label.descent(), dpf(KeyText.TOP_PAD_DP))
        }
        val x = KeyText.anchorX(align, draw.left, draw.centerX(), dpf(KeyText.LEFT_PAD_DP))
        when (style.backing) {
            LabelBacking.NONE -> Unit
            LabelBacking.SHADOW -> {
                label.style = Paint.Style.FILL
                label.color = (style.backingColor and 0x00FFFFFF) or (KeyText.OUTLINE_ALPHA_PERCENT * 255 / 100 shl 24)
                canvas.drawText(text, x, baseline + dpf(KeyText.SHADOW_DP), label)
            }
            LabelBacking.OUTLINE -> {
                label.style = Paint.Style.STROKE
                label.strokeJoin = Paint.Join.ROUND
                label.strokeWidth = dpf(KeyText.OUTLINE_DP)
                label.color = (style.backingColor and 0x00FFFFFF) or (KeyText.OUTLINE_ALPHA_PERCENT * 255 / 100 shl 24)
                canvas.drawText(text, x, baseline, label)
                label.style = Paint.Style.FILL
                label.strokeWidth = 0f
            }
        }
        drawHaloText(canvas, text, x, baseline, label, ink, face, density)
        label.textAlign = Paint.Align.CENTER
    }

    private fun dpf(value: Float): Float = value * resources.displayMetrics.density

    private fun showKeyPreview(label: String, face: RectF) {
        keyPreview.palette = paintResolved.palette.copy(text = paintResolved.labelColor)
        val textStyle = paintResolved.text
        keyPreview.typeface = if (textStyle.isStock) null else KeyFonts.forText(context, textStyle, label)
        keyPreview.show(label, face, width)
    }

    private fun dispatch(action: KeyAction, haptic: Boolean = true) {
        if (action == KeyAction.Shift) {
            shiftLock.onShift()
            rebuild()
            return
        }
        if (haptic) playTap()
        val sending = action.applyingShift(shiftLock.mode)
        KeyStages.onKeyEntered()
        traced("ime.dispatch") { onKey(sending) }
        KeyStages.onKeyReturned()
        val keepShift = action is KeyAction.Character && repeating == action
        if (keepShift) burstShift = true
        if (sending.consumesOneShotShift() && shiftLock.onCharacter(keepShift)) rebuild()
    }

    private fun rebuild() {
        rows = KeyboardLayouts.rows(
            mode,
            shifted = shiftLock.uppercase,
            base = base,
            fullWidth = fullWidthSymbols,
            capsLock = shiftLock.mode == ShiftMode.LOCKED,
            enter = enterChoice,
            latinTopNumberRow = latinTopNumberRow,
            computerKeys = computerKeys,
            computerMap = computerMap,
            numberPad = numberPad,
            zhuyinComputerLayout = zhuyinComputerLayout,
            split = split,
            home = home,
        ).let { if (emojiSearch) emojiSearchRows(it) else it }
        requestLayout()
        if (width > 0 && height > 0) {
            layoutKeys(width, height)
        }
        invalidate()
    }

    private fun layoutKeys(width: Int, height: Int) {
        boxes.clear()
        draws.clear()
        zhuyinAreas = emptyList()
        val own = placed
        if (own != null) {
            for (key in own) boxes += KeyBox(key.spec, key.hit, key.cell, round = key.round)
            rebuildDraws()
            return
        }
        if (rows.isEmpty() || width == 0 || height == 0) {
            tellGuest()
            return
        }
        val sidePx = sideSpacePx()
        val pad = dp(3).toFloat() + sidePx
        val available = width - 2f * pad
        val rowHeight = height.toFloat() / rows.size
        var top = 0f
        for (row in rows) {
            if (row.splitX.isNotEmpty()) {
                val metrics = splitMetrics(width.toFloat(), rows.size)
                for ((index, key) in row.keys.withIndex()) {
                    boxes += KeyBox(
                        key,
                        RectF(
                            SplitLayout.hitLeft(row, index, metrics),
                            top,
                            SplitLayout.hitRight(row, index, metrics),
                            top + rowHeight,
                        ),
                        RectF(
                            SplitLayout.left(row, index, metrics),
                            top,
                            SplitLayout.right(row, index, metrics),
                            top + rowHeight,
                        ),
                    )
                }
                top += rowHeight
                continue
            }
            val units = row.keys.sumOf { it.weight.toDouble() }.toFloat() +
                row.leading + row.trailing + row.splitGap
            val unit = available / units
            var left = pad + row.leading * unit
            for ((index, key) in row.keys.withIndex()) {
                if (row.splitGap > 0f && index > 0 && index == row.splitAt) {
                    left += row.splitGap * unit
                }
                val cellWidth = key.weight * unit
                val face = RectF(left, top, left + cellWidth, top + rowHeight)
                var hit = face
                if (mode == KeyboardMode.LATIN) {
                    val reach = LatinEdgeReach.hit(
                        index, row.keys.size, face.left, face.right,
                        row.leading * unit, row.trailing * unit,
                    )
                    if (reach.first != face.left || reach.second != face.right) {
                        hit = RectF(reach.first.coerceAtLeast(0f), face.top, reach.second.coerceAtMost(width.toFloat()), face.bottom)
                    }
                }
                boxes += KeyBox(key, hit, face)
                left += cellWidth
            }
            top += rowHeight
        }
        extendZhuyinEdges(width)
        if (sidePx > 0) extendEdgeHits(width, sidePx)
        zhuyinAreas = boxes.mapNotNull { box ->
            val action = box.spec.action as? KeyAction.Bopomofo ?: return@mapNotNull null
            val face = box.touch
            KeyArea(action.label, face.centerX(), face.centerY(), face.width(), face.height())
        }
        val letters = boxes.mapNotNull { box -> glideLetter(box.spec)?.let { it to box.face } }
        glideUnit = letters.firstOrNull()?.second?.width() ?: 0f
        glideKeys = if (glideUnit <= 0f) emptyMap() else letters.associate { (letter, face) ->
            letter to Spot(face.centerX() / glideUnit, face.centerY() / glideUnit)
        }
        rebuildDraws()
    }

    /** The drawn shape of one key. Built in [rebuildDraws]. A null path means a plain rounded rectangle. */
    private class KeyDraw {
        val face = RectF()
        var radius = 0f
        var facePath: Path? = null
        var under: RectF? = null
        var underPath: Path? = null
        var line: RectF? = null
        var lineRadius = 0f
        var linePath: Path? = null
        var lineWidth = 0f
        var seam: RectF? = null
        var grid: Array<RectF> = emptyArray()
        var gloss: Shader? = null
        var kind: KeyKind = KeyKind.FUNCTION
        var group: KeyGroup = KeyGroup.LETTER

        /** What the key says: its label, or the space text of the theme. Not drawn beside an [icon]. */
        var text: String = ""
        var icon: KeyIcon? = null

        /** The typeface of [text], loaded when laying out. Null is the system default. */
        var typeface: android.graphics.Typeface? = null
        var fakeBold = false

        /** The English key printed in the corner, or null. */
        var cornerHint: String? = null
    }

    /** What casts one shadow: a key with its cap side, or a whole run of joined keys. */
    private class ShadowShape(val rect: RectF, val radius: Float, val path: Path?)

    private fun pathOf(ops: List<PathOp>): Path {
        val path = Path()
        for (op in ops) {
            when (op) {
                is PathOp.Move -> path.moveTo(op.x, op.y)
                is PathOp.Line -> path.lineTo(op.x, op.y)
                is PathOp.Quad -> path.quadTo(op.cx, op.cy, op.x, op.y)
                PathOp.Close -> path.close()
            }
        }
        return path
    }

    private fun boundsOf(r: RectF) = KeyBounds(r.left, r.top, r.right, r.bottom)

    private fun rectOf(b: KeyBounds) = RectF(b.left, b.top, b.right, b.bottom)

    /** Turns the layout and the theme into the rectangles, paths and gradients [onDraw] uses. */
    private fun rebuildDraws() {
        makeDraws()
        tellGuest()
    }

    private fun makeDraws() {
        draws.clear()
        shadowShapes.clear()
        shadowHole = null
        shadowLayers = emptyList()
        shadowReach = 0f
        if (boxes.isEmpty()) return
        val resolved = paintResolved
        val layout = resolved.layout
        val density = resources.displayMetrics.density
        val defaultGap = dp(6).toFloat()
        // Bare keys show a face only under a finger, so they keep the stock gap and corner.
        val own = layout != KeyLayout.BARE
        val gapX = if (own) KeyLook.gapPx(resolved.gapXDp, defaultGap, density) else defaultGap
        val gapY = if (own) KeyLook.gapPx(resolved.gapYDp, defaultGap, density) else defaultGap
        val cells = boxes.map { boundsOf(it.face) }
        val flags = if (layout == KeyLayout.JOINED) {
            KeyLook.joinFlags(boxes.mapIndexed { i, b -> JoinCell(b.spec.keyKind(), cells[i]) })
        } else {
            null
        }
        val edges = if (layout == KeyLayout.GRID) KeyLook.gridEdges(cells) else null
        val small = KeyLook.LEAF_SMALL_MAX_DP * density
        val colors = if (layout == KeyLayout.SPLIT || layout == KeyLayout.CAP) {
            KeyLook.glossColors(resolved.glossPercent)
        } else {
            null
        }
        val shadowed = layout == KeyLayout.SPLIT || layout == KeyLayout.JOINED || layout == KeyLayout.CAP
        if (shadowed) {
            shadowLayers = KeyLook.shadowLayers(resolved.shadowPercent, density)
            val widest = shadowLayers.firstOrNull()
            if (widest != null) shadowReach = widest.dy + widest.grow
        }
        val casts = shadowLayers.isNotEmpty()
        val seeThrough = Color.alpha(resolved.palette.key) < 255 || Color.alpha(resolved.palette.keyAction) < 255
        val hole = if (casts && seeThrough) Path() else null
        var runLeft = 0f
        for (i in boxes.indices) {
            val box = boxes[i]
            val flag = flags?.get(i) ?: JoinFlags(left = false, right = false)
            var cell = KeyLook.face(cells[i], layout, gapX, gapY, flag)
            val pill = box.round || resolved.tonePill && box.spec.role == KeyRole.TONE &&
                (layout == KeyLayout.SPLIT || layout == KeyLayout.CAP)
            if (pill) {
                val side = minOf(cell.width, cell.height)
                val cx = (cell.left + cell.right) / 2f
                val cy = (cell.top + cell.bottom) / 2f
                cell = KeyBounds(cx - side / 2f, cy - side / 2f, cx + side / 2f, cy + side / 2f)
            }
            val cornerDp = when {
                pill -> 100f
                layout == KeyLayout.GRID -> 0f
                layout == KeyLayout.BARE -> KeyLook.BARE_CORNER_DP
                else -> resolved.cornerDp.toFloat()
            }
            val kind = if (pill || layout == KeyLayout.GRID || layout == KeyLayout.BARE) {
                CornerKind.ROUND
            } else {
                resolved.cornerKind
            }
            val corners = if (flags != null) KeyLook.cornersOf(flag) else Corners.ALL
            val cap = layout == KeyLayout.CAP
            val layers = KeyShape.layers(
                cell = cell,
                style = when {
                    cap -> KeyBorderStyle.BOTTOM
                    // A round key has no cell lines to share, so in the grid it carries its own.
                    box.round && layout == KeyLayout.GRID -> KeyBorderStyle.FULL
                    else -> resolved.borderStyle
                },
                borderDp = if (cap) resolved.capDepthDp.toFloat() else resolved.borderDp,
                cornerDp = cornerDp,
                density = density,
                split = split && !pill,
            )
            val plain = KeyLook.isPlain(kind, corners)
            val radii = KeyLook.radii(kind, layers.radius, layers.face.width, layers.face.height, small, corners)
            val d = KeyDraw()
            d.kind = box.spec.keyKind()
            d.group = KeyGroup.of(d.kind, box.spec.role == KeyRole.ACTION || box.spec.role == KeyRole.MODIFIER)
            val textStyle = resolved.text
            val spaceText = textStyle.spaceText
            // The theme's own words take the place of the space icon, and no words at all leave it blank.
            val ownText = if (box.spec.role == KeyRole.SPACE) spaceText else null
            d.text = ownText ?: if (box.spec.words != 0) context.getString(box.spec.words) else box.spec.label
            d.icon = if (ownText != null) null else box.spec.icon
            val sample = box.spec.diagonal?.let { it.first + it.second } ?: d.text
            val keyFace = if (textStyle.isStock) null else KeyFonts.forText(context, textStyle, sample)
            d.typeface = keyFace
            d.fakeBold = keyFace != null && KeyFonts.fakeBold(textStyle, keyFace, context)
            d.cornerHint = if (textStyle.cornerHint == CornerHint.QWERTY && box.spec.action is KeyAction.Bopomofo) {
                QwertyHints.of(box.spec.label)
            } else {
                null
            }
            d.face.set(layers.face.left, layers.face.top, layers.face.right, layers.face.bottom)
            d.radius = layers.radius
            if (!plain) {
                d.facePath = pathOf(KeyLook.outline(kind, layers.face, radii))
            }
            val under = layers.under
            if (under != null) {
                d.under = rectOf(under)
                if (!plain) d.underPath = pathOf(KeyLook.outline(kind, under, radii))
            }
            if (hole != null) {
                val facePath = d.facePath
                if (facePath != null) {
                    hole.addPath(facePath)
                } else {
                    hole.addRoundRect(d.face, d.radius, d.radius, Path.Direction.CW)
                }
            }
            if (casts) {
                // A run of joined keys casts one shadow, or the overlaps would show between keys.
                if (!flag.left) runLeft = layers.face.left
                if (!flag.right) {
                    val reach = KeyBounds(runLeft, layers.face.top, layers.face.right, under?.bottom ?: layers.face.bottom)
                    val whole = KeyLook.radii(kind, layers.radius, reach.width, reach.height, small)
                    val path = if (kind == CornerKind.ROUND) null else pathOf(KeyLook.outline(kind, reach, whole))
                    shadowShapes += ShadowShape(rectOf(reach), layers.radius, path)
                }
            }
            val line = layers.line
            if (line != null) {
                d.line = rectOf(line)
                d.lineRadius = layers.lineRadius
                d.lineWidth = layers.lineWidth
                if (!plain) {
                    val inner = KeyLook.shrunk(radii, layers.lineWidth / 2f)
                    d.linePath = pathOf(KeyLook.borderLine(kind, line, inner, flag, layers.face))
                }
            }
            if (layout == KeyLayout.JOINED && flag.right) {
                d.seam = rectOf(KeyLook.seam(layers.face, density))
            }
            if (edges != null && !box.round) {
                val width = KeyShape.borderPx(resolved.borderDp, density)
                d.grid = KeyLook.gridLines(cell, width, edges[i]).map { rectOf(it) }.toTypedArray()
            }
            if (colors != null) {
                d.gloss = LinearGradient(
                    0f, layers.face.top, 0f, layers.face.bottom, colors, KeyLook.GLOSS_STOPS, Shader.TileMode.CLAMP,
                )
            }
            draws += d
        }
        val area = if (casts) writingArea(width, height) else null
        if (area != null) {
            val page = boundsOf(area)
            val radius = writingCornerPx()
            val path = if (resolved.cornerKind == CornerKind.ROUND) {
                null
            } else {
                pathOf(KeyLook.outline(resolved.cornerKind, page, writingRadii(page.width, page.height)))
            }
            shadowShapes += ShadowShape(area, radius, path)
            if (path != null) hole?.addPath(path) else hole?.addRoundRect(area, radius, radius, Path.Direction.CW)
        }
        shadowHole = hole
    }

    private fun drawShape(canvas: Canvas, rect: RectF, radius: Float, path: Path?, paint: Paint) {
        if (path != null) canvas.drawPath(path, paint) else canvas.drawRoundRect(rect, radius, radius, paint)
    }

    private fun drawShadows(canvas: Canvas) {
        if (shadowShapes.isEmpty()) return
        canvas.save()
        shadowHole?.let { canvas.clipOutPath(it) }
        for (layer in shadowLayers) {
            shadowPaint.color = (((layer.alpha * 255f) + 0.5f).toInt().coerceIn(0, 255)) shl 24
            shadowPaint.strokeWidth = layer.grow * 2f
            canvas.save()
            canvas.translate(0f, layer.dy)
            for (shape in shadowShapes) drawShape(canvas, shape.rect, shape.radius, shape.path, shadowPaint)
            canvas.restore()
        }
        canvas.restore()
    }

    /**
     * ㄇ and ㄣ sit against the stagger blank. The hit target takes most of that
     * blank. The drawn key keeps its grid cell, and [KeyBox.touch] keeps the
     * geometry the touch model learns from. Computer zhuyin has no gutter.
     */
    /** The theme's left and right space in pixels. None in landscape. */
    private fun sideSpacePx(): Int = BackgroundSpacing.sidePx(
        paintResolved.sidePaddingDp,
        resources.displayMetrics.density,
        landscape = split,
    )

    /**
     * With side space, the first and last key of every row reach the edge of the view. A finger on
     * the blank still lands on the nearest key. The drawn key does not change.
     */
    private fun extendEdgeHits(width: Int, sidePx: Int) {
        val rowsByTop = boxes.groupBy { it.face.top }
        for (index in boxes.indices) {
            val box = boxes[index]
            val row = rowsByTop[box.face.top] ?: continue
            val first = row.minByOrNull { it.face.left }
            val last = row.maxByOrNull { it.face.right }
            val span = BackgroundSpacing.hitSpan(
                box.rect.left,
                box.rect.right,
                isFirst = box === first,
                isLast = box === last,
                sidePx = sidePx,
                viewWidth = width.toFloat(),
            )
            if (span.first == box.rect.left && span.second == box.rect.right) continue
            boxes[index] = box.copy(rect = RectF(span.first, box.rect.top, span.second, box.rect.bottom))
        }
    }

    private fun extendZhuyinEdges(width: Int) {
        if (mode != KeyboardMode.ZHUYIN || zhuyinComputerLayout) return
        val margin = dp(3).toFloat() + sideSpacePx()
        val limit = width.toFloat()
        for (index in boxes.indices) {
            val box = boxes[index]
            val label = (box.spec.action as? KeyAction.Bopomofo)?.label ?: continue
            val reach = ZhuyinEdgeReach.adjust(
                label = label,
                left = box.rect.left,
                right = box.rect.right,
                blankLeft = box.rect.left - margin,
                blankRight = limit - margin - box.rect.right,
            ) ?: continue
            val hit = RectF(
                reach.hitLeft.coerceAtLeast(0f),
                box.rect.top,
                reach.hitRight.coerceAtMost(limit),
                box.rect.bottom,
            )
            val touch = RectF(
                reach.drawLeft.coerceAtLeast(0f),
                box.face.top,
                reach.drawRight.coerceAtMost(limit),
                box.face.bottom,
            )
            boxes[index] = box.copy(rect = hit, touch = touch)
        }
    }

    private fun drawSwipeLabels(canvas: Canvas, box: KeyBox, draw: RectF, palette: KeyboardPalette) {
        val labels = box.spec.swipeLabels()
        if (labels.isEmpty()) return
        val active = if (box == down) swipeDirection else null
        for ((direction, text) in labels) {
            if (direction == active) {
                drawSwipeChip(canvas, draw, direction, text)
            } else {
                drawSwipeHint(canvas, box, draw, palette, direction, text)
            }
        }
    }

    /** The selected corner fills enough of the key that the choice reads at a glance. */
    private fun drawSwipeChip(canvas: Canvas, draw: RectF, direction: SwipeDirection, text: String) {
        swipeLabel.textSize = sp(if (text.length > 2) 11f else 14f)
        swipeLabel.color = swipeOnInk()
        swipeLabel.textAlign = Paint.Align.CENTER
        val textWidth = swipeLabel.measureText(text)
        val textHeight = swipeLabel.descent() - swipeLabel.ascent()
        val padX = dp(6).toFloat()
        val padY = dp(4).toFloat()
        val chipW = maxOf(draw.width() * 0.45f, textWidth + padX * 2f).coerceAtMost(draw.width())
        val chipH = maxOf(draw.height() * 0.45f, textHeight + padY * 2f).coerceAtMost(draw.height())
        val chip = swipeChipRect(draw, direction, chipW, chipH)
        val radius = dp(8).toFloat()
        fill.color = swipeInk()
        canvas.drawRoundRect(chip, radius, radius, fill)
        val baseline = chip.centerY() - (swipeLabel.ascent() + swipeLabel.descent()) / 2f
        canvas.drawText(text, chip.centerX(), baseline, swipeLabel)
    }

    private fun swipeChipRect(draw: RectF, direction: SwipeDirection, width: Float, height: Float): RectF {
        val left = when (direction) {
            SwipeDirection.LEFT, SwipeDirection.UP_LEFT, SwipeDirection.DOWN_LEFT -> draw.left
            SwipeDirection.RIGHT, SwipeDirection.UP_RIGHT, SwipeDirection.DOWN_RIGHT -> draw.right - width
            else -> draw.centerX() - width / 2f
        }
        val top = when (direction) {
            SwipeDirection.UP, SwipeDirection.UP_LEFT, SwipeDirection.UP_RIGHT -> draw.top
            SwipeDirection.DOWN, SwipeDirection.DOWN_LEFT, SwipeDirection.DOWN_RIGHT -> draw.bottom - height
            else -> draw.centerY() - height / 2f
        }
        return RectF(left, top, left + width, top + height)
    }

    /**
     * Draws a key split by a real diagonal line from top-left to bottom-right.
     * [pair].first sits in the upper-left triangle, [pair].second in the
     * lower-right. The main label is not drawn.
     */
    private fun drawDiagonalKey(
        canvas: Canvas,
        pair: Pair<String, String>,
        draw: RectF,
        ink: Int,
        palette: KeyboardPalette,
        face: Int,
    ) {
        val density = resources.displayMetrics.density
        fun dp(v: Float) = v * density
        // The diagonal itself, inset slightly so it does not touch the rounded corners.
        val inset = dp(6f)
        stroke.color = palette.hint
        stroke.strokeWidth = dp(1.2f)
        stroke.style = Paint.Style.STROKE
        canvas.drawLine(
            draw.left + inset, draw.top + inset,
            draw.right - inset, draw.bottom - inset,
            stroke,
        )
        // Upper-left small label.
        label.textSize = sp(13f)
        label.color = ink
        label.textAlign = Paint.Align.LEFT
        val ulBaseline = draw.top + dp(4f) - label.ascent()
        drawHaloText(canvas, pair.first, draw.left + dp(5f), ulBaseline, label, ink, face, density)
        // Lower-right small label.
        label.textAlign = Paint.Align.RIGHT
        val lrBaseline = draw.bottom - dp(4f) - label.descent()
        drawHaloText(canvas, pair.second, draw.right - dp(5f), lrBaseline, label, ink, face, density)
        label.textAlign = Paint.Align.LEFT
    }

    /**
     * What [drawDiagonalKey] shows, for a key that a scene drew. Such a key can have any
     * shape, so both signs stay near its middle, on either side of a short line.
     */
    private fun drawDiagonalSigns(canvas: Canvas, pair: Pair<String, String>, draw: RectF, ink: Int) {
        val density = resources.displayMetrics.density
        val alongX = draw.width() * .22f
        val alongY = draw.height() * .2f
        stroke.color = ink
        stroke.strokeWidth = 1.2f * density
        stroke.style = Paint.Style.STROKE
        canvas.drawLine(
            draw.centerX() - alongX * .45f, draw.centerY() - alongY * .45f,
            draw.centerX() + alongX * .45f, draw.centerY() + alongY * .45f,
            stroke,
        )
        label.textSize = sp(18f)
        label.color = ink
        label.textAlign = Paint.Align.LEFT
        for ((sign, side) in listOf(pair.first to -1f, pair.second to 1f)) {
            label.getTextBounds(sign, 0, sign.length, textBounds)
            canvas.drawText(
                sign,
                draw.centerX() + side * alongX - textBounds.exactCenterX(),
                draw.centerY() + side * alongY - textBounds.exactCenterY(),
                label,
            )
        }
    }

    /** Corner hints stay small. A latched modifier keeps the old accent chip. */
    private fun drawSwipeHint(
        canvas: Canvas,
        box: KeyBox,
        draw: RectF,
        palette: KeyboardPalette,
        direction: SwipeDirection,
        text: String,
    ) {
        val key = box.spec.swipes[direction]
        val armed = key != null && key in armedComputerKeys
        val pad = dp(2).toFloat()
        swipeLabel.textSize = sp(8f)
        swipeLabel.color = if (armed) palette.text else palette.hint
        val textWidth = swipeLabel.measureText(text)
        val textHeight = swipeLabel.descent() - swipeLabel.ascent()
        val alongTop = direction == SwipeDirection.UP ||
            direction == SwipeDirection.UP_LEFT ||
            direction == SwipeDirection.UP_RIGHT
        val alongBottom = direction == SwipeDirection.DOWN ||
            direction == SwipeDirection.DOWN_LEFT ||
            direction == SwipeDirection.DOWN_RIGHT
        val baseline = when {
            alongTop -> draw.top + pad - swipeLabel.ascent()
            alongBottom -> draw.bottom - pad - swipeLabel.descent()
            else -> draw.centerY() - (swipeLabel.ascent() + swipeLabel.descent()) / 2f
        }
        val alignLeft = direction == SwipeDirection.LEFT ||
            direction == SwipeDirection.UP_LEFT ||
            direction == SwipeDirection.DOWN_LEFT
        val alignRight = direction == SwipeDirection.RIGHT ||
            direction == SwipeDirection.UP_RIGHT ||
            direction == SwipeDirection.DOWN_RIGHT
        swipeLabel.textAlign = when {
            alignLeft -> Paint.Align.LEFT
            alignRight -> Paint.Align.RIGHT
            else -> Paint.Align.CENTER
        }
        val x = when {
            alignLeft -> draw.left + pad
            alignRight -> draw.right - pad
            else -> draw.centerX()
        }
        if (armed) {
            val left = when (swipeLabel.textAlign) {
                Paint.Align.LEFT -> x
                Paint.Align.RIGHT -> x - textWidth
                else -> x - textWidth / 2f
            }
            val top = baseline + swipeLabel.ascent()
            fill.color = palette.accent
            canvas.drawRoundRect(
                left - dp(1),
                top,
                left + textWidth + dp(1),
                top + textHeight,
                dp(2).toFloat(),
                dp(2).toFloat(),
                fill,
            )
        }
        canvas.drawText(text, x, baseline, swipeLabel)
    }

    /** The chosen direction of a computer key. A theme with its own colors marks it with its accent. */
    private fun swipeInk(): Int {
        val resolved = paintResolved
        if (resolved.swipeColor != null) return resolved.swipeColor
        return if (resolvedNight) Color.parseColor("#8EB4F0") else Color.parseColor("#2F6FDB")
    }

    private fun swipeOnInk(): Int {
        val chosen = paintResolved.swipeColor
        if (chosen != null) return OwnDefaults.inkOn(chosen)
        return if (resolvedNight) Color.parseColor("#1C1C1E") else Color.WHITE
    }

    private fun defaultFromTheme(): ResolvedKeyboard {
        resolvedNight = isNightMode()
        return resolveKeyboard(theme, resolvedNight, AppearanceOverrides.NONE, appearanceDir = null)
    }

    private fun prepareAnim() {
        val face = animFace ?: return
        val duration = KeyEffects.durationMs(animKind, paintResolved.effectSpeedPercent)
        animT = if (duration <= 0) {
            1f
        } else {
            ((SystemClock.uptimeMillis() - animStart).toFloat() / duration).coerceIn(0f, 1f)
        }
        if (animT >= 1f) animFace = face.let { null }
    }

    private fun startAnim(face: RectF) {
        val kind = paintResolved.animation
        if (kind == KeyAnimation.NONE || kind.durationMs <= 0) return
        if (KeyEffects.overlay(kind)) {
            startOverlay(kind, face)
            return
        }
        animKind = kind
        animStart = SystemClock.uptimeMillis()
        animFace = face
        animT = 0f
        invalidate()
    }

    private fun overlayMs(): Int = KeyEffects.durationMs(fxKind, paintResolved.effectSpeedPercent)

    /** Adds a group. The oldest makes room when there are already three. */
    private fun startOverlay(kind: KeyAnimation, face: RectF) {
        val particle = ParticleMotion.count(kind) > 0
        // Read each time. The phone's setting can change while the keyboard is open.
        if (particle && !ValueAnimator.areAnimatorsEnabled()) return
        if (fxKind != kind) fxGroups.clear()
        fxKind = kind
        fxGroups.add(
            face.left, face.top, face.right, face.bottom,
            SystemClock.uptimeMillis(), overlayMs(), if (particle) EffectGroups.LEAVE_MS else 0,
        )
        invalidate()
    }

    private fun effectInk(): Int {
        val resolved = paintResolved
        return resolved.effectColor ?: defaultEffect
    }

    /** Draws every live group above all the keys. Nothing is allocated here. */
    private fun drawOverlay(canvas: Canvas) {
        if (fxGroups.count == 0) return
        val now = SystemClock.uptimeMillis()
        val ms = overlayMs()
        fxGroups.dropFinished(now, ms)
        val ink = effectInk()
        for (i in 0 until fxGroups.count) {
            fxDirty.set(fxGroups.left(i), fxGroups.top(i), fxGroups.right(i), fxGroups.bottom(i))
            val t = fxGroups.progress(i, now, ms)
            when (fxKind) {
                KeyAnimation.GLOW -> drawGlow(canvas, fxDirty, t, ink)
                KeyAnimation.SNOW -> drawSnow(canvas, fxDirty, t, ink)
                else -> particles.draw(
                    canvas, fxKind, t, fxDirty.centerX(), fxDirty.centerY(), fxDirty.height(),
                    resources.displayMetrics.density, ink, paintResolved.palette.key, fxGroups.strength(i, now),
                )
            }
            // Only the area this group can reach is drawn again.
            val reach = if (fxKind == KeyAnimation.GLOW) {
                maxOf(fxDirty.width(), fxDirty.height()) * 1.2f
            } else {
                fxDirty.height() * KeyEffects.REACH + dp(12)
            }
            fxDirty.inset(-reach, -reach)
            postInvalidateOnAnimation(
                fxDirty.left.toInt(),
                fxDirty.top.toInt(),
                fxDirty.right.toInt() + 1,
                fxDirty.bottom.toInt() + 1,
            )
        }
    }

    private fun drawGlow(canvas: Canvas, face: RectF, t: Float, ink: Int) {
        animPaint.style = Paint.Style.FILL
        val span = maxOf(face.width(), face.height())
        for (layer in 0..1) {
            val alpha = (255f * KeyEffects.glowAlpha(layer, t)).toInt().coerceIn(0, 255)
            animPaint.color = (ink and 0x00FFFFFF) or (alpha shl 24)
            canvas.drawCircle(face.centerX(), face.centerY(), span * KeyEffects.glowRadius(layer, t), animPaint)
        }
    }

    private fun drawSnow(canvas: Canvas, face: RectF, t: Float, ink: Int) {
        val density = resources.displayMetrics.density
        val unit = face.height()
        val alpha = (255f * KeyEffects.snowAlpha(t)).toInt().coerceIn(0, 255)
        flakePaint.color = (ink and 0x00FFFFFF) or (alpha shl 24)
        for (n in KeyEffects.SNOW.indices) {
            val flake = KeyEffects.SNOW[n]
            val size = flake.sizeDp * density * (1f - 0.4f * t)
            canvas.save()
            canvas.translate(
                face.centerX() + KeyEffects.flakeX(flake, t) * unit,
                face.centerY() + KeyEffects.flakeY(flake, t) * unit,
            )
            canvas.scale(size, size)
            canvas.rotate(flake.dx * 90f * t)
            canvas.drawPath(flakePath, flakePaint)
            canvas.restore()
        }
    }

    /** Taken before release() clears [down]. The posted runnable keeps this copy and does not read [down]. */
    private fun animCopy(): RectF? {
        if (paintResolved.animation == KeyAnimation.NONE) return null
        val face = down?.face ?: return null
        return RectF(face)
    }

    private fun sampleKey(spec: KeySpec): Boolean {
        return spec.icon == null &&
            spec.label.isNotEmpty() &&
            spec.role != KeyRole.ACTION &&
            spec.role != KeyRole.MODIFIER &&
            spec.role != KeyRole.SPACE
    }

    private fun drawBackdrop(canvas: Canvas, resolved: ResolvedKeyboard) {
        if (backdropOutside) return
        val background = resolved.palette.background
        val alpha = resolved.alphaPercent
        val bitmap = backgroundBitmap?.takeUnless { it.isRecycled }
        if (alpha >= 100) {
            canvas.drawColor(background)
            if (bitmap != null) blit(canvas, bitmap, background)
            return
        }
        if (bitmap == null) return
        val fade = alpha.coerceIn(0, 100) / 100f
        layerPaint.alpha = (fade * 255f).toInt().coerceIn(0, 255)
        val count = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), layerPaint)
        canvas.drawColor(background or 0xFF000000.toInt())
        blit(canvas, bitmap, background)
        canvas.restoreToCount(count)
        layerPaint.alpha = 255
    }

    private fun blit(canvas: Canvas, bitmap: Bitmap, fallback: Int) {
        try {
            val bw = bitmap.width.toFloat().coerceAtLeast(1f)
            val bh = bitmap.height.toFloat().coerceAtLeast(1f)
            val vw = width.toFloat().coerceAtLeast(1f)
            val vh = height.toFloat().coerceAtLeast(1f)
            val scale = maxOf(vw / bw, vh / bh)
            bitmapMatrix.setScale(scale, scale)
            bitmapMatrix.postTranslate((vw - bw * scale) / 2f, (vh - bh * scale) / 2f)
            canvas.drawBitmap(bitmap, bitmapMatrix, bitmapPaint)
        } catch (error: RuntimeException) {
            if (loggedBlitMtime != backgroundMtime) {
                loggedBlitMtime = backgroundMtime
                Log.i(TAG, error.javaClass.simpleName)
            }
            canvas.drawColor(fallback or 0xFF000000.toInt())
        }
    }

    /**
     * The pressed key stays while the finger is inside its rectangle.
     * Sense applies only after the point has left that rectangle.
     */
    private fun heldBox(box: KeyBox, x: Float, y: Float): KeyBox? {
        val label = (box.spec.action as? KeyAction.Bopomofo)?.label
        val rect = box.rect
        if (label == null) {
            if (rect.contains(x, y)) return box
            // A slow thumb drifting off an English letter still types the letter it pressed.
            if (keepsLatinLetter(box)) return box
            return hit(x, y)
        }
        if (heldLabel(rect.left, rect.top, rect.right, rect.bottom, label, x, y, null) == label) {
            return box
        }
        val sensed = (hit(x, y)?.spec?.action as? KeyAction.Bopomofo)?.label
        val held = heldLabel(rect.left, rect.top, rect.right, rect.bottom, label, x, y, sensed)
        if (held == null) return null
        if (held == label) return box
        return boxes.firstOrNull { (it.spec.action as? KeyAction.Bopomofo)?.label == held }
    }

    private fun keepsLatinLetter(box: KeyBox): Boolean {
        return mode == KeyboardMode.LATIN && onLetterPick == null &&
            box.spec.action is KeyAction.Character
    }

    private fun traceDelete(
        phase: String,
        dx: Float,
        dy: Float,
        direction: SwipeDirection?,
        onKey: Boolean,
        sent: String,
    ) {
        val log = deleteLog ?: return
        if (!log.recording) return
        val density = resources.displayMetrics.density
        log.key(
            System.currentTimeMillis(),
            mode.name,
            computerKeys,
            phase,
            dx / density,
            dy / density,
            direction?.name ?: "none",
            onKey,
            sent,
        )
    }

    private fun hit(x: Float, y: Float): KeyBox? {
        val inside = boxes.firstOrNull { it.rect.contains(x, y) }
        if (mode != KeyboardMode.ZHUYIN) return inside
        if (inside != null && inside.spec.action !is KeyAction.Bopomofo) return inside
        val owner = (inside?.spec?.action as? KeyAction.Bopomofo)?.label
        val label = TouchModel.sense(x, y, zhuyinAreas, owner, touchPrior()) ?: return inside
        return boxes.firstOrNull { (it.spec.action as? KeyAction.Bopomofo)?.label == label } ?: inside
    }

    private fun stopRepeat() {
        removeCallbacks(repeat)
        removeCallbacks(longPress)
        removeCallbacks(holdSwipe)
        removeCallbacks(voiceHold)
        endDeletePress()
    }

    private fun endDeletePress() {
        if (!deletePressed) return
        deletePressed = false
        onDeleteRelease()
    }

    private fun sp(value: Float): Float {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            value,
            resources.displayMetrics,
        )
    }

    /**
     * [rect] is the hit target. [face] is the drawn key, and matches [rect] until a
     * latin edge grows. [touch] feeds the zhuyin touch model and defaults to [face];
     * ㄇ and ㄣ keep a wider [touch] while [face] stays one grid cell.
     */
    private data class KeyBox(
        val spec: KeySpec,
        val rect: RectF,
        val face: RectF = rect,
        val touch: RectF = face,
        /** Drawn as a circle in every key style. */
        val round: Boolean = false,
    )

    private val haptics by lazy { TapHaptics(context) }

    private companion object {
        const val TAG = "FsKeyboard"
        const val NO_POINTER = -1
        /** How often a gliding finger asks for a new guess, and how much of the space bar's height is still a letter. */
        const val GUESS_EVERY_MS = 90L
        const val SPACE_BAR_EDGE = 0.25f

        /** Fraction of a full click. The slider's 60% mark. */
        const val DEFAULT_TAP_SCALE = 0.6f

        /** Icon size as a share of the key's short side, and the most an icon may take. */
        const val ICON_SCALE = 0.48f
        const val ICON_SCALE_MAX = 0.9f

        /** More than any keyboard has keys. */
        const val SHOWN_TAP_MS = 110L
        const val SCENE_IDS_PER_MODE = 100

        /** A theme's round keys would cut deep into the corners of an area this large. */
        const val MAX_WRITING_CORNER_DP = 18f

        /** Bare keys are only their letters, but where the page ends has to be seen. */
        const val BARE_WRITING_EDGE_ALPHA = 0x66
    }
}

/** Colors and shape of the writing area, taken from the keys around it. A null path is a plain rounded rectangle. */
internal class WritingLook(
    val fill: Int,
    val ink: Int,
    val hint: Int,
    val border: Int,
    val borderPx: Float,
    /** Color of [under]: the cap side, or the border under a key that only has a bottom edge. */
    val side: Int,
    val face: RectF,
    val facePath: Path?,
    val under: RectF?,
    val underPath: Path?,
    val line: RectF?,
    val linePath: Path?,
    val cornerPx: Float,
    val lineCornerPx: Float,
    val typeface: android.graphics.Typeface?,
    val width: Float,
    val height: Float,
)

/**
 * A key that a panel places itself. [cell] is what a row would give it, gap included. A finger
 * counts inside [hit]. A [round] key is a circle in every key style.
 */
internal data class PlacedKey(
    val spec: KeySpec,
    val cell: RectF,
    val hit: RectF = cell,
    val round: Boolean = false,
)

/** Half-open edges, matching a key rectangle. */
internal fun pointInKeyRect(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    x: Float,
    y: Float,
): Boolean {
    return left < right && top < bottom && x >= left && x < right && y >= top && y < bottom
}

/**
 * Inside the pressed rectangle the key stays down.
 * [sensed] applies only after the point has left that rectangle.
 */
internal fun heldLabel(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    label: String,
    x: Float,
    y: Float,
    sensed: String?,
): String? {
    if (pointInKeyRect(left, top, right, bottom, x, y)) return label
    return sensed
}
