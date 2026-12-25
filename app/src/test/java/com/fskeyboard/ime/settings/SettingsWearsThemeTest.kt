package com.fskeyboard.ime.settings

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.LayerDrawable
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Switch
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.ui.ColorSet
import com.fskeyboard.ime.ui.ColorSets
import com.fskeyboard.ime.ui.loadThemeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment.getApplication
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** One tap on a color set, and every settings page wears it at once without being built again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w384dp-h820dp-xhdpi")
class SettingsWearsThemeTest {
    private fun all(view: View): List<View> =
        listOf(view) + ((view as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { all(group.getChildAt(it)) } }.orEmpty())

    @Test
    fun aTapOnASetColorsThePagesAlreadyOpen() {
        val activity = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().get()
        val menu = all(activity.findViewById<View>(R.id.menu_keyboard)).filterIsInstance<TextView>().first()
        val before = menu.currentTextColor
        activity.findViewById<View>(R.id.menu_appearance).performClick()

        val name = activity.getString(R.string.color_set_berry)
        val tile = all(activity.findViewById(R.id.settings_root)).first { it.isClickable && it.contentDescription?.startsWith(name) == true }
        tile.performClick()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))

        val tone = SettingsTone.of(activity)
        assertEquals(SettingsTone.of(loadThemeSpec(activity), night = false), tone)
        assertNotEquals("the menu was built in the old colors", before, menu.currentTextColor)
        assertEquals(tone.text, menu.currentTextColor)
        assertTrue("the menu was not built again", menu in all(activity.findViewById(R.id.settings_root)))
    }

    private fun Switch.showsOn(): Boolean {
        val looks = listOf(trackDrawable, thumbDrawable).map { android.R.attr.state_checked in it.state }
        assertEquals("track and thumb say different things: $text", looks[0], looks[1])
        return looks[0]
    }

    /** The new colors come with new drawables, and those have to know which switches are on. */
    @Test
    fun aSwitchThatIsOnStillLooksOnInTheNewColors() {
        val activity = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().get()
        val switches = all(activity.findViewById(R.id.settings_root)).filterIsInstance<Switch>()
        assertTrue(switches.any { it.isChecked } && switches.any { !it.isChecked })
        val before = switches.map { it.trackDrawable }
        KeyboardPreferences(activity).setThemeSpec(ColorSets.apply(loadThemeSpec(activity), ColorSet.BERRY), flush = true)
        activity.wearTheme()
        for ((i, switch) in switches.withIndex()) {
            assertNotEquals(before[i], switch.trackDrawable)
            assertEquals(switch.text.toString(), switch.isChecked, switch.showsOn())
        }
    }

    /** A switch that another one turns off keeps its place, looks pale, and says which one it was. */
    @Test
    fun aSwitchThatCannotBeUsedLooksPaleAndSaysWhy() {
        KeyboardPreferences(getApplication()).run {
            setGlideEnglish(true)
            setMailOtpEnabled(true)
        }
        val activity = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().get()
        fun check(other: Int, id: Int, why: Int) {
            val switch = activity.findViewById<Switch>(id)
            val name = switch.currentTextColor
            val track = switch.trackDrawable.current
            activity.findViewById<View>(other).performClick()
            assertFalse(switch.isEnabled)
            assertTrue(switch.isChecked && switch.showsOn())
            assertNotEquals(name, switch.currentTextColor)
            assertNotEquals(track, switch.trackDrawable.current)
            assertTrue(activity.getString(why) in switch.text)
            activity.findViewById<View>(other).performClick()
            assertTrue(switch.isEnabled && switch.isChecked)
            assertEquals(name, switch.currentTextColor)
            assertEquals(track, switch.trackDrawable.current)
        }
        check(R.id.latin_computer_keys_switch, R.id.glide_english_switch, R.string.glide_english_taken)
        check(R.id.otp_switch, R.id.mail_otp_switch, R.string.mail_otp_needs_chip)
    }

    /** The round thumb lies inside the track, with the same room at both ends. */
    @Test
    fun theThumbStaysInsideTheTrack() {
        val activity = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().get()
        activity.findViewById<View>(R.id.menu_pick).performClick()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        val switch = activity.findViewById<Switch>(R.id.zhuyin_sense_switch)
        val dp = activity.resources.displayMetrics.density.toInt()
        fun rooms(): List<Int> {
            switch.draw(Canvas(Bitmap.createBitmap(switch.width, switch.height, Bitmap.Config.ARGB_8888)))
            val track = switch.trackDrawable.bounds
            val thumb = (switch.thumbDrawable.current as LayerDrawable).getDrawable(0).bounds
            assertEquals(listOf(56 * dp, 32 * dp), listOf(track.width(), track.height()))
            assertEquals(listOf(24 * dp, 24 * dp), listOf(thumb.width(), thumb.height()))
            return listOf(thumb.left - track.left, thumb.top - track.top, track.right - thumb.right, track.bottom - thumb.bottom).map { it / dp }
        }
        assertEquals(listOf(28, 4, 4, 4), rooms())
        switch.performClick()
        switch.jumpDrawablesToCurrentState()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals(listOf(4, 4, 28, 4), rooms())
    }
}
