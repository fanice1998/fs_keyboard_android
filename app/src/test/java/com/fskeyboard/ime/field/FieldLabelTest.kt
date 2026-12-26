package com.fskeyboard.ime.field

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class FieldLabelTest {
    private fun check(expected: FieldLabel, vararg texts: String) {
        for (text in texts) assertEquals(text, expected, FieldLabels.classify(text))
    }

    @Test
    fun passwords() = check(
        FieldLabel.PASSWORD,
        "密碼", "请输入密码", "請輸入密碼（8 碼以上英數字）", "確認密碼", "登入密碼", "網路郵局密碼", "Wi-Fi 密碼",
        "Password", "Enter your password", "Confirm password", "Verify password", "newPassword", "et_pwd",
    )

    @Test
    fun codesThatAreSent() = check(
        FieldLabel.OTP,
        "驗證碼", "請輸入簡訊驗證碼", "Email 驗證碼", "一次性密碼", "動態密碼", "簡訊密碼", "確認碼", "PIN 碼", "PIN", "Enter PIN",
        "Verification code", "Email verification code", "One-time password", "6-digit code", "OTP", "sms_code",
        "verifyCode", "et_verify", "2FA code", "Enter your passcode",
    )

    @Test
    fun codesInAPicture() = check(FieldLabel.CAPTCHA, "圖形驗證碼", "請輸入圖片中的驗證碼", "Captcha", "captcha_code")

    @Test
    fun emailAddresses() = check(
        FieldLabel.EMAIL,
        "Email", "E-mail", "電子郵件", "電子信箱", "請輸入電子郵件地址", "信箱", "請輸入您的信箱", "Email address",
        "Verify your email", "name@example.com", "userEmail",
    )

    @Test
    fun numbers() = check(
        FieldLabel.CODE,
        "手機", "手機號碼", "請輸入手機號碼（必填）", "行動電話", "聯絡電話", "手機號碼或 Email", "身分證字號", "統一編號", "信用卡號",
        "手機條碼載具", "郵遞區號", "PIN code / 郵遞區號", "優惠碼", "會員編號", "電話（含區碼）", "手機／信箱", "Email or phone", "Phone, email, or username", "Phone number", "Phone", "Mobile number", "Mobile",
        "Card number", "ZIP code", "Security code", "Promo code", "CVV",
    )

    @Test
    fun namesTypedInEnglish() = check(
        FieldLabel.LATIN,
        "帳號", "請輸入帳號", "E-mail 帳號", "Username", "User name", "User ID", "使用者名稱（英文或數字）", "英文姓名",
    )

    /** The user's own keyboard must stay in all of these. */
    @Test
    fun everythingElse() = check(
        FieldLabel.NONE,
        "", " ", "姓名", "收件人姓名", "暱稱", "地址", "通訊地址", "備註", "公司名稱", "職稱", "輸入訊息", "說點什麼…", "留言",
        "搜尋", "搜尋信箱", "搜尋手機、電話", "搜尋或輸入網址", "Search email", "Search or type URL", "關鍵字",
        "郵件主旨", "電子郵件內容", "Email subject", "帳號名稱", "手機殼顏色", "手機型號", "電話訪談紀錄", "姓名／電話", "姓名或手機", "商品編號或名稱", "新增收件者：電話號碼或姓名", "Name or email", "密碼提示", "密碼問題的答案",
        "Password hint", "分享你的手機使用心得", "中英文姓名", "中英文皆可", "Pin a message", "One time gift note", "shipping_fee",
        "Full name", "Name", "Message", "Add a comment", "City", "Mobile app idea", "驗證", "身分", "信箱設定的說明",
        "忘記密碼的話，請跟我們聯絡，告訴我們你註冊時用的手機號碼和電子郵件，客服會幫你處理",
    )

    private fun info(type: Int = InputType.TYPE_CLASS_TEXT, block: EditorInfo.() -> Unit) =
        EditorInfo().apply {
            inputType = type
            block()
        }

    @Test
    fun theFirstTextThatSaysSomethingWins() {
        assertEquals(FieldLabel.EMAIL, FieldLabels.of(info { label = "Email" }))
        assertEquals(FieldLabel.EMAIL, FieldLabels.of(info { fieldName = "user_email" }))
        assertEquals(
            FieldLabel.PASSWORD,
            FieldLabels.of(info {
                hintText = "至少 8 個字"
                label = "密碼"
                fieldName = "email"
            }),
        )
    }

    @Test
    fun aLongerFieldASearchBoxAndADateAreNotRead() {
        val text = InputType.TYPE_CLASS_TEXT
        assertEquals(FieldLabel.NONE, FieldLabels.of(null))
        assertEquals(FieldLabel.NONE, FieldLabels.of(info(text or InputType.TYPE_TEXT_FLAG_MULTI_LINE) { hintText = "電話" }))
        assertEquals(FieldLabel.NONE, FieldLabels.of(info(InputType.TYPE_CLASS_DATETIME) { hintText = "電話" }))
        assertEquals(
            FieldLabel.NONE,
            FieldLabels.of(info {
                hintText = "電話"
                imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_FULLSCREEN
            }),
        )
    }

    /** The answer is kept for the field in use, and only for that one. */
    @Test
    fun aChangedFieldIsReadAgain() {
        val field = info { hintText = "密碼" }
        assertEquals(FieldLabel.PASSWORD, FieldLabels.of(field))
        assertEquals(FieldLabel.PASSWORD, FieldLabels.of(field))
        field.hintText = "姓名"
        assertEquals(FieldLabel.NONE, FieldLabels.of(field))
        field.hintText = "密碼"
        field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        assertEquals(FieldLabel.NONE, FieldLabels.of(field))
    }
}
