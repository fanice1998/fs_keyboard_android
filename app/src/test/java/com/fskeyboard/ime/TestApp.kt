package com.fskeyboard.ime

import android.app.Application
import com.fskeyboard.ime.feixue.NewWords
import com.fskeyboard.ime.trade.TradeUpdates

/** The app in tests. Opening the keyboard there does not download any words. */
class TestApp : Application() {
    override fun onCreate() {
        super.onCreate()
        NewWords(this).waitUntil(Long.MAX_VALUE)
        TradeUpdates(this).waitUntil(Long.MAX_VALUE)
    }
}
