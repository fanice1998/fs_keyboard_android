package com.fskeyboard.ime.settings

import android.app.Activity
import android.os.Build
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.RequiresApi

/** The page back goes to from here, or null on the main menu, where back leaves the app. */
internal val SettingsPage.parent: SettingsPage?
    get() = when (this) {
        SettingsPage.ROOT -> null
        SettingsPage.SHOP -> SettingsPage.APPEARANCE
        SettingsPage.SHOP_ITEM, SettingsPage.SHOP_MINE -> SettingsPage.SHOP
        SettingsPage.TRADES -> SettingsPage.PICK
        SettingsPage.TRADE, SettingsPage.TRADE_SOURCES, SettingsPage.OWN_WORDS, SettingsPage.TRY_TRADES -> SettingsPage.TRADES
        SettingsPage.GESTURES -> SettingsPage.PEN
        SettingsPage.DIRECTIONS -> SettingsPage.QUICK
        SettingsPage.PRIVACY -> SettingsPage.RECORDS
        SettingsPage.LICENCES -> SettingsPage.ABOUT
        SettingsPage.LICENCE_TEXT -> SettingsPage.LICENCES
        SettingsPage.APPEARANCE,
        SettingsPage.KEYBOARD,
        SettingsPage.FEEL,
        SettingsPage.PICK,
        SettingsPage.QUICK,
        SettingsPage.PEN,
        SettingsPage.VOICE,
        SettingsPage.LANGUAGE,
        SettingsPage.RECORDS,
        SettingsPage.ABOUT,
        -> SettingsPage.ROOT
    }

/**
 * Asks the system for the back gesture only while there is a page to go back to.
 *
 * Android 16 no longer calls `onBackPressed()` in an app that targets SDK 36. Back closes the
 * activity unless a callback is registered. On the main menu nothing is registered, so the system
 * leaves the app itself and can show its own animation.
 */
internal class SettingsBackGate(private val system: System, private val onBack: () -> Unit) {
    /** Where the callback is registered. */
    interface System {
        fun register(callback: () -> Unit)

        fun unregister()
    }

    var armed = false
        private set

    /** Call on every page change. A second call with the same answer keeps the callback in its place. */
    fun update(hasParent: Boolean) {
        if (armed == hasParent) return
        armed = hasParent
        if (hasParent) system.register(onBack) else system.unregister()
    }

    companion object {
        fun of(activity: Activity, onBack: () -> Unit): SettingsBackGate =
            SettingsBackGate(if (Build.VERSION.SDK_INT >= 33) WindowBack(activity) else NoBack, onBack)
    }
}

/** Below Android 13 there is no callback, and `onBackPressed()` is always called. */
private object NoBack : SettingsBackGate.System {
    override fun register(callback: () -> Unit) = Unit

    override fun unregister() = Unit
}

/**
 * Before Android 16 the system ignores this callback, because the app does not opt in, and calls
 * `onBackPressed()` instead. Only one of the two runs for one back.
 */
@RequiresApi(33)
private class WindowBack(private val activity: Activity) : SettingsBackGate.System {
    private var callback: OnBackInvokedCallback? = null

    override fun register(callback: () -> Unit) {
        unregister()
        val made = OnBackInvokedCallback { callback() }
        this.callback = made
        activity.onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, made)
    }

    override fun unregister() {
        val made = callback ?: return
        callback = null
        activity.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(made)
    }
}
