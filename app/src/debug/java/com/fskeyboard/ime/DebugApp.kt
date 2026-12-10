package com.fskeyboard.ime

import android.app.Application

/** Debug process entry. Installs [CrashLog] before the IME service or settings activity. */
class DebugApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }
}
