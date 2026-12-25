package com.fskeyboard.ime.settings

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.ui.loadThemeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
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
}
