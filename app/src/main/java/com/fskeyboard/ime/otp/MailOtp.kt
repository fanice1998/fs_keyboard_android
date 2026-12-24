package com.fskeyboard.ime.otp

/**
 * Finds the code in the text of a mail notification: the subject and the first lines of the mail.
 *
 * A mail holds more numbers than a copied message does (dates, years, order numbers), and the
 * code can stand before the keyword ("482913 is your code"), so the rules differ from
 * [OtpExtractor]: a keyword is required, years and dates never count, and of several numbers the
 * one nearest to a keyword wins.
 */
internal object MailOtp {
    private val KEYWORDS = listOf(
        "驗證碼", "验证码", "認證碼", "认证码", "安全碼", "安全码", "確認碼", "确认码",
        "動態密碼", "动态密码", "一次性密碼", "一次性密码", "校驗碼", "校验码", "登入碼", "登录码",
        "verification", "one-time", "passcode", "code", "otp", "pin",
    )

    private val KEYWORD = Regex(
        KEYWORDS.joinToString("|", "(?<![a-z])(?:", ")(?![a-z])") { Regex.escape(it) },
        RegexOption.IGNORE_CASE,
    )

    /** Words that also stand before discounts and post codes. */
    private val WEAK_KEYWORDS = setOf("code", "pin")

    /** What a mail about signing in says somewhere. */
    private val SIGN_IN = Regex(
        "sign|log ?in|verif|confirm|secur|authenticat|account|登入|登录|驗證|验证|安全|帳號|帳戶|账号|账户",
        RegexOption.IGNORE_CASE,
    )

    /** Digits that are not part of a longer number, an amount, a decimal, a date, a link or a word. */
    private const val BEFORE = "(?<![0-9A-Za-z\$＄#/])(?<![0-9][.,: -])(?:[A-Z]{1,3}-)?"
    private const val AFTER = "(?![0-9A-Za-z元塊%/]|[.,:-][0-9]| [0-9]{3}|…|\\.\\.\\.)"
    private val DIGITS = Regex("$BEFORE([0-9]{4,8})$AFTER")
    private val SPLIT_DIGITS = Regex("$BEFORE([0-9]{3}[ -][0-9]{3})$AFTER")
    private val WITH_LETTERS =
        Regex("(?<![A-Za-z0-9#/-])((?=[A-Z0-9]*[A-Z])(?=[A-Z0-9]*[0-9])[A-Z0-9]{5,8})(?![A-Za-z0-9/-]|…)")

    private val YEAR = Regex("(?:19|20)[0-9]{2}")
    private val DATE = Regex("20[0-9]{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12][0-9]|3[01])")

    /** The code in [text], or null. [receivedAt] is when the mail came. The text itself is not kept. */
    fun find(text: String?, receivedAt: Long): OtpCode? {
        if (text.isNullOrBlank()) return null
        val head = text.take(MAX_CHARS)
        val keywords = KEYWORD.findAll(head).toList()
        if (keywords.isEmpty()) return null
        val digits = (DIGITS.findAll(head) + SPLIT_DIGITS.findAll(head)).mapNotNull { it.groups[1] }
            .filterNot { YEAR.matches(it.value) || DATE.matches(it.value) }.toList()
        val found = nearest(digits, keywords) ?: withLetters(head, keywords) ?: return null
        val code = found.first.value.filter { it.isLetterOrDigit() }
        return OtpCode(code, source = "", foundAt = receivedAt, matchedKeyword = found.second.value.lowercase(), fromMail = true)
    }

    /** "Use code SAVE20" is a discount, so a plain "code" has to come in a mail about signing in. */
    private fun withLetters(head: String, keywords: List<MatchResult>): Pair<MatchGroup, MatchResult>? {
        val sure = if (SIGN_IN.containsMatchIn(head)) keywords else keywords.filter { it.value.lowercase() !in WEAK_KEYWORDS }
        return nearest(WITH_LETTERS.findAll(head).mapNotNull { it.groups[1] }.toList(), sure)
    }

    private fun nearest(codes: List<MatchGroup>, keywords: List<MatchResult>): Pair<MatchGroup, MatchResult>? =
        codes.flatMap { code -> keywords.map { code to it } }.minByOrNull { (code, keyword) -> gap(code.range, keyword.range) }

    private fun gap(code: IntRange, keyword: IntRange): Int =
        if (code.first > keyword.last) code.first - keyword.last else keyword.first - code.last

    private const val MAX_CHARS = 2_000
}

/**
 * The last code read from a mail notification. It lives in this process only: never written to a
 * file, a log or the network. Main thread only.
 */
internal class MailOtpBox {
    /** Tells the keyboard that the code changed. */
    var onChange: (() -> Unit)? = null

    private var key: String? = null
    private var code: OtpCode? = null
    private var used = false

    /** A mail app posts the same notification again when anything in it changes; that is not a new code. */
    fun put(key: String, found: OtpCode) {
        val last = code
        if (last != null && key == this.key && last.code == found.code) return
        if (last != null && found.foundAt < last.foundAt) return
        this.key = key
        code = found
        used = false
        onChange?.invoke()
    }

    fun current(now: Long = System.currentTimeMillis()): OtpCode? {
        val last = code ?: return null
        if (!last.isFresh(now)) {
            clear()
            return null
        }
        return last.takeUnless { used }
    }

    fun markUsed() {
        used = true
    }

    fun clear() {
        key = null
        code = null
        used = false
    }

    companion object {
        val shared = MailOtpBox()
    }
}
