package com.fskeyboard.ime

import android.app.Application
import com.fskeyboard.ime.feixue.NewWords

/** The app in tests. Opening the keyboard there does not download the new words. */
class TestApp : Application() {
    override fun onCreate() {
        super.onCreate()
        NewWords(this).waitUntil(Long.MAX_VALUE)
    }
}
