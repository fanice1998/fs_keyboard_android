package com.fskeyboard.ime.otp

/**
 * Extracts a one-time passcode from clipboard text.
 *
 * CONTRACT (implemented by sub-agent A, tested in OtpExtractorTest):
 *
 * `extractOtp(text)` returns an [OtpCode] when [text] contains something that
 * looks like an OTP, or null otherwise. Rules:
 *
 * 1. Keyword-anchored match wins. Keywords (case-insensitive, zh + en):
 *    驗證碼, 验证码, 动态密码, 動態密碼, 校验码, 校驗碼, 密碼, 密码,
 *    one-time, otp, code, passcode, pin.
 *    After a keyword (optionally followed by non-digit chars like 「是」「is」「：」),
 *    the first standalone run of [OTP_MIN_DIGITS]..[OTP_MAX_DIGITS] digits is the code.
 *
 * 2. Without a keyword, a standalone digit run of 4..8 digits whose boundaries are
 *    not digits (so phone numbers like 0912-345-678 → "0912" is only 4 digits but
 *    is followed by "-" which is not a digit, so it WOULD match — to avoid this,
 *    reject runs that are part of a longer hyphen/space-separated number group,
 *    i.e. if the char before or after the run (ignoring spaces/hyphens) is a digit,
 *    skip). Among multiple standalone runs, prefer: 6 digits > 4 digits > 8 digits,
 *    then the earliest.
 *
 * 3. Never return a run longer than [OTP_MAX_DIGITS] or shorter than [OTP_MIN_DIGITS].
 *    Runs of 9+ digits are not OTPs (likely IDs/amounts).
 *
 * 4. [OtpCode.source] is the full input [text]; [foundAt] is now; [matchedKeyword]
 *    is the keyword that anchored the match, or "" for a standalone run.
 */
internal object OtpExtractor {

    /** Keywords that anchor an OTP match, matched case-insensitively. */
    private val KEYWORDS = listOf(
        "驗證碼", "验证码",
        "動態密碼", "动态密码",
        "校驗碼", "校验码",
        "密碼", "密码",
        "one-time", "otp", "passcode", "code", "pin",
    )

    private data class DigitRun(val start: Int, val digits: String)

    private data class KeywordHit(val keyword: String, val index: Int)

    fun extractOtp(text: String?): OtpCode? {
        if (text.isNullOrBlank()) return null
        val lowered = text.lowercase()

        // Rule 1: keyword-anchored match wins; without a valid run after the
        // keyword there is no OTP (rule 2 only applies when no keyword exists).
        val hit = earliestKeyword(lowered)
        if (hit != null) {
            val run = firstValidRun(text, hit.index + hit.keyword.length)
            return run?.let { OtpCode(it.digits, text, System.currentTimeMillis(), hit.keyword) }
        }

        // Rule 2: standalone runs only; 6 digits > 4 > 8, then earliest.
        val best = allValidRuns(text, 0)
            .minWithOrNull(compareBy({ run -> lengthRank(run.digits.length) }, { run -> run.start }))
        return best?.let { OtpCode(it.digits, text, System.currentTimeMillis(), "") }
    }

    /** Earliest keyword occurrence in [lowered]; ties broken by the longest keyword. */
    private fun earliestKeyword(lowered: String): KeywordHit? {
        var best: KeywordHit? = null
        for (keyword in KEYWORDS) {
            var from = 0
            while (true) {
                val index = lowered.indexOf(keyword, from)
                if (index < 0) break
                from = index + 1
                if (!hasLetterBoundary(lowered, index, keyword.length)) continue
                val current = best
                if (current == null || index < current.index ||
                    (index == current.index && keyword.length > current.keyword.length)
                ) {
                    best = KeywordHit(keyword, index)
                }
            }
        }
        return best
    }

    /** Latin keywords must not be glued to other latin letters ("pin" inside "shopping"). */
    private fun hasLetterBoundary(lowered: String, index: Int, length: Int): Boolean {
        val before = index - 1
        if (before >= 0 && lowered[before] in 'a'..'z') return false
        val after = index + length
        if (after < lowered.length && lowered[after] in 'a'..'z') return false
        return true
    }

    /** First standalone 4..8 digit run at or after [from], or null. */
    private fun firstValidRun(text: String, from: Int): DigitRun? {
        var i = from.coerceAtLeast(0)
        while (i < text.length) {
            if (!isDigit(text[i])) {
                i++
                continue
            }
            var end = i
            while (end < text.length && isDigit(text[end])) end++
            if (end - i in OTP_MIN_DIGITS..OTP_MAX_DIGITS && isStandalone(text, i, end)) {
                return DigitRun(i, text.substring(i, end))
            }
            i = end
        }
        return null
    }

    /** All standalone 4..8 digit runs at or after [from]. */
    private fun allValidRuns(text: String, from: Int): List<DigitRun> {
        val runs = mutableListOf<DigitRun>()
        var i = from.coerceAtLeast(0)
        while (i < text.length) {
            if (!isDigit(text[i])) {
                i++
                continue
            }
            var end = i
            while (end < text.length && isDigit(text[end])) end++
            if (end - i in OTP_MIN_DIGITS..OTP_MAX_DIGITS && isStandalone(text, i, end)) {
                runs += DigitRun(i, text.substring(i, end))
            }
            i = end
        }
        return runs
    }

    /**
     * A run is standalone when, ignoring spaces/hyphens on both sides, the next
     * char is not a digit — this rejects fragments of longer number groups such
     * as the phone number 0912-345-678.
     */
    private fun isStandalone(text: String, start: Int, end: Int): Boolean {
        var k = start - 1
        while (k >= 0 && isSeparator(text[k])) k--
        if (k >= 0 && isDigit(text[k])) return false
        k = end
        while (k < text.length && isSeparator(text[k])) k++
        if (k < text.length && isDigit(text[k])) return false
        return true
    }

    /** Preference among multiple standalone runs: 6 digits > 4 digits > 8 digits > rest. */
    private fun lengthRank(length: Int): Int = when (length) {
        6 -> 0
        4 -> 1
        8 -> 2
        else -> 3
    }

    private fun isDigit(c: Char): Boolean = c in '0'..'9'

    private fun isSeparator(c: Char): Boolean =
        c == ' ' || c == '\t' || c == '-' || c == '－' || c == '–' || c == '—'
}
