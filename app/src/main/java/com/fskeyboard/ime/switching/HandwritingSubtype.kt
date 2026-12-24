package com.fskeyboard.ime.switching

import android.content.Context
import android.util.Log
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import com.fskeyboard.ime.R

/**
 * Handwriting as an entry of its own in the system's keyboard picker.
 *
 * method.xml cannot hide an entry, so this one is added while the app runs, and removed when the
 * 手寫鍵盤 switch is off. The system turns on, without being asked, one subtype of every mode that
 * overrides the implicit ones: [MODE] is therefore not "keyboard", which zhuyin has. The system
 * drops added subtypes when the app is updated and forgets the override flag when the phone
 * restarts, so [sync] runs each time the keyboard starts.
 */
internal object HandwritingSubtype {
    const val MODE = "handwriting"

    /** Fixed, so the entry the user picked is still the same one after it was added again. */
    private const val ID = 0x46534857

    fun isHandwriting(subtype: InputMethodSubtype?): Boolean? = subtype?.let { it.mode == MODE }

    private fun build(): InputMethodSubtype = InputMethodSubtype.InputMethodSubtypeBuilder()
        .setSubtypeNameResId(R.string.subtype_handwriting)
        .setSubtypeLocale("zh_TW")
        .setLanguageTag("zh-TW")
        .setSubtypeMode(MODE)
        .setSubtypeId(ID)
        .setOverridesImplicitlyEnabledSubtype(true)
        .build()

    private fun manager(context: Context): InputMethodManager? =
        context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager

    private fun ours(context: Context, manager: InputMethodManager): InputMethodInfo? =
        manager.inputMethodList.firstOrNull { it.packageName == context.packageName }

    private fun find(info: InputMethodInfo, mode: String): InputMethodSubtype? =
        (0 until info.subtypeCount).map { info.getSubtypeAt(it) }.firstOrNull { it.mode == mode }

    /** Adds or removes the entry. Asks the system several things, so call it off the main thread. */
    fun sync(context: Context, on: Boolean) {
        try {
            val manager = manager(context) ?: return
            val info = ours(context, manager) ?: return
            val there = find(info, MODE)
            if (on && there != null && there.overridesImplicitlyEnabledSubtype()) return
            if (!on && there == null) return
            manager.setAdditionalInputMethodSubtypes(info.id, if (on) arrayOf(build()) else emptyArray())
        } catch (error: RuntimeException) {
            // The picker then lacks the entry. The globe key still reaches the keyboard.
            Log.w(TAG, "handwriting subtype: ${error.javaClass.simpleName}")
        }
    }

    /** Whether the system's current entry is handwriting. Null when it does not say. */
    fun current(context: Context): Boolean? = try {
        isHandwriting(manager(context)?.currentInputMethodSubtype)
    } catch (_: RuntimeException) {
        null
    }

    /** The id of this keyboard and its entry for handwriting or for the letters, to switch to. */
    fun target(context: Context, handwriting: Boolean): Pair<String, InputMethodSubtype>? = try {
        val manager = manager(context)
        val info = manager?.let { ours(context, it) }
        val subtype = info?.let { find(it, if (handwriting) MODE else "keyboard") }
        if (info != null && subtype != null) info.id to subtype else null
    } catch (_: RuntimeException) {
        null
    }

    private const val TAG = "FsKeyboard"
}
