package com.fskeyboard.ime.keyboard

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.fskeyboard.ime.glide.GlideStroke
import com.fskeyboard.ime.ui.BuiltinTheme
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What a finger that goes on from a letter key does, and what stays as it was. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
class GlideTouchTest {
    private val keys = ArrayList<KeyAction>()
    private val strokes = ArrayList<Pair<GlideStroke, Boolean>>()
    private var dropped = 0
    private var allowed = true
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val view = KeyboardView(activity).apply {
        vibrationEnabled = false
        keyPreviewEnabled = false
        glideAllowed = { allowed }
        onGlide = { stroke, ended -> strokes += stroke to ended }
        onGlideDropped = { dropped++ }
        onKey = { keys += it }
    }

    init {
        activity.setContentView(view)
        lay()
    }

    private fun lay() {
        view.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    private val ended get() = strokes.filter { it.second }.map { it.first }

    private fun touch(action: Int, at: Pair<Float, Float>) {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, at.first, at.second, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun key(label: Char) = view.currentZhuyinAreas.first { it.label == label.toString() }.let { it.centerX to it.centerY }

    private var at = 0f to 0f

    private fun down(to: Pair<Float, Float>) {
        at = to
        touch(MotionEvent.ACTION_DOWN, to)
    }

    private fun goTo(to: Pair<Float, Float>) {
        val from = at
        for (step in 1..12) {
            pass(8)
            at = from.first + (to.first - from.first) * step / 12 to from.second + (to.second - from.second) * step / 12
            touch(MotionEvent.ACTION_MOVE, at)
        }
    }

    private fun up() {
        touch(MotionEvent.ACTION_UP, at)
        pass(300)
    }

    /** Every place that types a letter or a space, by what it types. */
    private fun latinKeys(): Map<KeyAction, Pair<Float, Float>> {
        view.setMode(KeyboardMode.LATIN)
        lay()
        allowed = false
        val places = HashMap<KeyAction, MutableList<Pair<Float, Float>>>()
        for (y in 10 until view.height step 24) for (x in 10 until view.width step 24) {
            keys.clear()
            down(x.toFloat() to y.toFloat())
            touch(MotionEvent.ACTION_UP, at)
            // The shift key is one of them.
            view.clearShiftLock()
            val typed = keys.singleOrNull() ?: continue
            if (typed is KeyAction.Character || typed == KeyAction.Space) places.getOrPut(typed) { ArrayList() } += at
        }
        keys.clear()
        allowed = true
        return places.mapValues { (_, all) -> all.map { it.first }.average().toFloat() to all.map { it.second }.average().toFloat() }
    }

    @Test
    fun aFingerOverSeveralKeysIsOneGlideAndNoKey() {
        down(key('ㄊ'))
        goTo(key('ㄧ'))
        goTo(key('ㄢ'))
        up()
        assertEquals(emptyList<KeyAction>(), keys)
        val stroke = ended.single()
        assertTrue("guesses on the way", strokes.size > 1)
        assertEquals(strokes.last().first, stroke)
        val start = stroke.keys.getValue('ㄊ')
        assertEquals(start.x, stroke.path.first.x, 0.05f)
        assertEquals(stroke.keys.getValue('ㄢ').y, stroke.path.last.y, 0.05f)
        assertEquals(0, dropped)
        assertFalse('ˊ' in stroke.keys)
    }

    /** The plain theme once had no color for the line, so it was not there by day. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theLineHasTheAccentOfThePlainTheme() {
        for (night in listOf(false, true)) {
            view.applyAppearance(BuiltinTheme.PAPER.spec().resolved(night, null), night)
            val (without, with) = listOf(false, true).map { shown ->
                view.glideTrailShown = shown
                down(key('ㄊ'))
                goTo(key('ㄤ'))
                val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(picture))
                up()
                picture
            }
            var blue = 0
            for (y in 0 until with.height step 2) for (x in 0 until with.width step 2) {
                val color = with.getPixel(x, y)
                if (color != without.getPixel(x, y) && Color.blue(color) > Color.red(color) + 20) blue++
            }
            assertTrue("$blue points at night=$night", blue > 300)
        }
    }

    @Test
    fun aRestIsMarkedInTheStroke() {
        down(key('ㄒ'))
        goTo(key('ㄧ'))
        pass(200)
        goTo(key('ㄢ'))
        up()
        assertEquals(1, ended.single().path.pauses.size)
    }

    @Test
    fun aSlipOfTheFingerIsStillATap() {
        val (x, y) = key('ㄊ')
        down(x to y)
        goTo(x + 20 to y + 4)
        up()
        assertEquals("ㄊ", (keys.single() as KeyAction.Bopomofo).label)
        assertTrue(strokes.isEmpty())
    }

    @Test
    fun withoutGlidingLeavingAKeyLetsItGo() {
        allowed = false
        down(key('ㄊ'))
        goTo(key('ㄧ'))
        goTo(key('ㄢ'))
        up()
        assertTrue(keys.isEmpty())
        assertTrue(strokes.isEmpty())
    }

    @Test
    fun aToneKeyDrawsNothing() {
        down(key('ˋ'))
        goTo(key('ㄧ'))
        up()
        assertTrue(strokes.isEmpty())
    }

    @Test
    fun aSecondFingerEndsTheGlideBeforeItsOwnKey() {
        val order = ArrayList<String>()
        view.onGlide = { _, ended -> if (ended) order += "glide" }
        view.onKey = { order += "key" }
        down(key('ㄊ'))
        goTo(key('ㄧ'))
        goTo(key('ㄢ'))
        val other = key('ˊ')
        val now = SystemClock.uptimeMillis()
        val pointers = Array(2) { index -> MotionEvent.PointerProperties().apply { id = index } }
        val coords = arrayOf(at, other).map { place -> MotionEvent.PointerCoords().apply { x = place.first; y = place.second } }.toTypedArray()
        fun two(action: Int, index: Int) = MotionEvent.obtain(
            now, now, action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, pointers, coords, 0, 0, 1f, 1f, 0, 0, 0, 0,
        ).also { view.dispatchTouchEvent(it) }.recycle()
        two(MotionEvent.ACTION_POINTER_DOWN, 1)
        two(MotionEvent.ACTION_POINTER_UP, 0)
        two(MotionEvent.ACTION_UP, 0)
        pass(300)
        assertEquals("glide", order.first())
        assertEquals(1, order.count { it == "glide" })
    }

    @Test
    fun aCancelledTouchDropsTheGlide() {
        down(key('ㄊ'))
        goTo(key('ㄢ'))
        touch(MotionEvent.ACTION_CANCEL, at)
        pass(300)
        assertEquals(1, dropped)
        assertTrue(ended.isEmpty())
    }

    @Test
    fun englishWordsAreCutAtTheSpaceBar() {
        val latin = latinKeys()
        fun letter(c: Char) = latin.getValue(KeyAction.Character(c))
        down(letter('s'))
        goTo(letter('e'))
        goTo(latin.getValue(KeyAction.Space))
        assertEquals("the first word is done on the way", 1, ended.size)
        goTo(letter('y'))
        goTo(letter('o'))
        goTo(letter('u'))
        up()
        assertEquals(2, ended.size)
        assertTrue(ended[0].toSpace && !ended[0].fromSpace)
        assertTrue(ended[1].fromSpace && !ended[1].toSpace)
        assertTrue(keys.isEmpty())
        // The space bar itself moves the cursor, as before.
        strokes.clear()
        down(latin.getValue(KeyAction.Space))
        goTo(letter('b'))
        up()
        assertTrue(strokes.isEmpty())
    }

    @Test
    fun shiftIsForOneWord() {
        val latin = latinKeys()
        fun letter(c: Char) = latin.getValue(KeyAction.Character(c))
        view.performShift()
        down(letter('s'))
        goTo(letter('e'))
        up()
        down(letter('s'))
        goTo(letter('e'))
        up()
        assertEquals(listOf(ShiftMode.ONCE, ShiftMode.OFF), ended.map { it.shift })
    }

    /** Presses the shift key, which reports nothing. */
    private fun KeyboardView.performShift() {
        val method = KeyboardView::class.java.getDeclaredMethod("dispatch", KeyAction::class.java, Boolean::class.javaPrimitiveType)
        method.isAccessible = true
        method.invoke(this, KeyAction.Shift, false)
    }
}
