package com.fskeyboard.ime.otp

/**
 * A one-time passcode extracted from clipboard text (SMS, email, etc.).
 *
 * [code] is the digits to type into the field — 4 to 8 digits, no separators.
 * [source] is the original clipboard text the code was found in.
 * [foundAt] is `System.currentTimeMillis()` when it was extracted, so the UI
 * can expire the chip after [OTP_TTL_MILLIS].
 * [matchedKeyword] is the keyword that anchored the match ("驗證碼", "code", …),
 * or empty when the code was found as a standalone digit run.
 */
internal data class OtpCode(
    val code: String,
    val source: String,
    val foundAt: Long,
    val matchedKeyword: String = "",
) {
    /** True when the chip should still be offered. */
    fun isFresh(now: Long = System.currentTimeMillis()): Boolean =
        now - foundAt <= OTP_TTL_MILLIS
}

/** How long an extracted code stays on the candidate row after copying. */
internal const val OTP_TTL_MILLIS = 5 * 60 * 1000L

/** Minimum and maximum digits a one-time passcode can have. */
internal const val OTP_MIN_DIGITS = 4
internal const val OTP_MAX_DIGITS = 8
