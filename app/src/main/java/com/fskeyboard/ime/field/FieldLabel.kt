package com.fskeyboard.ime.field

import android.text.InputType
import android.view.inputmethod.EditorInfo

/** What the words shown in or beside a field say it is for. */
internal enum class FieldLabel {
    PASSWORD,

    /** A code sent to the user by text message, mail or an app. */
    OTP,

    /** Letters to copy from a picture. No message brings this code. */
    CAPTCHA,

    /** An email address and nothing else. */
    EMAIL,

    /** Digits, or digits with a few letters: a phone, ID, card or invoice number, a coupon. */
    CODE,

    /** An account name, or a field that asks for English. */
    LATIN,

    /** Nothing that decides anything. The user's own keyboard stays. */
    NONE,
}

/**
 * Reads the label once per field. Many apps leave the input type at plain text and say what they want
 * only in the hint. A web page, and an app made with Compose or Flutter, sends no hint at all, so for
 * those the input type is everything there is.
 *
 * The input type is stronger than the words, and callers ask it first. A label only matters in a short
 * one-line field: a search box, a chat and a note are written in the user's own language whatever the
 * hint mentions. When the words are not clear the answer is [FieldLabel.NONE], because opening the wrong
 * keyboard in a field that worked before is worse than one more tap in a field that did not.
 */
internal object FieldLabels {
    private class Read(info: EditorInfo) {
        val hint: CharSequence? = info.hintText
        val label: CharSequence? = info.label
        val name: String? = info.fieldName
        val inputType = info.inputType
        val imeOptions = info.imeOptions
        val result = read(info)

        fun isOf(info: EditorInfo) = hint === info.hintText && label === info.label && name === info.fieldName &&
            inputType == info.inputType && imeOptions == info.imeOptions
    }

    /** The field in use is asked about at every key and every touch. */
    @Volatile
    private var last: Read? = null

    fun of(info: EditorInfo?): FieldLabel {
        if (info == null) return FieldLabel.NONE
        last?.let { if (it.isOf(info)) return it.result }
        return Read(info).also { last = it }.result
    }

    /** The words themselves, to tell two fields of one screen apart. Empty when the app gives none. */
    fun textOf(info: EditorInfo): String =
        listOf(info.hintText, info.label, info.fieldName).joinToString("\n") { it?.take(MAX_TEXT) ?: "" }.trim()

    private fun read(info: EditorInfo): FieldLabel {
        val type = info.inputType
        when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> {
                if (type and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0) return FieldLabel.NONE
                if (info.imeOptions and EditorInfo.IME_MASK_ACTION == EditorInfo.IME_ACTION_SEARCH) return FieldLabel.NONE
            }
            InputType.TYPE_CLASS_DATETIME -> return FieldLabel.NONE
        }
        // The first text that says something wins. A hint is what the user sees.
        for (text in listOf(info.hintText, info.label, info.fieldName)) {
            val found = classify(text?.toString() ?: continue)
            if (found != FieldLabel.NONE) return found
        }
        return FieldLabel.NONE
    }

    fun classify(text: String): FieldLabel {
        val shown = text.trim()
        if (shown.isEmpty() || shown.length > MAX_TEXT) return FieldLabel.NONE
        val words = splitWords(shown)
        if (words.size > MAX_WORDS || shown.count(::isHan) > MAX_HAN) return FieldLabel.NONE
        if (SEARCH.any { it in shown } || "search" in words) return FieldLabel.NONE

        if (CAPTCHA.any { it in shown } || "captcha" in words) return FieldLabel.CAPTCHA
        // 一次性密碼 and "one-time password" are codes. "Verify password" is a password.
        if (OTP.any { it in shown } || words.any { it in OTP_WORDS } || OTP_RUNS.any { words.hasRun(it) }) return FieldLabel.OTP
        if (isPassword(shown, words)) return FieldLabel.PASSWORD
        if (asksForCode(shown, words)) return FieldLabel.OTP
        if (ADDRESS.matches(shown)) return FieldLabel.EMAIL

        // 英文姓名 is typed in English although 姓名 is not.
        if (ENGLISH.any { it in shown } && MIXED.none { it in shown }) return FieldLabel.LATIN
        val parts = parts(shown)
        val account = parts.any { part -> ACCOUNT.any(part::endsWith) } ||
            words.hasRun("username") || words.hasRun("user", "name") || words.hasRun("user", "id") || words.hasRun("userid")
        if (FREE_TEXT.any { it in shown } || !account && words.any { it in FREE_WORDS }) return FieldLabel.NONE

        val code = CODE.any { it in shown } || parts.any { it in CODE_ALONE || CODE_ENDS.any(it::endsWith) } ||
            CODE_WORDS.any { words.hasRun(it) } ||
            words.size == 1 && words[0] in CODE_WORDS_ALONE
        val email = EMAIL.any { it in shown } || parts.any { it in EMAIL_ALONE } || words.hasRun("email") ||
            words.hasRun("e", "mail")
        return when {
            // 手機號碼或 Email takes both, so no mail domains are offered after the first digits.
            code -> FieldLabel.CODE
            email && !account -> FieldLabel.EMAIL
            account || email -> FieldLabel.LATIN
            else -> FieldLabel.NONE
        }
    }

    private fun isPassword(shown: String, words: List<String>): Boolean {
        if (PASSWORD_QUESTION.any { it in shown } || words.hasRun("password", "hint")) return false
        return "密碼" in shown || "密码" in shown || words.any { it in PASSWORD_WORDS }
    }

    /** Words that mean a code only in some company. */
    private fun asksForCode(shown: String, words: List<String>): Boolean {
        if ("email" in words && "code" !in words) return false
        if ("verification" in words) return true
        // "Verify your email" is no code. "verifyCode" and a field that is only called "verify" are.
        if ("verify" in words) return "code" in words || words.all { it == "verify" || it in FIELD_WORDS }
        // A postal code is a PIN code in India, and "Pin a message" pins it.
        val pin = words.indexOf("pin")
        if (pin < 0 || POSTAL.any { it in shown } || words.any { it in POSTAL_WORDS }) return false
        val next = words.getOrNull(pin + 1)
        return next == null && words.size <= 4 || next == "code" || next == "number" || next in FIELD_WORDS
    }

    private fun isHan(c: Char) = c in '\u4e00'..'\u9fff'

    /** 請輸入手機號碼（必填） gives 手機號碼 and 必填. 手機／Email gives both. */
    private fun parts(shown: String): List<String> = shown.split(BREAKS).map { part ->
        LEAD_IN.fold(part.trim().lowercase()) { rest, lead -> rest.removePrefix(lead).trim() }
    }.filter { it.isNotEmpty() }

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
            if (c !in 'a'..'z' && c !in 'A'..'Z' && c !in '0'..'9') {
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

    private fun List<String>.hasRun(vararg run: String) = hasRun(run.asList())

    private fun List<String>.hasRun(run: List<String>): Boolean =
        (0..size - run.size).any { at -> run.indices.all { this[at + it] == run[it] } }

    private const val MAX_TEXT = 60
    private const val MAX_HAN = 24
    private const val MAX_WORDS = 8

    private val BREAKS = Regex("""[\s,;:/|*()\[\]，、。；：／｜＊（）【】「」]+|或|及|與|和""")
    private val LEAD_IN = listOf("請", "请", "輸入", "输入", "填寫", "填写", "您的", "你的")
    private val ADDRESS = Regex("""\S+@\S+\.\S+""")

    private val SEARCH = listOf("搜尋", "搜索")
    private val CAPTCHA = listOf(
        "圖形驗證", "图形验证", "圖片驗證", "图片验证", "圖像驗證", "图像验证", "圖中", "图中", "圖片中", "图片中",
    )
    private val OTP = listOf(
        "驗證碼", "验证码", "認證碼", "认证码", "確認碼", "确认码", "動態密碼", "动态密码", "動態碼", "动态码",
        "一次性密碼", "一次性密码", "簡訊密碼", "短信密码", "簡訊碼", "短信码", "校驗碼", "校验码",
    )
    private val OTP_WORDS = setOf("otp", "onetime", "passcode", "smscode", "2fa")
    private val OTP_RUNS = listOf(
        listOf("one", "time", "code"),
        listOf("one", "time", "password"),
        listOf("one", "time", "pin"),
        listOf("sms", "code"),
        listOf("digit", "code"),
        listOf("login", "code"),
        listOf("auth", "code"),
        listOf("authentication", "code"),
    )
    private val FIELD_WORDS = setOf("et", "edit", "input", "text", "txt", "field", "box", "sms", "phone")
    private val POSTAL = listOf("郵遞", "邮政", "郵政")
    private val POSTAL_WORDS = setOf("postal", "zip", "postcode")

    private val PASSWORD_QUESTION = listOf("密碼提示", "密码提示", "密碼問題", "密码问题")
    private val PASSWORD_WORDS = setOf("password", "passwd", "pwd", "passphrase")

    private val ENGLISH = listOf("英文", "英數", "英数")
    private val MIXED = listOf("中英", "中文", "中、英")

    /** Words of a field that takes the user's own language, whatever else it names. */
    private val FREE_TEXT = listOf(
        "姓名", "名稱", "名称", "名字", "暱稱", "昵称", "關鍵字", "关键字", "備註", "备注", "留言", "訊息", "讯息",
        "消息", "內容", "内容", "心得", "主旨", "主題", "主题", "標題", "标题", "說明", "说明",
    )
    private val FREE_WORDS = setOf(
        "name", "subject", "message", "body", "note", "notes", "comment", "comments", "title", "keyword", "keywords",
        "description",
    )

    private val EMAIL = listOf("電子郵件", "电子邮件", "電子信箱", "電子郵箱", "电子邮箱", "電郵", "电邮")
    private val EMAIL_ALONE = setOf("信箱", "郵箱", "邮箱", "郵件信箱", "郵件地址", "mail")
    private val ACCOUNT = listOf("帳號", "账号", "帐号", "帳戶", "账户", "賬號")

    private val CODE = listOf(
        "手機號", "手机号", "行動電話", "身分證", "身份證", "身份证", "統一編號", "統編", "居留證", "卡號", "卡号",
        "郵遞區號", "邮编", "優惠碼", "优惠码", "折扣碼", "折扣码", "推薦碼", "推荐码", "邀請碼", "邀请码",
        "兌換碼", "兑换码", "授權碼", "授权码", "安全碼", "安全码", "檢查碼", "末三碼",
    )

    /** 聯絡電話 is a number, 電話訪談紀錄 is not. */
    private val CODE_ENDS = listOf(
        "電話", "电话", "門號", "市話", "傳真", "號碼", "号码", "編號", "编号", "代碼", "代码", "條碼", "条码",
        "載具", "序號", "序号", "學號",
    )
    private val CODE_ALONE = setOf("手機", "手机", "車牌", "车牌")
    private val CODE_WORDS = listOf(
        listOf("phone"), listOf("telephone"), listOf("cellphone"), listOf("mobile", "number"), listOf("mobile", "no"),
        listOf("card", "number"), listOf("card", "no"), listOf("id", "number"), listOf("passport", "number"),
        listOf("passport", "no"), listOf("account", "number"), listOf("tracking", "number"), listOf("serial", "number"),
        listOf("order", "number"), listOf("zip", "code"), listOf("postal", "code"), listOf("postcode"),
        listOf("security", "code"), listOf("promo", "code"), listOf("coupon", "code"),
        listOf("discount", "code"), listOf("referral", "code"), listOf("invite", "code"), listOf("cvv"), listOf("cvc"),
    )
    private val CODE_WORDS_ALONE = setOf("mobile", "tel", "fax", "zip")
}
