package com.fskeyboard.ime.pet

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.fskeyboard.ime.keyboard.KeyIcon
import com.fskeyboard.ime.keyboard.KeyIcons
import kotlin.math.ceil
import kotlin.math.floor

/**
 * The space key as the home of a pet. It lies over the keys and takes no touch, so the key under it
 * works as ever. Only this small view is drawn again while the pet moves, and never the keyboard.
 * The pictures are made on another thread. The pet falls asleep soon after the last key, and from
 * then on nothing is drawn at all.
 */
internal class PetView(context: Context) : View(context), SpaceGuest {
    private var pet: KeyboardPet? = null
    private var picture: PetPicture? = null
    private var motion: PetMotion? = null
    private var count = 0
    private var coat = 0
    private var night = false

    /** Where the pet does not look at the fingers: what they do in a password is nobody's business. */
    var blind = false

    private val density = resources.displayMetrics.density
    private val main = Handler(Looper.getMainLooper())
    private var hasKey = false
    private var keysShown = true
    private var held = false

    /** The key on the keyboard, and the same key and its outline on this view. All in pixels. */
    private val key = RectF()
    private val face = RectF()
    private val outline = Path()

    /** Raised whenever the pictures under way are no longer what is wanted. */
    private var round = 0
    private var shown: Bitmap? = null

    /** Whether [shown] was on the screen yet. One that was may still be read by the thread that puts it there. */
    private var seen = false
    private val leaving = ArrayDeque<Bitmap>()
    private var spare: Bitmap? = null
    private var drawing = false
    private var again = false
    private var running = false
    private var last = 0L

    private val picturePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sign = RectF()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        showOrHide()
    }

    /** Puts [next] on the space key as it is after [count] characters, or takes the pet off with null. */
    fun show(next: KeyboardPet?, count: Int, coat: Int, night: Boolean) {
        val stage = PetGrowth.stageOf(count)
        if (next !== pet) {
            forget()
            pet = next
            picture = next?.let { PetPicture(it) }
            motion = next?.let { PetMotion(it) }
            motion?.startAt(stage)
        } else if (this.count == count && this.coat == coat && this.night == night) {
            return
        } else if (motion?.stage != stage) {
            motion?.startAt(stage)
        }
        this.count = count
        this.coat = coat
        this.night = night
        showOrHide()
        invalidate()
        draw()
    }

    /** It ate, and [count] characters were typed for it by now. */
    fun eat(count: Int) {
        val motion = motion ?: return
        this.count = count
        motion.moves = ValueAnimator.areAnimatorsEnabled()
        motion.bite(SystemClock.uptimeMillis(), PetGrowth.stageOf(count))
        run()
    }

    /** Wakes it up for a moment. */
    fun greet() {
        motion?.hop(SystemClock.uptimeMillis())
        run()
    }

    /** Where its mouth is on this view, in pixels. Null while it cannot be seen. */
    fun mouth(): PointF? {
        val pet = pet ?: return null
        val shot = shotNow() ?: return null
        if (visibility != VISIBLE || !isShown) return null
        val scale = face.height() / KeyboardPet.KEY_HEIGHT
        val x = shot.x + pet.halfWidths[shot.stage] * 0.6f * shot.facing
        return PointF(face.left + x * scale, face.top + (shot.y - pet.heights[shot.stage] * 0.5f) * scale)
    }

    override fun onSpaceKey(face: RectF?, radius: Float, shape: Path?) {
        val fits = face != null && face.width() >= LEAST_WIDTH_DP * density && face.height() >= LEAST_HEIGHT_DP * density
        if (!fits || face == null) {
            hasKey = false
            showOrHide()
            return
        }
        val side = ceil(SIDE_DP * density)
        val above = ceil(ABOVE_DP * density)
        val left = floor(face.left - side)
        val top = floor(face.top - above)
        hasKey = true
        key.set(face)
        this.face.set(face)
        this.face.offset(-left, -top)
        outline.rewind()
        if (shape != null) shape.offset(-left, -top, outline) else outline.addRoundRect(this.face, radius, radius, Path.Direction.CW)
        super.layout(left.toInt(), top.toInt(), ceil(face.right + side).toInt(), ceil(face.bottom + BELOW_DP * density).toInt())
        showOrHide()
        invalidate()
        draw()
    }

    /** It is on the space key, wherever its parent would put it. */
    override fun layout(l: Int, t: Int, r: Int, b: Int) = super.layout(left, top, right, bottom)

    override fun onSpaceHeld(held: Boolean) {
        if (this.held == held) return
        this.held = held
        if (held && !blind) motion?.hop(SystemClock.uptimeMillis())
        invalidate()
    }

    override fun onFinger(x: Float, onSpace: Boolean) {
        val motion = motion ?: return
        if (blind || visibility != VISIBLE) return
        motion.stir(SystemClock.uptimeMillis())
        motion.lookTo(x)
        run()
    }

    override fun onKeysShown(shown: Boolean) {
        keysShown = shown
        showOrHide()
    }

    private fun showOrHide() {
        val next = if (pet != null && hasKey && keysShown) VISIBLE else INVISIBLE
        if (visibility != next) visibility = next
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean = false
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean = false

    // ---- Time ----

    private fun run() {
        if (running || !isAttachedToWindow || motion == null || visibility != VISIBLE) return
        running = true
        last = SystemClock.uptimeMillis()
        postOnAnimation(tick)
    }

    private val tick = Runnable {
        running = motion != null && isAttachedToWindow && windowVisibility == VISIBLE && visibility == VISIBLE && step()
        if (running) goOn()
    }

    private fun goOn() {
        postOnAnimationDelayed(tick, FRAME_MS)
    }

    /** One step to now, and its picture. True while there is more to come. */
    fun step(): Boolean {
        val motion = motion ?: return false
        val now = SystemClock.uptimeMillis()
        motion.moves = ValueAnimator.areAnimatorsEnabled()
        val busy = motion.step(now, (now - last).coerceIn(1L, LONGEST_STEP_MS) / 1000f, keyWidth())
        last = now
        draw()
        return busy
    }

    private fun keyWidth(): Float = face.width() / face.height() * KeyboardPet.KEY_HEIGHT

    private fun shotNow(): PetMotion.Shot? = motion?.takeIf { hasKey }?.shot(SystemClock.uptimeMillis(), keyWidth(), night, coat)

    // ---- Pictures ----

    /** Has the picture of this moment made. While one is being made, the next one waits for it. */
    private fun draw() {
        val picture = picture ?: return
        if (!hasKey || width <= 0 || height <= 0) return
        if (drawing) {
            again = true
            return
        }
        val shot = shotNow() ?: return
        val into = spare?.takeIf { it.width == width && it.height == height }
            ?: try {
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            } catch (e: OutOfMemoryError) {
                return
            }
        spare = null
        drawing = true
        val mine = round
        val scale = face.height() / KeyboardPet.KEY_HEIGHT
        val left = face.left
        val top = face.top
        val wide = keyWidth()
        val progress = PetGrowth.progress(count)
        val clip = Path(outline)
        clip.transform(Matrix().apply { setTranslate(-left, -top); postScale(1f / scale, 1f / scale) })
        PetPicture.thread.execute {
            val fine = try {
                into.eraseColor(0)
                val canvas = Canvas(into)
                canvas.translate(left, top)
                canvas.scale(scale, scale)
                picture.drawKey(canvas, clip, wide, shot, progress, scale)
                true
            } catch (e: RuntimeException) {
                // Nobody should lose the keyboard over a pet.
                false
            } catch (e: OutOfMemoryError) {
                false
            }
            if (Looper.myLooper() == Looper.getMainLooper()) finish(into, mine, fine) else main.post { finish(into, mine, fine) }
        }
    }

    private fun finish(made: Bitmap, from: Int, fine: Boolean) {
        drawing = false
        if (from == round && fine) {
            shown?.let { if (seen) leaving.addLast(it) else spare = it }
            shown = made
            seen = false
            invalidate()
        }
        if (again) {
            again = false
            draw()
        }
    }

    /** Lets go of the pet that was here. Its last picture may still be under way. */
    private fun forget() {
        round++
        val old = picture
        picture = null
        motion = null
        shown = null
        spare = null
        leaving.clear()
        if (old != null) PetPicture.thread.execute { old.release() }
    }

    override fun onDraw(canvas: Canvas) {
        val made = shown ?: return
        if (made.width != width || made.height != height) return
        if (!seen) {
            seen = true
            // The one before was replaced only just now. Those before it are free to be drawn on again.
            while (leaving.size > 1) spare = leaving.removeFirst()
        }
        canvas.drawBitmap(made, 0f, 0f, picturePaint)
        if (held) {
            paint.color = if (night) 0x38FFFFFF else 0x2E000000
            canvas.drawPath(outline, paint)
        }
        val scale = face.height() / KeyboardPet.KEY_HEIGHT
        val size = SIGN * scale
        val right = face.right - SIGN_EDGE * scale
        sign.set(right - size, face.centerY() - size / 2f, right, face.centerY() + size / 2f)
        paint.color = if (night) 0xB80E122A.toInt() else 0xCCFFFFFF.toInt()
        canvas.drawRoundRect(sign, size * 0.35f, size * 0.35f, paint)
        KeyIcons.draw(canvas, KeyIcon.SPACE, sign, if (night) 0xFFFFFFFF.toInt() else 0xFF172033.toInt(), iconPaint, scale = 0.74f)
    }

    /** It looks up when the keyboard opens. */
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) return
        motion?.stir(SystemClock.uptimeMillis(), LOOK_UP_MS)
        run()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        running = false
        super.onDetachedFromWindow()
    }

    fun release() {
        forget()
        pet = null
        showOrHide()
    }

    private companion object {
        /** About thirty pictures a second. */
        const val FRAME_MS = 24L
        const val LONGEST_STEP_MS = 100L
        const val LOOK_UP_MS = 2_500L

        /** On a smaller space key there is no room for a pet, and the key stays as it is. */
        const val LEAST_WIDTH_DP = 96f
        const val LEAST_HEIGHT_DP = 22f

        /** What the pet may reach over the key: ears, sparks and a hop. */
        const val SIDE_DP = 8f
        const val ABOVE_DP = 20f
        const val BELOW_DP = 4f

        /** The sign for space: its size, and how far from the right end of the key. */
        const val SIGN = 23f
        const val SIGN_EDGE = 4f
    }
}
