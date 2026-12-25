package com.fskeyboard.ime.settings

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.DateUtils
import com.fskeyboard.ime.CrashSummary
import com.fskeyboard.ime.R
import com.fskeyboard.ime.update.AppUpdater

/**
 * Opens a mail to the developer in the user's own mail app, with the version, the phone and, when the user says so,
 * the last crash. The app sends nothing itself, and nothing that was typed goes in. The privacy page says the same.
 */
internal class ProblemReport(private val activity: Activity) {
    fun start() {
        val crash = CrashSummary.read(activity.filesDir)
        if (crash == null) {
            write(null)
            return
        }
        val at = CrashSummary.file(activity.filesDir).lastModified()
        val date = DateUtils.formatDateTime(activity, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)
        AlertDialog.Builder(activity)
            .setTitle(R.string.report_crash_title)
            .setMessage(activity.getString(R.string.report_crash_ask, date))
            .setPositiveButton(R.string.report_crash_add) { _, _ -> write(crash) }
            .setNegativeButton(R.string.report_crash_skip) { _, _ -> write(null) }
            .show()
    }

    private fun write(crash: String?) {
        val address = activity.getString(R.string.privacy_mail_address)
        val subject = activity.getString(R.string.report_subject)
        val body = body(crash)
        // Some mail apps read the address line, others the extras.
        val uri = Uri.parse("mailto:$address?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}")
        val mail = Intent(Intent.ACTION_SENDTO, uri)
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, body)
        try {
            activity.startActivity(mail)
        } catch (_: ActivityNotFoundException) {
            offerToCopy(address, body)
        }
    }

    private fun body(crash: String?): String {
        val phone = "${Build.MANUFACTURER} ${Build.MODEL}"
        val about = activity.getString(R.string.report_body, AppUpdater(activity).installedVersion(), phone, Build.VERSION.RELEASE)
        return listOfNotNull(about, crash?.let { activity.getString(R.string.report_crash_part, it) }).joinToString("\n\n")
    }

    /** No mail app: the user can still send it from somewhere else. */
    private fun offerToCopy(address: String, body: String) {
        AlertDialog.Builder(activity)
            .setTitle(R.string.report_no_mail_title)
            .setMessage(activity.getString(R.string.report_no_mail, address))
            .setPositiveButton(R.string.report_copy) { _, _ ->
                val clip = ClipData.newPlainText(activity.getString(R.string.report_subject), "$address\n\n$body")
                activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
