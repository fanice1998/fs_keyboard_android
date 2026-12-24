package com.fskeyboard.ime.otp

/**
 * A one-time passcode extracted from clipboard text (SMS, email, etc.).
 *
 * [code] is what to type into the field — 4 to 8 digits, no separators. A text field that
 * asks for a code can also get one with capital letters in it ("7K3QX9").
 * [source] is the original clipboard text the code was found in.
 * [foundAt] is when the text was copied (or first seen), so the UI
 * can expire the chip after [OTP_TTL_MILLIS].
 * [matchedKeyword] is the keyword that anchored the match ("驗證碼", "code", …),
 * or empty when the whole text was just the code.
 * [sensitive] is true when the app that copied the text marked it sensitive.
 * [fromMail] is true for a code read from a mail notification; its [source] is empty.
 */
internal data class OtpCode(
    val code: String,
    val source: String,
    val foundAt: Long,
    val matchedKeyword: String = "",
    val sensitive: Boolean = false,
    val fromMail: Boolean = false,
) {
    /**
     * Whether an unlabeled number field should offer this code. A keyword settles it. Bare
     * digits count when there are six, the usual length, or when the copying app marked them
     * sensitive. Other lengths are more often a year, a price, a phone or a company number.
     */
    val fitsUnlabeledField: Boolean
        get() = matchedKeyword.isNotEmpty() || code.length == OTP_USUAL_DIGITS || sensitive

    /** True when the chip should still be offered. */
    fun isFresh(now: Long = System.currentTimeMillis()): Boolean =
        now - foundAt <= OTP_TTL_MILLIS
}

/** How long an extracted code stays on the candidate row after copying. */
internal const val OTP_TTL_MILLIS = 5 * 60 * 1000L

/** Minimum and maximum digits a one-time passcode can have. */
internal const val OTP_MIN_DIGITS = 4
internal const val OTP_MAX_DIGITS = 8

/** The length nearly every service uses. */
internal const val OTP_USUAL_DIGITS = 6
