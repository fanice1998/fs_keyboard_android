package com.fskeyboard.ime.settings

import android.content.Context
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.inputmethod.InputMethodManager
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Focusing a text field starts [com.fskeyboard.ime.FsKeyboardService].
 * Issue 43 is process-wide at startup: the keyboard exits or takes a long time.
 */
@RunWith(AndroidJUnit4::class)
class ImeStartupTest {
    @Test
    fun focusedFieldStartsTheKeyboard() {
        val component = "com.fskeyboard.ime.debug/com.fskeyboard.ime.FsKeyboardService"
        shell("settings put secure show_ime_with_hard_keyboard 1")
        shell("ime enable $component")
        shell("ime set $component")

        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(ImeHostActivity::class.java).use { scenario ->
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
            scenario.onActivity { activity ->
                assertFalse(activity.isFinishing)
                val field = activity.field
                field.requestFocus()
                val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                field.post { imm.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT) }
            }
            instrumentation.waitForIdleSync()

            val deadline = SystemClock.elapsedRealtime() + 45_000
            var dump = ""
            while (SystemClock.elapsedRealtime() < deadline) {
                dump = shell("dumpsys input_method")
                if (dump.contains("mCurMethodId=$component") && dump.contains("mInputShown=true")) {
                    break
                }
                scenario.onActivity { activity ->
                    val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                    @Suppress("DEPRECATION")
                    imm.showSoftInput(activity.field, InputMethodManager.SHOW_FORCED)
                }
                instrumentation.waitForIdleSync()
                Thread.sleep(500)
            }
            assertTrue(
                "IME did not show. dumpsys input_method:\n$dump",
                dump.contains("mCurMethodId=$component") && dump.contains("mInputShown=true"),
            )
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
            scenario.onActivity { activity -> assertFalse(activity.isFinishing) }
        }
    }

    private fun shell(command: String): String {
        val fd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() }
    }
}
