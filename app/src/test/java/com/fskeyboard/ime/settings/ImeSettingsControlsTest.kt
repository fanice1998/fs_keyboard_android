package com.fskeyboard.ime.settings

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.CheckBox
import android.widget.SeekBar
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.candidate.LearnedPart
import com.fskeyboard.ime.glide.GlidePause
import com.fskeyboard.ime.keyboard.KeyboardHeight
import com.fskeyboard.ime.keyboard.SelectionLog
import com.fskeyboard.ime.ui.ColorSet
import com.fskeyboard.ime.ui.ColorSets
import com.fskeyboard.ime.ui.loadThemeSpec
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
        tap(R.id.menu_records)
        waitUntil("nothing to clear") { !clear.isEnabled }
        activity.findViewById<View>(R.id.page_records).findViewById<View>(R.id.page_back).performClick()
        file.writeText("one\ntwo\n")
        tap(R.id.menu_records)
        waitUntil("two lines") { clear.isEnabled }
        val count = activity.findViewById<TextView>(R.id.selection_log_count)
        assertEquals(activity.resources.getQuantityString(R.plurals.log_count, 2, 2), count.text.toString())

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
        assertEquals(activity.getString(R.string.log_none), count.text.toString())
    }

    @Test
    fun clearingTheMemoryAsksWhatToClear() {
        val words = File(activity.filesDir, LearnedPart.WORDS.files.first())
        val english = File(activity.filesDir, LearnedPart.TYPING.files.first())
        words.parentFile?.mkdirs()
        words.writeText("word")
        english.writeText("english")
        fun ask(): AlertDialog {
            activity.findViewById<View>(R.id.clear_memory_row).performClick()
            settle()
            return ShadowAlertDialog.getLatestAlertDialog()
        }
        val all = listOf(R.id.clear_words, R.id.clear_typing, R.id.clear_emoji, R.id.clear_touches, R.id.clear_logs)
        assertEquals("a part nobody can choose", LearnedPart.entries.size, all.size)
        tap(R.id.menu_records)

        ask().getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        settle()
        assertTrue(words.exists() && english.exists())

        val nothing = ask()
        val clear = nothing.getButton(DialogInterface.BUTTON_POSITIVE)
        for (id in all) {
            assertTrue(clear.isEnabled)
            val box = nothing.findViewById<CheckBox>(id)
            assertTrue(box.isChecked)
            box.performClick()
        }
        assertFalse(clear.isEnabled)
        nothing.dismiss()

        val some = ask()
        some.findViewById<CheckBox>(R.id.clear_words).performClick()
        some.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        settle()
        assertTrue(words.exists())
        assertFalse(english.exists())

        ask().getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        settle()
        assertFalse(words.exists())
    }

    @Test
    fun thePrivacyPageLeadsToThePlaceToAsk() {
        tap(R.id.menu_records)
        tap(R.id.privacy_row)
        tap(R.id.privacy_mail_row)
        val mail = Shadows.shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_SENDTO, mail.action)
        assertEquals("mailto", mail.data?.scheme)
        assertEquals(activity.getString(R.string.privacy_mail_address), mail.data?.schemeSpecificPart)
        tap(R.id.privacy_contact_row)
        val opened = Shadows.shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals(activity.getString(R.string.privacy_contact_url), opened.dataString)
    }

    /** People look for the version on the menu itself. */
    @Test
    fun theVersionIsOnTheMenu() {
        val version = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName.orEmpty()
        assertNotEquals("", version)
        val row = activity.findViewById<SettingsLink>(R.id.menu_about)
        assertEquals(version, row.value)
    }

    /** The room beside and under the keys is in the theme. The sliders change that and nothing else. */
    @Test
    fun theMarginSlidersChangeTheThemeInUse() {
        val before = loadThemeSpec(activity)
        tap(R.id.menu_keyboard)
        val side = activity.findViewById<SeekBar>(R.id.keyboard_side_room)
        assertEquals(before.shape.sidePaddingDp, side.progress)
        val listener = Shadows.shadowOf(side).onSeekBarChangeListener
        side.progress = 7
        listener.onProgressChanged(side, 7, true)
        val bottom = activity.findViewById<SeekBar>(R.id.keyboard_bottom_room)
        bottom.progress = 12
        Shadows.shadowOf(bottom).onSeekBarChangeListener.onProgressChanged(bottom, 12, true)
        assertEquals(before.copy(shape = before.shape.copy(sidePaddingDp = 7, bottomPaddingDp = 12)), loadThemeSpec(activity))
    }

    /** The end of the row says what is chosen, by the name it was picked by. */
    @Test
    fun theMenuNamesTheColorsInUse() {
        val row = activity.findViewById<SettingsLink>(R.id.menu_appearance)
        assertEquals("紙色", row.value)
        KeyboardPreferences(activity).setThemeSpec(ColorSets.apply(loadThemeSpec(activity), ColorSet.BERRY), flush = true)
        tap(R.id.menu_keyboard)
        activity.findViewById<View>(R.id.page_keyboard).findViewById<View>(R.id.page_back).performClick()
        settle()
        assertEquals(activity.getString(R.string.color_set_berry), row.value)
    }

    /** Every switch and slider shows what is stored, and a change is stored at once. */
    @Test
    fun everySwitchReadsAndWritesItsSetting() {
        val prefs = KeyboardPreferences(activity)
        val stored: Map<Int, () -> Boolean> = mapOf(
            R.id.zhuyin_computer_layout_switch to prefs::zhuyinComputerLayout,
            R.id.latin_top_number_row_switch to prefs::latinTopNumberRow,
            R.id.full_width_switch to prefs::fullWidthSymbols,
            R.id.glide_zhuyin_switch to prefs::glideZhuyin,
            R.id.glide_english_switch to prefs::glideEnglish,
            R.id.glide_trail_switch to prefs::glideTrail,
            R.id.latin_computer_keys_switch to prefs::computerKeys,
            R.id.unused_habit_switch to prefs::forgetUnusedPredictions,
            R.id.zhuyin_correction_switch to prefs::zhuyinCorrectionEnabled,
            R.id.zhuyin_sense_switch to prefs::senseByContextEnabled,
            R.id.otp_switch to prefs::otpDetectionEnabled,
            R.id.mail_otp_switch to prefs::mailOtpEnabled,
            R.id.handwriting_switch to prefs::handwritingEnabled,
            R.id.pen_writing_switch to prefs::penWritingEnabled,
            R.id.selection_log_switch to prefs::selectionLogEnabled,
            R.id.touch_log_switch to prefs::touchLogEnabled,
            R.id.delete_log_switch to prefs::deleteLogEnabled,
            R.id.gesture_log_switch to prefs::gestureLogEnabled,
            R.id.handwriting_debug_switch to prefs::handwritingDebugEnabled,
        )
        // The pen follows the handwriting keyboard until it is set by itself.
        prefs.setPenWritingEnabled(prefs.penWritingEnabled())
        for ((id, read) in stored) {
            val name = activity.resources.getResourceEntryName(id)
            val switch = activity.findViewById<android.widget.Switch>(id)
            val before = read()
            assertEquals(name, before, switch.isChecked)
            switch.performClick()
            assertEquals(name, !before, read())
            switch.performClick()
            assertEquals(name, before, read())
        }
        settle()
    }

    @Test
    fun theClipboardTimeShowsWhatIsStoredAndMovesItsMarkInPlace() {
        val prefs = KeyboardPreferences(activity)
        val row = activity.findViewById<ViewGroup>(R.id.clip_show_choice)
        fun chosen() = (0 until row.childCount).filter { row.getChildAt(it).isSelected }
        assertEquals(60_000L, prefs.clipShowMillis())
        assertEquals(listOf("30 秒", "1 分鐘", "5 分鐘", "一直"), (0 until row.childCount).map { (row.getChildAt(it) as TextView).text.toString() })
        assertEquals(listOf(1), chosen())
        for ((index, millis) in listOf(30_000L, 60_000L, 300_000L, null).withIndex()) {
            row.getChildAt(index).performClick()
            assertEquals(listOf(index), chosen())
            assertEquals(millis, prefs.clipShowMillis())
        }
        settle()
    }

    @Test
    fun glidingIsOffUntilSwitchedOnAndEnglishGivesWayToTheShortcuts() {
        val prefs = KeyboardPreferences(activity)
        assertEquals(false, prefs.glideZhuyin())
        assertEquals(false, prefs.glideEnglish())
        assertEquals(GlidePause.MIDDLE, prefs.glidePause())
        val pause = activity.findViewById<ViewGroup>(R.id.glide_pause_choice)
        pause.getChildAt(2).performClick()
        assertEquals(GlidePause.LONG, prefs.glidePause())
        val english = activity.findViewById<android.widget.Switch>(R.id.glide_english_switch)
        val shortcuts = activity.findViewById<android.widget.Switch>(R.id.latin_computer_keys_switch)
        assertTrue(english.isEnabled)
        shortcuts.performClick()
        assertFalse(english.isEnabled)
        assertTrue(activity.getString(R.string.glide_english_taken) in english.text)
        shortcuts.performClick()
        assertTrue(english.isEnabled)
        settle()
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
