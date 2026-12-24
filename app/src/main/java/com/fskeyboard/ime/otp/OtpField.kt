package com.fskeyboard.ime.otp

import android.text.InputType
import android.view.inputmethod.EditorInfo

/** How likely the focused field is a one-time passcode field. */
internal enum class OtpFieldKind {
    /** The field says so: a label/hint/name keyword, or a numeric password input. */
    OTP,

    /** No signal, but a number or phone field. Many apps leave the code field unlabeled. */
    MAYBE,

    /** Any other field. No OTP hint here. */
    NONE,
}

/** The single hint shown for a field. */
internal enum class OtpHint { INLINE, CLIP_OTP, NONE }

private val CJK_KEYWORDS = listOf(
    "驗證碼", "验证码", "認證碼", "认证码", "動態密碼", "动态密码",
    "簡訊碼", "短信码", "校驗碼", "校验码",
)

/** Latin keywords as lowercase word sequences. Matched on word boundaries. */
private val LATIN_KEYWORDS: List<List<String>> = listOf(
    listOf("otp"),
    listOf("one", "time"),
    listOf("onetime"),
    listOf("verification"),
    listOf("verify"),
    listOf("passcode"),
    listOf("sms", "code"),
    listOf("smscode"),
    listOf("2fa"),
    listOf("pin"),
)

/** Reads [info] once; call it from onStartInput and keep the result. */
internal fun otpFieldKind(info: EditorInfo?): OtpFieldKind {
    if (info == null) return OtpFieldKind.NONE
    val texts = listOf(info.hintText, info.label, info.fieldName)
    if (texts.any { it != null && hasOtpKeyword(it.toString()) }) return OtpFieldKind.OTP
    val type = info.inputType
    val cls = type and InputType.TYPE_MASK_CLASS
    if (cls == InputType.TYPE_CLASS_NUMBER &&
        (type and InputType.TYPE_MASK_VARIATION) == InputType.TYPE_NUMBER_VARIATION_PASSWORD
    ) {
        return OtpFieldKind.OTP
    }
    if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE) {
        return OtpFieldKind.MAYBE
    }
    return OtpFieldKind.NONE
}

/** False for a number or phone field, which cannot take a code with letters in it. */
internal fun takesLetters(info: EditorInfo?): Boolean =
    info != null && (info.inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT

/**
 * A one-line text field with no other known purpose. Many sites ask for the code in one without
 * saying so. A code from a mail that just came is offered there; a copied one already has the
 * clipboard chip.
 */
internal fun mayTakeMailCode(info: EditorInfo?): Boolean {
    if (!takesLetters(info) || info == null) return false
    val type = info.inputType
    if (type and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0) return false
    val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
    if (action == EditorInfo.IME_ACTION_SEARCH || action == EditorInfo.IME_ACTION_SEND) return false
    return when (type and InputType.TYPE_MASK_VARIATION) {
        InputType.TYPE_TEXT_VARIATION_NORMAL, InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT -> true
        else -> false
    }
}

internal fun hasOtpKeyword(text: String): Boolean {
    if (text.isBlank()) return false
    val lowered = text.lowercase()
    if (CJK_KEYWORDS.any { lowered.contains(it) }) return true
    val words = splitWords(text)
    for (keyword in LATIN_KEYWORDS) {
        if (words.size < keyword.size) continue
        for (i in 0..words.size - keyword.size) {
            if (keyword.indices.all { words[i + it] == keyword[it] }) return true
        }
    }
    return false
}

/**
 * Splits into lowercase latin/digit words. Any other char, `_`, `-` and camelCase
 * humps are boundaries, so `smsCode`, `otp_input` and `verifyCode` split cleanly
 * while `shipping` stays one word.
 */
private fun splitWords(text: String): List<String> {
    val words = ArrayList<String>()
    val current = StringBuilder()
    fun flush() {
        if (current.isNotEmpty()) words.add(current.toString().lowercase())
        current.setLength(0)
    }
    var prev = ' '
    for (c in text) {
        val alnum = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'
        if (!alnum) {
            flush()
        } else {
            if (c in 'A'..'Z' && prev in 'a'..'z') flush()
            current.append(c)
        }
        prev = c
    }
    flush()
    return words
}

/**
 * Which single hint to show, first match wins:
 * inline autofill in an OTP/MAYBE field, then the clipboard code in an OTP field,
 * then a clipboard code that [OtpCode.fitsUnlabeledField] in a MAYBE field. A NONE field gets none.
 */
internal fun otpHint(
    kind: OtpFieldKind,
    inlineCount: Int,
    clipCode: String?,
    fitsUnlabeled: Boolean,
): OtpHint {
    if (kind == OtpFieldKind.NONE) return OtpHint.NONE
    if (inlineCount > 0) return OtpHint.INLINE
    if (clipCode == null) return OtpHint.NONE
    return when (kind) {
        OtpFieldKind.OTP -> OtpHint.CLIP_OTP
        OtpFieldKind.MAYBE -> if (fitsUnlabeled) OtpHint.CLIP_OTP else OtpHint.NONE
        OtpFieldKind.NONE -> OtpHint.NONE
    }
}
