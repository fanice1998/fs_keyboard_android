package com.fskeyboard.ime.scene

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import com.fskeyboard.ime.R
import com.fskeyboard.ime.keyboard.KeyboardView
import com.fskeyboard.ime.settings.PreviewPanel
import com.fskeyboard.ime.settings.ThemePreview
import com.fskeyboard.ime.ui.BuiltinTheme
import com.fskeyboard.ime.ui.ColorSet
import com.fskeyboard.ime.ui.ColorSets
import com.fskeyboard.ime.ui.ThemeCode
import com.fskeyboard.ime.ui.ThemeCodeResult
import com.fskeyboard.ime.ui.ThemeGenerator
import com.fskeyboard.ime.ui.ThemeSpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

/** The project has no scene of its own, so a plain one stands in for them here. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SceneTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val paper = BuiltinTheme.PAPER.spec()

    /** Fills every key with [KEY], and moves for a second after a key. */
    private class PlainPainter(stage: SceneStage) : ScenePainter(stage) {
        val drawn = ArrayList<SceneKey>()
        val chips = ArrayList<String>()
        val pressed = ArrayList<String>()
        val picked = ArrayList<String>()
        var left = 0f
        var released = false
        override fun press(key: SceneKey) {
            pressed += key.text
            left = 1f
        }

        override fun pick(chip: SceneChip) {
            picked += chip.text
        }

        override fun step(seconds: Float): Boolean {
            left = maxOf(0f, left - seconds)
            return left > 0f
        }

        override fun drawBack(canvas: Canvas) = canvas.drawColor(BACK)
        override fun drawKey(canvas: Canvas, key: SceneKey) {
            drawn += key
            canvas.save()
            canvas.clipRect(key.x, key.y, key.x + key.w, key.y + key.h)
            canvas.drawColor(KEY)
            canvas.restore()
            drawLabel(canvas, key, BACK)
        }

        override fun hintInk(key: SceneKey) = BACK
        override fun drawChip(canvas: Canvas, chip: SceneChip) {
            chips += chip.text
        }

        override fun release() {
            released = true
        }
    }

    private val painters = ArrayList<PlainPainter>()
    private val plain = object : KeyboardScene {
        override val id = "plain"
        override val title = R.string.theme_home_scenes
        override fun apply(current: ThemeSpec) = sceneSpec(
            current, id,
            light = SceneColors(0xFFEEF3F8.toInt(), WHITE, 0xFFDDE6EE.toInt(), 0xFF10243B.toInt(), 0xFF45607A.toInt(), 0xFFA5243A.toInt(), 0xFFF0B9C0.toInt()),
            dark = SceneColors(0xFF121B45.toInt(), 0xFF1F2B60.toInt(), 0xFF182253.toInt(), WHITE, 0xFFB3C0EE.toInt(), 0xFFFF8BA1.toInt(), 0xFF5D2C50.toInt()),
            cornerDp = 9,
        )

        override fun painter(stage: SceneStage) = PlainPainter(stage).also { painters += it }
    }

    @Before
    fun setUp() {
        Scenes.forTests = listOf(plain)
    }

    @After
    fun tearDown() {
        Scenes.forTests = null
    }

    private fun lay(preview: ThemePreview) {
        preview.measure(
            View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        preview.layout(0, 0, 720, preview.measuredHeight)
    }

    private fun preview(spec: ThemeSpec, panel: PreviewPanel = PreviewPanel.ZHUYIN): ThemePreview = ThemePreview(activity).apply {
        setActive(false)
        virtualWidthPx = 720
        bind(spec, false, false, panel, false, activity.filesDir)
        lay(this)
    }

    private fun picture(view: View): Bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }

    private fun board(view: View): KeyboardView? = when (view) {
        is KeyboardView -> view.takeIf { it.visibility == View.VISIBLE }
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { board(view.getChildAt(it)) }
        else -> null
    }

    @Test
    fun aThemeKeepsItsScene() {
        val worn = plain.apply(paper)
        assertEquals("plain", worn.scene)
        assertEquals(worn, ThemeSpec.decode(worn.encode()))
        assertEquals(worn, (ThemeCode.decode(ThemeCode.encode(worn)) as ThemeCodeResult.Ok).spec)
        assertEquals("on again changes nothing", worn, plain.apply(worn))
        assertTrue(ThemeGenerator.passes(worn))
    }

    @Test
    fun anOrdinaryThemeIsStoredAsBefore() {
        assertFalse(paper.encode().contains("scene"))
        assertNull(ThemeSpec.decode(paper.encode() + "\nscene=../else")?.scene)
    }

    @Test
    fun aSetOfColorsTakesTheSceneOff() {
        for (set in ColorSet.values()) assertNull(ColorSets.apply(plain.apply(paper), set).scene)
    }

    @Test
    fun withoutTheSceneItsColorsStay() {
        val worn = plain.apply(paper)
        Scenes.forTests = emptyList()
        val shown = picture(preview(worn))
        assertTrue(painters.isEmpty())
        assertEquals(worn.light.background, shown.getPixel(1, shown.height - 1))
    }

    @Test
    fun theSceneDrawsEveryKeyboard() {
        for (panel in PreviewPanel.values().toList() - PreviewPanel.CANDIDATES) {
            painters.clear()
            val view = preview(plain.apply(paper), panel)
            val shown = picture(view)
            val painter = painters.single()
            val keys = checkNotNull(board(view)) { "$panel" }.sceneKeys
            assertTrue("$panel", keys.isNotEmpty())
            assertEquals("$panel", keys.toSet(), painter.drawn.toSet())
            for (key in keys) {
                // Beside what is on the key, and off the corner where small signs are.
                val x = ((key.x + 1.5f) * 2).toInt()
                val y = ((key.y + key.h - 1.5f) * 2).toInt()
                assertEquals("$panel ${key.text}", KEY, shown.getPixel(x, y))
            }
            assertTrue("$panel", painter.chips.isNotEmpty())
        }
    }

    /** A scene may draw a round key, and there the corners are not part of the key any more. */
    @Test
    fun theCommaAndThePeriodStayInTheMiddleOfTheirKey() {
        val view = preview(plain.apply(paper), PreviewPanel.ENGLISH)
        val shown = picture(view)
        val keys = checkNotNull(board(view)).sceneKeys
        val key = keys.single { it.kind != SceneKeyKind.SPACE && it.text.isEmpty() && it.icon == null }
        val marks = ArrayList<Pair<Float, Float>>()
        for (y in (key.y * 2).toInt() + 1 until ((key.y + key.h) * 2).toInt() - 1) for (x in (key.x * 2).toInt() + 1 until ((key.x + key.w) * 2).toInt() - 1) {
            if (shown.getPixel(x, y) != KEY) marks += (x / 2f - key.cx) / (key.w / 2) to (y / 2f - key.cy) / (key.h / 2)
        }
        assertTrue("both signs", marks.any { it.first < -.3f && it.second < 0 } && marks.any { it.first > .3f && it.second > 0 })
        assertTrue("inside the oval", marks.all { (x, y) -> x * x + y * y < 1f })
    }

    @Test
    fun aKeyGoesDownAndEverythingComesToRest() {
        val view = preview(plain.apply(paper))
        picture(view)
        val board = checkNotNull(board(view))
        val host = checkNotNull(SceneHost.of(board))
        val key = board.sceneKeys.first { it.text == "ㄅ" }
        val x = (key.cx - host.leftOf(board) / 2f) * 2
        val y = (key.cy - host.topOf(board) / 2f) * 2
        fun touch(action: Int) {
            val at = SystemClock.uptimeMillis()
            val event = MotionEvent.obtain(at, at, action, x, y, 0)
            board.onTouchEvent(event)
            event.recycle()
        }
        touch(MotionEvent.ACTION_DOWN)
        assertEquals(listOf("ㄅ"), painters.single().pressed)
        picture(view)
        assertTrue(host.step(0.05f))
        assertEquals(0.7f, key.press, 0.01f)
        assertTrue(host.step(0.05f))
        assertEquals(1f, key.press, 0f)
        touch(MotionEvent.ACTION_UP)
        picture(view)
        var frames = 0
        while (host.step(0.03f)) assertTrue("never rests", ++frames < 100)
        assertEquals(0f, key.press, 0f)
        assertTrue("the same key is the same object", key === board.sceneKeys.first { it.text == "ㄅ" })
    }

    /** The keyboard is often hidden right after the key that sends, in the middle of what that key set off. */
    @Test
    fun whatMovedWhenTheKeyboardWasHiddenEndsWhenItIsShownAgain() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val view = preview(plain.apply(paper))
        activity.setContentView(view)
        picture(view)
        fun frames(count: Int) = repeat(count) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }
        frames(120)
        val board = checkNotNull(board(view))
        checkNotNull(SceneHost.of(board)).press(board.sceneKeys.first())
        val painter = painters.last()
        frames(6)
        val window = activity.window.decorView
        window.visibility = View.GONE
        frames(120)
        assertEquals("no frames while hidden", View.GONE, board.windowVisibility)
        assertTrue("stopped in the middle", painter.left > 0f)
        window.visibility = View.VISIBLE
        frames(120)
        assertEquals("at rest", 0f, painter.left, 0f)
    }

    @Test
    fun anotherThemeLetsTheSceneGo() {
        val view = preview(plain.apply(paper))
        picture(view)
        view.bind(paper, false, false, PreviewPanel.ZHUYIN, false, activity.filesDir)
        lay(view)
        assertTrue(painters.single().released)
        assertTrue(picture(view).sameAs(picture(preview(paper))))
    }

    private companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        const val BACK = 0xFF203040.toInt()
        const val KEY = 0xFFFFCC00.toInt()
    }

    @Test
    fun theKeyUnderAGlidingFingerIsHeld() {
        val view = preview(plain.apply(paper))
        activity.setContentView(view)
        lay(view)
        val board = board(view)!!
        board.glideAllowed = { true }
        val from = board.currentZhuyinAreas.first { it.label == "ㄊ" }
        val to = board.currentZhuyinAreas.first { it.label == "ㄧ" }
        val now = SystemClock.uptimeMillis()
        fun touch(action: Int, x: Float, y: Float) = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, x, y, 0).let {
            board.dispatchTouchEvent(it)
            it.recycle()
        }
        fun held() = painters.last().run {
            drawn.clear()
            picture(view)
            drawn.filter { it.held }.map { it.text }
        }
        touch(MotionEvent.ACTION_DOWN, from.centerX, from.centerY)
        for (step in 1..12) {
            SystemClock.sleep(8)
            touch(
                MotionEvent.ACTION_MOVE,
                from.centerX + (to.centerX - from.centerX) * step / 12,
                from.centerY + (to.centerY - from.centerY) * step / 12,
            )
        }
        assertEquals(listOf("ㄧ"), held())
        touch(MotionEvent.ACTION_UP, to.centerX, to.centerY)
        assertEquals(emptyList<String>(), held())
    }
}
