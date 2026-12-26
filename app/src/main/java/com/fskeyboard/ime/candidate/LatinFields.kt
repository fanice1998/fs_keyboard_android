package com.fskeyboard.ime.candidate

import android.view.inputmethod.EditorInfo
import com.fskeyboard.ime.field.FieldLabels
import com.fskeyboard.ime.keyboard.KeyboardMode

/**
 * The keyboard of the fields that open in Latin by themselves. Where the user changed it, the field
 * opens with the one they changed to the next time. Kept in memory only.
 */
internal class LatinFields {
    private data class Key(val app: String?, val id: Int, val inputType: Int, val text: String)

    private val chosen = LinkedHashMap<Key, KeyboardMode>()

    /** A web page's fields share one id and have no label, so such a field is only known until it closes. */
    private var unnamed: Pair<Key, KeyboardMode>? = null

    fun modeFor(info: EditorInfo?, restarting: Boolean): KeyboardMode {
        if (!restarting) unnamed = null
        val key = keyOf(info ?: return KeyboardMode.LATIN)
        return unnamed?.takeIf { it.first == key }?.second ?: chosen[key] ?: KeyboardMode.LATIN
    }

    fun note(info: EditorInfo?, mode: KeyboardMode) {
        val key = keyOf(info ?: return)
        if (key.text.isEmpty()) {
            unnamed = key to mode
            return
        }
        chosen.remove(key)
        if (mode == KeyboardMode.LATIN) return
        chosen[key] = mode
        if (chosen.size > MAX) chosen.remove(chosen.keys.first())
    }

    private fun keyOf(info: EditorInfo) = Key(info.packageName, info.fieldId, info.inputType, FieldLabels.textOf(info))

    private companion object {
        const val MAX = 50
    }
}
