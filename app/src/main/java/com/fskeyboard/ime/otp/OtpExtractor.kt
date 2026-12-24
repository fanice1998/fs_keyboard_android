package com.fskeyboard.ime.otp

/**
 * Extracts a one-time passcode from clipboard text.
 *
 * CONTRACT (tested in OtpExtractorTest):
 *
 * `extractOtp(text, foundAt)` returns an [OtpCode] when [text] contains something that
 * looks like an OTP, or null otherwise. Rules:
 *
 * 1. Keyword-anchored match wins. Keywords (case-insensitive, zh + en):
 *    驗證碼, 验证码, 动态密码, 動態密碼, 校验码, 校驗碼, 密碼, 密码,
 *    one-time, otp, code, passcode, pin.
 *    After a keyword (optionally followed by non-digit chars like 「是」「is」「：」),
 *    the first standalone run of [OTP_MIN_DIGITS]..[OTP_MAX_DIGITS] digits is the code.
 *    A run that looks like an amount is skipped: directly preceded by `$`, `NT$` or `＄`,
 *    or directly followed by `元` or `塊`.
 *
 * 2. Without a keyword, the text counts only when the whole text, trimmed, is the
 *    digits: one run, or two runs split by a single space ("482 913" is 482913),
 *    [OTP_MIN_DIGITS]..[OTP_MAX_DIGITS] digits in total. Any other text without a
 *    keyword (amounts, order numbers, a number inside a sentence) is not an OTP.
 *
 * 3. Never return a run longer than [OTP_MAX_DIGITS] or shorter than [OTP_MIN_DIGITS].
 *    Runs of 9+ digits are not OTPs (likely IDs/amounts).
 *
 *    A run inside a token of capitals and digits ("AB1234") is part of a code with letters,
 *    so its digits alone are never returned.
 *
 * 4. With `letters`, for a text field that asks for a code: when there is no digits code, a
 *    token of 4..8 capitals and digits, holding both, is the code. It has to be the whole
 *    text, or the only such token after a keyword.
 *
 * 5. [OtpCode.source] is the full input [text]; [OtpCode.foundAt] is the given
 *    [extractOtp] `foundAt` (when the text was copied); [OtpCode.matchedKeyword]
 *    is the keyword that anchored the match, or "" for a digits-only text.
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

    /** 4..8 capitals and digits, at least one of each, not glued to other letters or digits. */
    private val MIXED_TOKEN =
        Regex("(?<![A-Za-z0-9])(?=[A-Z0-9]*[A-Z])(?=[A-Z0-9]*[0-9])[A-Z0-9]{4,8}(?![A-Za-z0-9])")

    private data class DigitRun(val start: Int, val digits: String)

    private data class KeywordHit(val keyword: String, val index: Int)

    /**
     * [lenient] is for a field known to be an OTP field: besides the strict rules, a text
     * holding exactly one standalone 4..8 digit run counts too (matchedKeyword is "").
     * [letters] adds rule 4.
     */
    fun extractOtp(
        text: String?,
        foundAt: Long = System.currentTimeMillis(),
        lenient: Boolean = false,
        letters: Boolean = false,
    ): OtpCode? {
        if (text.isNullOrBlank()) return null
        val lowered = text.lowercase()

        // Rule 1: keyword-anchored match wins; without a valid run after the
        // keyword there is no OTP (rule 2 only applies when no keyword exists).
        val hit = earliestKeyword(lowered)
        if (hit != null) {
            val run = firstValidRun(text, hit.index + hit.keyword.length)
            if (run != null) return OtpCode(run.digits, text, foundAt, hit.keyword)
            val mixed = if (letters) MIXED_TOKEN.findAll(text, hit.index + hit.keyword.length).singleOrNull() else null
            if (mixed != null) return OtpCode(mixed.value, text, foundAt, hit.keyword)
            return if (lenient) soleRun(text, foundAt) else null
        }

        // Rule 2: the whole text is the digits.
        val digits = wholeTextDigits(text.trim())
        if (digits != null) return OtpCode(digits, text, foundAt, "")
        if (letters && MIXED_TOKEN.matches(text.trim())) return OtpCode(text.trim(), text, foundAt, "")
        return if (lenient) soleRun(text, foundAt) else null
    }

    /** The only standalone 4..8 digit run in [text], else null (two or more is ambiguous). */
    private fun soleRun(text: String, foundAt: Long): OtpCode? {
        var found: DigitRun? = null
        var i = 0
        while (i < text.length) {
            if (!isDigit(text[i])) {
                i++
                continue
            }
            var end = i
            while (end < text.length && isDigit(text[end])) end++
            if (end - i in OTP_MIN_DIGITS..OTP_MAX_DIGITS && isStandalone(text, i, end) &&
                !looksLikeAmount(text, i, end) && !insideMixedToken(text, i)
            ) {
                if (found != null) return null
                found = DigitRun(i, text.substring(i, end))
            }
            i = end
        }
        return found?.let { OtpCode(it.digits, text, foundAt, "") }
    }

    /** "482913" or "482 913" (one space) with 4..8 digits in total, else null. */
    private fun wholeTextDigits(trimmed: String): String? {
        if (trimmed.isEmpty()) return null
        var spaces = 0
        for (c in trimmed) {
            if (c == ' ') spaces++ else if (!isDigit(c)) return null
        }
        if (spaces > 1) return null
        if (spaces == 1 && (trimmed.first() == ' ' || trimmed.last() == ' ')) return null
        val digits = trimmed.replace(" ", "")
        return digits.takeIf { it.length in OTP_MIN_DIGITS..OTP_MAX_DIGITS }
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
            if (end - i in OTP_MIN_DIGITS..OTP_MAX_DIGITS && isStandalone(text, i, end) &&
                !looksLikeAmount(text, i, end) && !insideMixedToken(text, i, from)
            ) {
                return DigitRun(i, text.substring(i, end))
            }
            i = end
        }
        return null
    }

    /** Directly after `$` / `NT$` / `＄`, or directly before `元` / `塊`. */
    private fun looksLikeAmount(text: String, start: Int, end: Int): Boolean {
        if (start > 0 && (text[start - 1] == '$' || text[start - 1] == '＄')) return true
        if (end < text.length && (text[end] == '元' || text[end] == '塊')) return true
        return false
    }

    /** Whether [index] is in a mixed token that starts at or after [from], so "PIN1234" is still 1234. */
    private fun insideMixedToken(text: String, index: Int, from: Int = 0): Boolean =
        MIXED_TOKEN.findAll(text, from).any { index in it.range }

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

    private fun isDigit(c: Char): Boolean = c in '0'..'9'

    private fun isSeparator(c: Char): Boolean =
        c == ' ' || c == '\t' || c == '-' || c == '－' || c == '–' || c == '—'
}
