package com.fskeyboard.ime.scene

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.fskeyboard.ime.keyboard.KeyIcon
import com.fskeyboard.ime.keyboard.KeyIcons
import com.fskeyboard.ime.ui.ThemeSpec

/**
 * A theme that draws the whole keyboard itself: what is behind the keys, the keys, the candidates,
 * and what moves when a key goes down. The keyboard keeps everything else, above all where the keys
 * are and what they type. See docs/scenes.md.
 */
internal interface KeyboardScene {
    /** Kept in the saved theme, so it never changes. */
    val id: String

    /** The name in the settings. */
    val title: Int

    /**
     * [current] with this scene on. Its colors are those of everything a scene does not draw: panels,
     * menus, the reading, and the whole keyboard in an app that does not have this scene.
     */
    fun apply(current: ThemeSpec): ThemeSpec

    fun painter(stage: SceneStage): ScenePainter

    /**
     * This scene in each of the colors it comes in, itself first. Empty when there is only the one.
     * Every look has an id of its own, and the settings show them all as one theme.
     */
    val looks: List<SceneLook> get() = emptyList()
}

/** [name] is what the settings call the color; the title of [scene] is that of the whole theme. */
internal class SceneLook(val name: Int, val scene: KeyboardScene)

/** What a scene can see of the keyboard. Every length is in dp, from the top left of the keyboard. */
internal interface SceneStage {
    val context: Context
    val night: Boolean
    val width: Float

    /** Down to the lower edge, with the space of the system bar. */
    val height: Float

    /** The candidate row, and so where the keys begin. 0 where there is no row above the keys. */
    val barHeight: Float

    /** Pixels in one dp of what is seen, for pictures a scene keeps. */
    val pixels: Float

    /** Milliseconds, for telling how long ago something was. It stands still while nothing moves. */
    val now: Long

    /** False when the phone is set to no animations. Nothing may travel then; a pressed key still answers. */
    val moving: Boolean

    /** The keys on screen, of whichever keyboard is open. */
    val keys: List<SceneKey>

    /** The candidate that the space key takes, or else the first. Null when there is none. */
    val leadChip: SceneChip?
}

internal enum class SceneKeyKind { LETTER, TONE, SPACE, ENTER, FUNCTION }

/** A key of the keyboard that is open. The same key stays the same object while the keyboard is open. */
internal class SceneKey(val id: Int) {
    var kind = SceneKeyKind.LETTER
    var x = 0f
    var y = 0f
    var w = 0f
    var h = 0f
    var row = 0

    /** What is on the key: an [icon], or [text] where there is none. Both are empty while the space key moves the caret. */
    var text = ""
    var icon: KeyIcon? = null

    /** Whether it looks pressed: a finger is on it, or it is switched on, like Shift. */
    var held = false

    /** 0 at rest, 1 fully down. It takes [ScenePainter.releaseMs] to come back up. */
    var press = 0f

    /** For the scene to note when something happened to this key, and what. */
    var markedAt = NEVER
    var mark = 0

    val cx: Float get() = x + w / 2f
    val cy: Float get() = y + h / 2f

    companion object {
        const val NEVER = -1_000_000_000L
    }
}

/** A candidate in the row. */
internal class SceneChip(val text: String, val index: Int) {
    /** The one that the space key takes. */
    var chosen = false
    var x = 0f
    var w = 0f
    var pressed = false
    val cx: Float get() = x + w / 2f
}

/**
 * Draws one keyboard. Everything is called on the main thread with the canvas already in dp of the
 * whole keyboard. One painter belongs to one side, day or night.
 */
internal abstract class ScenePainter(protected val stage: SceneStage) {
    /** How long a key takes to come back up. */
    open val releaseMs: Float get() = 300f

    /** True while a key may look different although no finger is on it. */
    open val keysMove: Boolean get() = false

    /** True while a candidate may look different although nothing was typed. */
    open val chipsMove: Boolean get() = false

    /** A finger came down on [key]. */
    open fun press(key: SceneKey) = Unit

    /** [chip] was chosen. */
    open fun pick(chip: SceneChip) = Unit

    /** There are other candidates than before. */
    open fun chipsChanged() = Unit

    /** Moves everything on by [seconds]. True while something still moves; the keyboard is not drawn again after false. */
    open fun step(seconds: Float): Boolean = false

    /** Behind everything, the candidate row included. */
    abstract fun drawBack(canvas: Canvas)

    abstract fun drawKey(canvas: Canvas, key: SceneKey)

    /** Above the keys and the candidates. */
    open fun drawOver(canvas: Canvas) = Unit

    /** The color of the small signs the keyboard adds to [key], like the arrows of the swipes. */
    abstract fun hintInk(key: SceneKey): Int

    /** Room on each side of a candidate's text, between two candidates, and the size of the text. */
    open val chipPad: Float get() = 10f
    open val chipGap: Float get() = 6f
    open val chipSize: Float get() = 20f

    abstract fun drawChip(canvas: Canvas, chip: SceneChip)

    /** The font for the whole of [text]. Null is the font of the system, for text the scene's own font does not have. */
    open fun typeface(text: String): Typeface? = null

    /** How many sounds the scene has, which one [key] makes, and the wave of each: 16 bits, mono, [com.fskeyboard.ime.ui.KeyEffects.SAMPLE_RATE]. */
    open val sounds: Int get() = 0
    open fun sound(key: SceneKey): Int = 0
    open fun wave(sound: Int): ShortArray = ShortArray(0)

    /** Lets go of pictures. Nothing is called after this. */
    open fun release() = Unit

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val bounds = android.graphics.Rect()

    /** What [key] says, in its middle or at [cx], [cy]. A long text is made smaller until it fits the key. */
    protected fun drawLabel(
        canvas: Canvas,
        key: SceneKey,
        ink: Int,
        size: Float = 21f,
        cx: Float = key.cx,
        cy: Float = key.cy,
        iconSize: Float = 20f,
    ) {
        val icon = key.icon
        if (icon != null) {
            box.set(cx - iconSize / 2f, cy - iconSize / 2f, cx + iconSize / 2f, cy + iconSize / 2f)
            KeyIcons.draw(canvas, icon, box, ink, iconPaint, scale = 1f)
            return
        }
        val text = key.text
        if (text.isEmpty()) return
        val paint = textPaint
        paint.typeface = typeface(text)
        paint.color = ink
        paint.textAlign = Paint.Align.CENTER
        // Landscape rows are lower than the letters are tall.
        val room = (key.h - 3f).coerceAtLeast(8f)
        if (key.kind == SceneKeyKind.TONE && text.length == 1) {
            // Tone marks sit at the edge of their em box, so the mark itself is put in the middle.
            paint.textSize = minOf(size * TONE_SCALE, room * 1.1f)
            paint.getTextBounds(text, 0, 1, bounds)
            canvas.drawText(text, cx, cy - (bounds.top + bounds.bottom) / 2f, paint)
            return
        }
        paint.textSize = minOf(
            when {
                text.length > 3 -> size * 0.62f
                text.length > 1 -> size * 0.74f
                else -> size
            },
            room,
        )
        val width = paint.measureText(text)
        val most = key.w - 6f
        if (width > most && most > 0f) paint.textSize *= most / width
        canvas.drawText(text, cx, cy + paint.textSize * MIDDLE, paint)
    }

    /** [text] with its middle at [cx] and its baseline at [baseline]. */
    protected fun drawText(canvas: Canvas, text: String, cx: Float, baseline: Float, size: Float, ink: Int) {
        val paint = textPaint
        paint.typeface = typeface(text)
        paint.color = ink
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size
        canvas.drawText(text, cx, baseline, paint)
    }

    fun chipWidth(text: String): Float {
        textPaint.typeface = typeface(text)
        textPaint.textSize = chipSize
        return textPaint.measureText(text)
    }

    private companion object {
        /** From the middle of a letter down to its baseline, in letter sizes. */
        const val MIDDLE = 0.36f
        const val TONE_SCALE = 1.5f
    }
}

/** Scenes from outside this project. A build that has them has an object of the name in [Scenes]. */
internal interface SceneShelf {
    val scenes: List<KeyboardScene>
}
