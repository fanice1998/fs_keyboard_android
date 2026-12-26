package com.fskeyboard.ime.otp

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class OtpFieldTest {
    private fun info(type: Int = InputType.TYPE_CLASS_TEXT, block: EditorInfo.() -> Unit = {}) =
        EditorInfo().apply {
            inputType = type
            block()
        }

    @Test
    fun keywordsInHintLabelOrFieldNameMeanOtp() {
        assertEquals(OtpFieldKind.OTP, otpFieldKind(info { hintText = "請輸入驗證碼" }))
        assertEquals(OtpFieldKind.OTP, otpFieldKind(info { label = "OTP" }))
        assertEquals(OtpFieldKind.OTP, otpFieldKind(info { fieldName = "sms_code" }))
        assertEquals(OtpFieldKind.OTP, otpFieldKind(info { fieldName = "verifyCode" }))
        assertEquals(OtpFieldKind.OTP, otpFieldKind(info { fieldName = "otp_input" }))
        assertEquals(OtpFieldKind.OTP, otpFieldKind(info { fieldName = "smsCode" }))
    }

    @Test
    fun latinKeywordsNeedWordBoundaries() {
        assertEquals(
            OtpFieldKind.MAYBE,
            otpFieldKind(info(InputType.TYPE_CLASS_NUMBER) { fieldName = "shipping_fee" }),
        )
    }

    @Test
    fun aPasswordAPictureCodeAndAnAddressAreNoOtp() {
        val password = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        assertEquals(OtpFieldKind.NONE, otpFieldKind(info(password) { hintText = "Verify password" }))
        assertEquals(OtpFieldKind.NONE, otpFieldKind(info { hintText = "Verify your email" }))
        assertEquals(OtpFieldKind.NONE, otpFieldKind(info { hintText = "圖形驗證碼" }))
        assertEquals(OtpFieldKind.NONE, otpFieldKind(info(InputType.TYPE_CLASS_NUMBER) { hintText = "圖形驗證碼" }))
        val pin = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        assertEquals(OtpFieldKind.MAYBE, otpFieldKind(info(pin) { hintText = "提款卡密碼" }))
        assertEquals(OtpFieldKind.OTP, otpFieldKind(info(pin) { hintText = "簡訊密碼" }))
        for (hint in listOf("密碼", "圖形驗證碼", "Email")) assertEquals(hint, false, mayTakeMailCode(info { hintText = hint }))
    }

    @Test
    fun numericPasswordMeansOtp() {
        val type = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        assertEquals(OtpFieldKind.OTP, otpFieldKind(info(type)))
    }

    @Test
    fun unlabeledNumberAndPhoneAreMaybeAndTextIsNone() {
        assertEquals(OtpFieldKind.MAYBE, otpFieldKind(info(InputType.TYPE_CLASS_NUMBER)))
        assertEquals(OtpFieldKind.MAYBE, otpFieldKind(info(InputType.TYPE_CLASS_PHONE)))
        assertEquals(OtpFieldKind.NONE, otpFieldKind(info()))
        assertEquals(OtpFieldKind.NONE, otpFieldKind(null))
    }

    @Test
    fun hintFollowsTheRulesInOrder() {
        // 1. inline wins in OTP and MAYBE fields, even with a clipboard code.
        assertEquals(OtpHint.INLINE, otpHint(OtpFieldKind.OTP, 1, "482913", true))
        assertEquals(OtpHint.INLINE, otpHint(OtpFieldKind.MAYBE, 2, null, false))
        // 2. OTP field: clipboard code, keyword or not.
        assertEquals(OtpHint.CLIP_OTP, otpHint(OtpFieldKind.OTP, 0, "482913", false))
        assertEquals(OtpHint.NONE, otpHint(OtpFieldKind.OTP, 0, null, false))
        // 3. MAYBE field: only a code that fits an unlabeled field.
        assertEquals(OtpHint.CLIP_OTP, otpHint(OtpFieldKind.MAYBE, 0, "482913", true))
        assertEquals(OtpHint.NONE, otpHint(OtpFieldKind.MAYBE, 0, "2024", false))
        // 4. NONE field: never.
        assertEquals(OtpHint.NONE, otpHint(OtpFieldKind.NONE, 0, "482913", true))
        assertEquals(OtpHint.NONE, otpHint(OtpFieldKind.NONE, 3, "482913", true))
    }

    @Test
    fun anUnlabeledFieldTakesAKeywordCodeSixDigitsOrASensitiveClip() {
        fun fits(text: String, sensitive: Boolean = false) =
            OtpExtractor.extractOtp(text, 0L)!!.copy(sensitive = sensitive).fitsUnlabeledField
        assertEquals(true, fits("482913"))
        assertEquals(true, fits("482 913"))
        assertEquals(true, fits("驗證碼 4829"))
        // A year, a price, a landline or company number, a date.
        for (other in listOf("2024", "5000", "23456789", "20241224")) {
            assertEquals(other, false, fits(other))
            assertEquals(other, true, fits(other, sensitive = true))
        }
    }

    @Test
    fun onlyATextFieldTakesLetters() {
        assertEquals(true, takesLetters(info()))
        assertEquals(false, takesLetters(info(InputType.TYPE_CLASS_NUMBER)))
        assertEquals(false, takesLetters(info(InputType.TYPE_CLASS_PHONE)))
        assertEquals(false, takesLetters(null))
    }

    @Test
    fun aMailCodeGoesInAPlainOneLineField() {
        val text = InputType.TYPE_CLASS_TEXT
        assertEquals(true, mayTakeMailCode(info()))
        assertEquals(true, mayTakeMailCode(info(text or InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT)))
        // A chat, a password, an address, a search and a number field.
        assertEquals(false, mayTakeMailCode(info(text or InputType.TYPE_TEXT_FLAG_MULTI_LINE)))
        assertEquals(false, mayTakeMailCode(info(text or InputType.TYPE_TEXT_VARIATION_PASSWORD)))
        assertEquals(false, mayTakeMailCode(info(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)))
        assertEquals(false, mayTakeMailCode(info(text or InputType.TYPE_TEXT_VARIATION_URI)))
        assertEquals(false, mayTakeMailCode(info { imeOptions = EditorInfo.IME_ACTION_SEARCH }))
        assertEquals(false, mayTakeMailCode(info(InputType.TYPE_CLASS_NUMBER)))
        assertEquals(false, mayTakeMailCode(null))
    }

    @Test
    fun lenientExtractionTakesOnlyASingleRun() {
        assertEquals("482913", OtpExtractor.extractOtp("您的代碼 482913，請勿告訴他人", 0L, lenient = true)?.code)
        assertEquals(null, OtpExtractor.extractOtp("您的代碼 482913，請勿告訴他人", 0L))
        assertEquals(null, OtpExtractor.extractOtp("代碼 482913 或 1234567", 0L, lenient = true))
    }
}
