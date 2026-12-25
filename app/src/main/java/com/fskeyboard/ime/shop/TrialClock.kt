package com.fskeyboard.ime.shop

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings

/** What the phone knows about time. */
internal interface PhoneTime {
    /** The clock on the screen. The user can set it. */
    val wall: Long

    /** Since the phone was started. It cannot be set, and starts again at 0. */
    val running: Long

    /** Which start of the phone this is. */
    val boot: Int

    class Real(private val context: Context) : PhoneTime {
        override val wall: Long get() = System.currentTimeMillis()
        override val running: Long get() = SystemClock.elapsedRealtime()
        override val boot: Int get() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
    }
}

/**
 * How much of the trial is left. The clock of the phone can be set back or forward, so not the end is kept but what
 * is left, and what went by is taken off at every look. While the phone stays on that is measured with a clock that
 * nobody can set. Over a restart only the clock on the screen is there, and set back it takes nothing off.
 */
internal class TrialClock(private val prefs: SharedPreferences, private val time: PhoneTime) {
    fun start(millis: Long) {
        mark(prefs.edit().putLong(LEFT, millis)).apply()
    }

    /** Milliseconds left now, 0 when it is over. */
    fun left(): Long {
        val before = prefs.getLong(LEFT, 0L)
        if (before <= 0L) return 0L
        val boot = time.boot
        val running = time.running
        val sinceMark = running - prefs.getLong(RUNNING, 0L)
        val gone = if (boot == prefs.getInt(BOOT, -1) && sinceMark >= 0) sinceMark else (time.wall - prefs.getLong(WALL, 0L)).coerceAtLeast(0L)
        val now = (before - gone).coerceAtLeast(0L)
        // Written only now and then: this is asked every time the keyboard opens.
        if (now == 0L || gone >= WRITE_AFTER || boot != prefs.getInt(BOOT, -1)) mark(prefs.edit().putLong(LEFT, now)).apply()
        return now
    }

    fun clear() {
        prefs.edit().remove(LEFT).remove(WALL).remove(RUNNING).remove(BOOT).apply()
    }

    private fun mark(editor: SharedPreferences.Editor) = editor.putLong(WALL, time.wall).putLong(RUNNING, time.running).putInt(BOOT, time.boot)

    private companion object {
        const val LEFT = "trial_left"
        const val WALL = "trial_wall"
        const val RUNNING = "trial_running"
        const val BOOT = "trial_boot"
        const val WRITE_AFTER = 60_000L
    }
}
