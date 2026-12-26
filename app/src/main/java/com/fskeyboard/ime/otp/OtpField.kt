package com.fskeyboard.ime.otp

import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.fskeyboard.ime.field.FieldLabel
import com.fskeyboard.ime.field.FieldLabels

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

/** Reads [info] once; call it from onStartInput and keep the result. */
internal fun otpFieldKind(info: EditorInfo?): OtpFieldKind {
    if (info == null) return OtpFieldKind.NONE
    val label = FieldLabels.of(info)
    if (label == FieldLabel.OTP) return OtpFieldKind.OTP
    // The code in a picture comes in no message.
    if (label == FieldLabel.CAPTCHA) return OtpFieldKind.NONE
    val type = info.inputType
    val cls = type and InputType.TYPE_MASK_CLASS
    if (cls == InputType.TYPE_CLASS_NUMBER &&
        (type and InputType.TYPE_MASK_VARIATION) == InputType.TYPE_NUMBER_VARIATION_PASSWORD
    ) {
        // 提款卡密碼 says it is a password. Only a code that is surely one is offered there.
        return if (label == FieldLabel.PASSWORD) OtpFieldKind.MAYBE else OtpFieldKind.OTP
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
    if (FieldLabels.of(info) in listOf(FieldLabel.PASSWORD, FieldLabel.CAPTCHA, FieldLabel.EMAIL)) return false
    val type = info.inputType
    if (type and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0) return false
    val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
    if (action == EditorInfo.IME_ACTION_SEARCH || action == EditorInfo.IME_ACTION_SEND) return false
    return when (type and InputType.TYPE_MASK_VARIATION) {
        InputType.TYPE_TEXT_VARIATION_NORMAL, InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT -> true
        else -> false
    }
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
