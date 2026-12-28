package com.fskeyboard.ime.candidate

import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.fskeyboard.ime.field.FieldLabel
import com.fskeyboard.ime.field.FieldLabels

/**
 * Determines whether English input should maintain a composing span with word suggestions
 * or directly commit characters without a composing region (following Samsung / AOSP behavior).
 */
internal object EnglishInputPolicy {

    fun shouldCompose(info: EditorInfo?): Boolean {
        if (info == null) return false

        val clazz = info.inputType and InputType.TYPE_MASK_CLASS
        if (clazz != InputType.TYPE_CLASS_TEXT) return false

        // A code or a number is no English word, and a space must not turn it into one.
        if (isPassword(info) || isCode(info)) return false

        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        if (variation == InputType.TYPE_TEXT_VARIATION_URI ||
            variation == InputType.TYPE_TEXT_VARIATION_FILTER
        ) {
            return false
        }

        if ((info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0) {
            return false
        }

        return true
    }

    /** Whether the app asks for the keys as they are pressed. Every terminal does, and some text fields too. */
    fun wantsPlainKeys(info: EditorInfo?): Boolean {
        val type = info?.inputType ?: return false
        return when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_NULL -> true
            InputType.TYPE_CLASS_TEXT -> type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0 ||
                type and InputType.TYPE_MASK_VARIATION == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            else -> false
        }
    }

    /**
     * Whether anything typed in the field may be remembered. Never in a password field, and not where
     * the app asks for no learning, as a private browser tab does. A field for an ID or card number or
     * for a code is left out too: what is typed there is either secret or of no use later.
     */
    fun mayLearn(info: EditorInfo?): Boolean {
        if (info == null) return true
        return !isPassword(info) && !isCode(info) && info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0
    }

    private fun isCode(info: EditorInfo): Boolean = when (FieldLabels.of(info)) {
        FieldLabel.OTP, FieldLabel.CAPTCHA, FieldLabel.CODE -> true
        else -> false
    }

    /**
     * Whether a plain text field is opened in English. The user's own keyboard stays the one for the
     * fields after it. Search, address and chat fields keep it: a browser's address bar is also where
     * people search in their own language.
     */
    fun opensLatin(info: EditorInfo?): Boolean {
        if (info == null || info.inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        return isPassword(info) || info.imeOptions and EditorInfo.IME_FLAG_FORCE_ASCII != 0 ||
            FieldLabels.of(info) != FieldLabel.NONE
    }

    /** By the input type, or by a label that says so where the app left the type at plain text. */
    fun isPassword(info: EditorInfo?): Boolean {
        if (info == null) return false
        if (FieldLabels.of(info) == FieldLabel.PASSWORD) return true
        val clazz = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        if (clazz == InputType.TYPE_CLASS_TEXT) {
            return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
        }
        if (clazz == InputType.TYPE_CLASS_NUMBER) {
            return variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        return false
    }
}
