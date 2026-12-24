package com.fskeyboard.ime.settings

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.keyboard.KeyboardHeight
import com.fskeyboard.ime.keyboard.SelectionLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h640dp-port-xhdpi")
class ImeSettingsControlsTest {
    private lateinit var control: ActivityController<ImeSettingsActivity>
    private val activity: ImeSettingsActivity get() = control.get()

    @Before
    fun openSettings() {
        setUpQuietWorkManager(RuntimeEnvironment.getApplication())
        control = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup()
        settle()
    }

    private fun settle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))

    private fun tap(id: Int) {
        activity.findViewById<View>(id).performClick()
        settle()
    }

    /** The theme editor has its own height and vibration sliders. Leaving must not put the old values back. */
    @Test
    fun leavingKeepsWhatTheThemeEditorChanged() {
        val prefs = KeyboardPreferences(activity)
        val height = KeyboardHeight.MAX_ROW_DP - 1
        val strength = 17
        assertNotEquals(height, prefs.rowHeightDp())
        assertNotEquals(strength, prefs.vibrationScale())
        prefs.setRowHeightDp(height, flush = true)
        prefs.setVibrationScale(strength, flush = true)
        control.pause()
        assertEquals(height, prefs.rowHeightDp())
        assertEquals(strength, prefs.vibrationScale())
        control.resume()
        tap(R.id.menu_keyboard)
        assertEquals(height, activity.findViewById<SeekBar>(R.id.keyboard_height).progress)
        assertEquals(strength, activity.findViewById<SeekBar>(R.id.vibration_strength).progress)
        assertEquals(height, prefs.rowHeightDp())
        assertEquals(strength, prefs.vibrationScale())
    }

    private fun waitUntil(what: String, ready: () -> Boolean) {
        for (i in 0 until 100) {
            settle()
            if (ready()) return
            Thread.sleep(20)
        }
        assertTrue(what, ready())
    }

    @Test
    fun clearingARecordAsksFirst() {
        val file = File(activity.filesDir, SelectionLog.FILE_NAME)
        val clear = activity.findViewById<View>(R.id.selection_log_clear)
        file.delete()
        tap(R.id.menu_input)
        waitUntil("nothing to clear") { !clear.isEnabled }
        activity.findViewById<View>(R.id.page_input).findViewById<View>(R.id.page_back).performClick()
        file.writeText("one\ntwo\n")
        tap(R.id.menu_input)
        waitUntil("two lines") { clear.isEnabled }
        val count = activity.findViewById<TextView>(R.id.selection_log_count)
        assertEquals(activity.getString(R.string.selection_log_count, 2), count.text.toString())

        clear.performClick()
        settle()
        val first: AlertDialog = ShadowAlertDialog.getLatestAlertDialog()
        first.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        settle()
        assertTrue(file.isFile)

        clear.performClick()
        settle()
        val second: AlertDialog = ShadowAlertDialog.getLatestAlertDialog()
        second.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        settle()
        assertFalse(file.isFile)
        assertFalse(clear.isEnabled)
        assertEquals(activity.getString(R.string.selection_log_count, 0), count.text.toString())
    }

    private class Claimed(context: Context) : FrameLayout(context) {
        var claims = 0

        override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
            claims++
        }
    }

    @Test
    fun aKeyboardInAPageDoesNotHoldThePageStill() {
        val page = Claimed(activity)
        val through = ScrollThroughLayout(activity)
        val key = View(activity)
        through.addView(key)
        page.addView(through)
        key.parent.requestDisallowInterceptTouchEvent(true)
        assertEquals(0, page.claims)
    }

    private fun row(chosen: Int): ChipScroller {
        val chips = LinearLayout(activity)
        for (i in 0 until 10) {
            val chip = View(activity).apply { isSelected = i == chosen }
            chips.addView(chip, LinearLayout.LayoutParams(200, 96))
        }
        return ChipScroller(activity, "row").apply { addView(chips) }
    }

    private fun lay(view: View) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(700, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(96, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 700, 96)
    }

    @Test
    fun aRowOfChipsStaysWhereItWasWhenItIsBuiltAgain() {
        val first = row(chosen = 0)
        lay(first)
        assertEquals(0, first.scrollX)
        val far = row(chosen = 8)
        lay(far)
        assertTrue("the chosen chip is out of sight", far.scrollX <= 1600 && far.scrollX + 700 >= 1800)

        val list = LinearLayout(activity)
        list.addView(first)
        first.scrollTo(500, 0)
        val places = ChipScroller.places(list)
        list.removeAllViews()
        val again = row(chosen = 6)
        list.addView(again)
        ChipScroller.restore(list, places)
        lay(again)
        assertEquals(500, again.scrollX)
    }
}
