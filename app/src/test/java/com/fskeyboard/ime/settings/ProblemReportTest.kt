package com.fskeyboard.ime.settings

import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.DialogInterface
import android.content.Intent
import android.net.MailTo
import android.os.Build
import android.os.Looper
import android.view.View
import android.widget.TextView
import com.fskeyboard.ime.CrashSummary
import com.fskeyboard.ime.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
class ProblemReportTest {
    private lateinit var activity: ImeSettingsActivity
    private val address get() = activity.getString(R.string.privacy_mail_address)

    @Before
    fun openAbout() {
        activity = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().get()
        activity.findViewById<View>(R.id.menu_about).performClick()
    }

    private fun settle() = Shadows.shadowOf(Looper.getMainLooper()).idle()

    private fun report() {
        activity.findViewById<View>(R.id.report_row).performClick()
        settle()
    }

    private fun answer(button: Int) {
        val dialog: AlertDialog = ShadowAlertDialog.getLatestAlertDialog()
        dialog.getButton(button).performClick()
        settle()
    }

    /** The text of the mail, after checking that both ways a mail app can read it say the same. */
    private fun mail(): String {
        val mail = Shadows.shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_SENDTO, mail.action)
        val line = MailTo.parse(mail.dataString!!)
        assertEquals(address, line.to)
        assertEquals(activity.getString(R.string.report_subject), line.subject)
        assertEquals(line.subject, mail.getStringExtra(Intent.EXTRA_SUBJECT))
        assertEquals(line.body, mail.getStringExtra(Intent.EXTRA_TEXT))
        return line.body
    }

    private fun crash() = CrashSummary.write(activity.filesDir, IllegalStateException("打過的字"), "0.1.7", 1_700_000_000_000L)

    @Test
    fun theMailHasTheVersionAndThePhone() {
        report()
        assertNull(ShadowAlertDialog.getLatestAlertDialog())
        val version = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName
        val text = mail()
        assertEquals(activity.getString(R.string.report_body, version, "${Build.MANUFACTURER} ${Build.MODEL}", Build.VERSION.RELEASE), text)
        assertTrue(text.contains("\n飛雪版本：$version\n"))
    }

    @Test
    fun aCrashGoesInWhenTheUserSaysSoAndWithoutItsMessage() {
        crash()
        report()
        assertNull(Shadows.shadowOf(activity).nextStartedActivity)
        answer(DialogInterface.BUTTON_POSITIVE)
        val text = mail()
        assertTrue(text.contains("\n2023-11-14T22:13:20Z 0.1.7\njava.lang.IllegalStateException\n  at "))
        assertTrue(text.contains("com.fskeyboard.ime.settings.ProblemReportTest.crash(ProblemReportTest.kt:"))
        assertFalse(text.contains("打過的字"))
    }

    @Test
    fun aCrashStaysOutWhenTheUserSaysNo() {
        crash()
        report()
        answer(DialogInterface.BUTTON_NEGATIVE)
        assertFalse(mail().contains("IllegalStateException"))
    }

    @Test
    fun withoutAMailAppTheTextCanBeCopied() {
        Shadows.shadowOf(activity.application).checkActivities(true)
        report()
        val dialog: AlertDialog = ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(dialog.findViewById<TextView>(android.R.id.message).text.contains(address))
        answer(DialogInterface.BUTTON_POSITIVE)
        val clip = activity.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text
        assertTrue(clip.startsWith("$address\n\n"))
        assertTrue(clip.contains(Build.MODEL))
    }
}
