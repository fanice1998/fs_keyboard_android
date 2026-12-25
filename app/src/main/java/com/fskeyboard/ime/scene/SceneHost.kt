package com.fskeyboard.ime.scene

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import com.fskeyboard.ime.ui.ThemeFrameLayout

/** A view with keys that a scene draws. */
internal interface SceneBoard {
    val sceneKeys: List<SceneKey>
}

/** The row of candidates that a scene draws. */
internal interface SceneRow {
    val sceneChips: List<SceneChip>
    fun sceneChanged()
}

/**
 * Runs the scene of one keyboard: it keeps the painter, gives it the measures of the keyboard, and
 * moves time on for as long as something moves. After that no frame is drawn until the next key.
 */
internal class SceneHost(private val root: ViewGroup) : SceneStage {
    private var scene: KeyboardScene? = null

    var painter: ScenePainter? = null
        private set

    /** The view with the keys and panels. What is above it is the candidate row. */
    var keysView: View? = null

    /** How much smaller than life the keyboard is drawn, on a preview. */
    var previewScale = 1f

    private var sounds: SceneSounds? = null
    private val boards = ArrayList<View>()
    private var row: View? = null
    private var ticking = false
    private var last = 0L

    override val context: Context get() = root.context
    override var night = false
        private set
    private val density: Float get() = root.resources.displayMetrics.density
    override val width: Float get() = root.width / density
    override val height: Float get() = root.height / density
    override val barHeight: Float get() = (keysView?.let { topIn(root, it) } ?: 0) / density
    override val pixels: Float get() = density * previewScale
    override var now = SystemClock.uptimeMillis()
        private set
    override val moving: Boolean get() = ValueAnimator.areAnimatorsEnabled()
    override val keys: List<SceneKey>
        get() = boards.filter { shows(it) }.flatMap { (it as SceneBoard).sceneKeys }
    override val leadChip: SceneChip?
        get() = row?.takeIf { shows(it) }?.let { (it as SceneRow).sceneChips }?.let { chips -> chips.firstOrNull { it.chosen } ?: chips.firstOrNull() }

    /** Puts [next] on the keyboard, or takes the scene off with null. */
    fun use(next: KeyboardScene?, night: Boolean) {
        if (scene === next && this.night == night) return
        letGo()
        scene = next
        this.night = night
        painter = next?.painter(this)
        for (board in boards) board.invalidate()
        (row as? SceneRow)?.sceneChanged()
        root.invalidate()
        if (painter != null) wake()
    }

    fun release() {
        root.removeCallbacks(tick)
        ticking = false
        letGo()
        scene = null
    }

    private fun letGo() {
        sounds?.release()
        sounds = null
        painter?.release()
        painter = null
    }

    /** Plays the scene's own sound of [key], in place of the theme's. False when it has none. */
    fun playSound(key: SceneKey?, volumePercent: Int, force: Boolean = false): Boolean {
        val p = painter ?: return false
        if (p.sounds == 0) return false
        val player = sounds ?: SceneSounds(context.applicationContext ?: context, p).also { sounds = it }
        player.play(if (key == null) 0 else p.sound(key), volumePercent, force)
        return true
    }

    fun addBoard(view: View) {
        if (view !in boards) boards += view
    }

    fun removeBoard(view: View) {
        boards -= view
    }

    fun setRow(view: View) {
        row = view
    }

    fun press(key: SceneKey) {
        val p = painter ?: return
        advanceClock()
        p.press(key)
        wake()
    }

    fun pick(chip: SceneChip) {
        val p = painter ?: return
        advanceClock()
        p.pick(chip)
        wake()
    }

    fun chipsChanged() {
        val p = painter ?: return
        advanceClock()
        p.chipsChanged()
        wake()
    }

    /** Starts the clock again if it had stopped. */
    fun wake() {
        if (ticking || painter == null) return
        ticking = true
        last = SystemClock.uptimeMillis()
        root.postOnAnimation(tick)
    }

    /** What happens now is not longer ago than the last frame, however long the keyboard stood still. */
    private fun advanceClock() {
        if (!ticking) now = SystemClock.uptimeMillis()
    }

    private val tick = Runnable {
        ticking = false
        val time = SystemClock.uptimeMillis()
        val seconds = ((time - last).coerceIn(1L, LONGEST_STEP_MS)) / 1000f
        last = time
        now = time
        if (painter != null && root.isAttachedToWindow && root.windowVisibility == View.VISIBLE && step(seconds)) {
            ticking = true
            again()
        }
    }

    private fun again() {
        root.postOnAnimation(tick)
    }

    /** One step of [seconds]. True while something moves. */
    fun step(seconds: Float): Boolean {
        val p = painter ?: return false
        var busy = p.step(seconds)
        for (board in boards) {
            var changed = p.keysMove
            for (key in (board as SceneBoard).sceneKeys) {
                val before = key.press
                key.press = when {
                    !moving -> if (key.held) 1f else 0f
                    key.held -> minOf(1f, before + seconds * PRESS_PER_SECOND)
                    else -> maxOf(0f, before - seconds * 1000f / p.releaseMs)
                }
                if (key.press != before) changed = true
                if (key.press != 0f && key.press != 1f) busy = true
            }
            if (changed) board.invalidate()
        }
        if (p.chipsMove) row?.invalidate()
        root.invalidate()
        return busy
    }

    /** What one frame does, for tests, where nothing is on a screen. */
    fun tickForTests(seconds: Float): Boolean {
        now = SystemClock.uptimeMillis()
        return step(seconds)
    }

    fun drawBack(canvas: Canvas) = inDp(canvas) { painter?.drawBack(canvas) }

    fun drawOver(canvas: Canvas) = inDp(canvas) { painter?.drawOver(canvas) }

    private inline fun inDp(canvas: Canvas, draw: () -> Unit) {
        if (painter == null || root.width == 0 || root.height == 0) return
        val saved = canvas.save()
        canvas.scale(density, density)
        draw()
        canvas.restoreToCount(saved)
    }

    /** Runs [draw] with the canvas of [view] in dp of the whole keyboard. */
    inline fun inStage(canvas: Canvas, view: View, draw: () -> Unit) {
        val saved = canvas.save()
        canvas.translate(-leftOf(view).toFloat(), -topOf(view).toFloat())
        val scale = view.resources.displayMetrics.density
        canvas.scale(scale, scale)
        draw()
        canvas.restoreToCount(saved)
    }

    /** Where [view] is on the keyboard, in pixels. */
    fun leftOf(view: View): Int = leftIn(root, view)

    fun topOf(view: View): Int = topIn(root, view)

    private fun shows(view: View): Boolean {
        var v: View = view
        while (true) {
            if (v.visibility != View.VISIBLE) return false
            if (v === root) return true
            v = v.parent as? View ?: return false
        }
    }

    companion object {
        private const val LONGEST_STEP_MS = 34L

        /** A key is fully down after about 70 ms. */
        private const val PRESS_PER_SECOND = 14f

        /** The host of the keyboard that [view] is on, or null outside a keyboard. */
        fun of(view: View): SceneHost? {
            var parent = view.parent
            while (parent != null) {
                if (parent is ThemeFrameLayout) return parent.scene
                parent = parent.parent
            }
            return null
        }

        private fun leftIn(root: View, view: View): Int {
            var x = 0
            var v = view
            while (v !== root) {
                val parent = v.parent as? View ?: break
                x += v.left - parent.scrollX
                v = parent
            }
            return x
        }

        private fun topIn(root: View, view: View): Int {
            var y = 0
            var v = view
            while (v !== root) {
                val parent = v.parent as? View ?: break
                y += v.top - parent.scrollY
                v = parent
            }
            return y
        }
    }
}
