package com.fskeyboard.ime.otp

import android.app.AppOpsManager
import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.fskeyboard.ime.settings.KeyboardPreferences

/**
 * Reads codes from Gmail's notifications while the setting is on. The system hands over every
 * app's notifications; all but Gmail's are dropped without being looked at, and of Gmail's only
 * the code is kept, in [MailOtpBox]. Runs in the keyboard's process, so nothing here may throw.
 */
class MailOtpListener : NotificationListenerService() {

    override fun onListenerConnected() {
        // Access can stay granted while the setting is off. Then this does not even listen.
        if (!KeyboardPreferences(this).mailOtpEnabled()) runCatching { requestUnbind() }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.packageName !in MAIL_APPS) return
        try {
            val preferences = KeyboardPreferences(this)
            if (!preferences.mailOtpEnabled() || !preferences.otpDetectionEnabled()) return
            val notification = sbn.notification ?: return
            // The summary repeats the subjects of several mails; each mail has its own notification.
            if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
            val receivedAt = receivedAt(sbn.postTime, notification.`when`)
            val found = MailOtp.find(mailText(notification.extras), receivedAt) ?: return
            if (found.isFresh()) MailOtpBox.shared.put(sbn.key, found)
        } catch (error: Exception) {
            // The kind of error only: a message could quote the mail.
            Log.w(TAG, "mail notification skipped: ${error.javaClass.simpleName}")
        }
    }

    companion object {
        private const val TAG = "FsMailOtp"
        private val MAIL_APPS = setOf("com.google.android.gm")

        fun component(context: Context) = ComponentName(context, MailOtpListener::class.java)

        /** Starts or stops listening after the setting changed. Does nothing without access. */
        fun follow(context: Context, enabled: Boolean) {
            if (enabled) {
                runCatching { requestRebind(component(context)) }
            } else {
                MailOtpBox.shared.clear()
                // The static requestUnbind(ComponentName) is new in API 34. Before that, the listener
                // unbinds itself the next time it connects, and drops what comes until then.
                if (Build.VERSION.SDK_INT >= 34) runCatching { requestUnbind(component(context)) }
            }
        }
    }
}

/** An old mail whose notification is posted again, as after a restart, is still an old mail. */
internal fun receivedAt(postTime: Long, mailTime: Long): Long =
    if (mailTime > 0L) minOf(postTime, mailTime) else postTime

/** The subject and the start of the mail. The sender's name is left out. */
internal fun mailText(extras: Bundle?): String {
    if (extras == null) return ""
    val subject = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
    val body = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
    return if (body.startsWith(subject)) body else "$subject\n$body"
}

/** What still stands between the setting and a code in the candidate row. */
internal enum class MailOtpAccess {
    /** Notification access is off. */
    MISSING,

    /** Access is on, but Android 15 and later hide codes from this app. */
    HIDDEN,
    READY;

    companion object {
        private const val OP_SENSITIVE = "android:receive_sensitive_notifications"
        private const val HIDES_CODES_SINCE = 35

        fun of(context: Context): MailOtpAccess {
            if (context.packageName !in NotificationManagerCompat.getEnabledListenerPackages(context)) return MISSING
            return if (Build.VERSION.SDK_INT >= HIDES_CODES_SINCE && !seesCodes(context)) HIDDEN else READY
        }

        @androidx.annotation.RequiresApi(29)
        private fun seesCodes(context: Context): Boolean = try {
            val ops = context.getSystemService(AppOpsManager::class.java)
            ops?.unsafeCheckOpNoThrow(OP_SENSITIVE, android.os.Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
        } catch (_: IllegalArgumentException) {
            // This system has no such rule.
            true
        }

        /** The system page where the user gives access. */
        fun settingsIntent(context: Context): Intent {
            if (Build.VERSION.SDK_INT >= 30) {
                return Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    MailOtpListener.component(context).flattenToString(),
                )
            }
            return Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        }
    }
}
