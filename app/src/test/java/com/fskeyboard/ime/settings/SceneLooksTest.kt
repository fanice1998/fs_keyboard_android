package com.fskeyboard.ime.settings

import android.app.Activity
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.scene.KeyboardScene
import com.fskeyboard.ime.scene.SceneChip
import com.fskeyboard.ime.scene.SceneColors
import com.fskeyboard.ime.scene.SceneKey
import com.fskeyboard.ime.scene.SceneLook
import com.fskeyboard.ime.scene.ScenePainter
import com.fskeyboard.ime.scene.SceneStage
import com.fskeyboard.ime.scene.Scenes
import com.fskeyboard.ime.scene.sceneSpec
import com.fskeyboard.ime.ui.ThemeSpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.Duration

/** A scene that comes in several colors is one theme in the settings, with its colors under it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
class SceneLooksTest {
    private class Plain(override val id: String, private val key: Int, override val looks: List<SceneLook> = emptyList()) : KeyboardScene {
        override val title = R.string.theme_home_scenes
        override fun apply(current: ThemeSpec): ThemeSpec {
            val colors = SceneColors(key, key, key, 0xFF10243B.toInt(), 0xFF45607A.toInt(), 0xFFA5243A.toInt(), key)
            return sceneSpec(current, id, colors, colors, cornerDp = 9)
        }

        override fun painter(stage: SceneStage) = object : ScenePainter(stage) {
            override fun drawBack(canvas: Canvas) = canvas.drawColor(key)
            override fun drawKey(canvas: Canvas, key: SceneKey) = Unit
            override fun hintInk(key: SceneKey) = 0
            override fun drawChip(canvas: Canvas, chip: SceneChip) = Unit
        }
    }

    private val green = Plain("plain_green", 0xFFE4F4E8.toInt())
    private val blue: KeyboardScene = Plain("plain", 0xFFEEF3F8.toInt()).let { first ->
        object : KeyboardScene by first {
            override val looks get() = listOf(SceneLook(R.string.color_set_mono, this), SceneLook(R.string.color_set_forest, green))
        }
    }

    @Before
    fun setUp() {
        Scenes.forTests = listOf(blue, Plain("other", 0xFFF8F0E4.toInt()))
    }

    @After
    fun tearDown() {
        Scenes.forTests = null
    }

    @Test
    fun everyLookIsFoundByItsOwnId() {
        assertSame(blue, Scenes.of("plain"))
        assertSame(green, Scenes.of("plain_green"))
        assertNull(Scenes.of("plain_red"))
        assertNull(Scenes.of(null))
    }

    private fun texts(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Test
    fun theColorsShowUnderTheSceneThatIsOn() {
        val control = Robolectric.buildActivity(Activity::class.java)
        control.get().setTheme(R.style.Theme_FsKeyboard)
        val activity = control.setup().get()
        val preferences = KeyboardPreferences(activity)
        val host = FrameLayout(activity)
        val tools = LinearLayout(activity)
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(column)
        column.addView(tools)
        column.addView(host, LinearLayout.LayoutParams(720, 1400))
        val page = ThemeEditorPage(activity, preferences, host, View(activity), tools, 1)
        val heading = activity.getString(R.string.theme_scene_looks, activity.getString(R.string.theme_home_scenes))
        fun shows(text: String) = texts(host).any { it.text.toString() == text }
        fun settle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        fun wear(scene: String) {
            preferences.setThemeSpec(checkNotNull(Scenes.of(scene)).apply(preferences.themeSpec()))
            page.onShown()
            settle()
        }

        page.onShown()
        settle()
        assertTrue("no scene is on", !shows(heading))
        page.onHidden()
        wear("other")
        assertTrue("it has only one color", !shows(heading))
        page.onHidden()
        wear("plain")
        assertTrue(shows(heading))
        val tiles = texts(host).count { it.text.toString() == activity.getString(R.string.theme_home_scenes) }

        texts(host).first { it.isClickable && it.text.toString() == activity.getString(R.string.color_set_forest) }.performClick()
        settle()
        assertTrue(shows(heading))
        assertEquals("still one tile for the scene", tiles, texts(host).count { it.text.toString() == activity.getString(R.string.theme_home_scenes) })
        page.onHidden()
        assertEquals("plain_green", preferences.themeSpec().scene)
        page.release()
    }
}
