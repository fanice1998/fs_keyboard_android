package com.fskeyboard.ime.otp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OtpExtractorTest {

    // ---- Plan-mandated cases ----

    @Test
    fun `chinese SMS with keyword extracts 6 digit code`() {
        val text = "【App】您的驗證碼是 123456，請於 5 分鐘內輸入"
        val otp = OtpExtractor.extractOtp(text)
        assertNotNull(otp)
        assertEquals("123456", otp!!.code)
        assertEquals("驗證碼", otp.matchedKeyword)
        assertEquals(text, otp.source)
    }

    @Test
    fun `english sentence with code keyword`() {
        val otp = OtpExtractor.extractOtp("Your code is 987654. Expires in 10 min.")
        assertNotNull(otp)
        assertEquals("987654", otp!!.code)
        assertEquals("code", otp.matchedKeyword)
    }

    @Test
    fun `dynamic password with fullwidth colon`() {
        val otp = OtpExtractor.extractOtp("動態密碼：445566")
        assertNotNull(otp)
        assertEquals("445566", otp!!.code)
        assertEquals("動態密碼", otp.matchedKeyword)
    }

    @Test
    fun `eight digit code after keyword is accepted`() {
        val otp = OtpExtractor.extractOtp("驗證碼 12345678")
        assertNotNull(otp)
        assertEquals("12345678", otp!!.code)
    }

    @Test
    fun `eleven digit run after keyword is not an OTP`() {
        assertNull(OtpExtractor.extractOtp("code: 12345678901"))
    }

    @Test
    fun `phone number is not mistaken for an OTP`() {
        assertNull(OtpExtractor.extractOtp("我的電話是 0912-345-678"))
    }

    @Test
    fun `comma separated amount is not an OTP`() {
        assertNull(OtpExtractor.extractOtp("金額 1,000 元"))
    }

    @Test
    fun `text without any digits returns null`() {
        assertNull(OtpExtractor.extractOtp("無任何數字"))
    }

    @Test
    fun `empty blank and null input return null`() {
        assertNull(OtpExtractor.extractOtp(""))
        assertNull(OtpExtractor.extractOtp("   \n\t "))
        assertNull(OtpExtractor.extractOtp(null))
    }

    @Test
    fun `without keyword numbers inside a sentence are not OTPs`() {
        assertNull(OtpExtractor.extractOtp("訂單編號 12345678，請輸入 123456，日期 2024"))
        assertNull(OtpExtractor.extractOtp("總共 5000 元"))
        assertNull(OtpExtractor.extractOtp("訂單 20240101"))
        assertNull(OtpExtractor.extractOtp("今年是 2024 年"))
    }

    @Test
    fun `whole text of only digits is an OTP`() {
        val otp = OtpExtractor.extractOtp("  482913\n")
        assertNotNull(otp)
        assertEquals("482913", otp!!.code)
        assertEquals("", otp.matchedKeyword)
        assertEquals("482913", OtpExtractor.extractOtp("482 913")!!.code)
        assertNull(OtpExtractor.extractOtp("123"))
        assertNull(OtpExtractor.extractOtp("123456789"))
        assertNull(OtpExtractor.extractOtp("48 29 13"))
    }

    @Test
    fun `keyword with an amount before it is skipped`() {
        assertNull(OtpExtractor.extractOtp("code NT\$1234"))
        assertNull(OtpExtractor.extractOtp("驗證碼 ＄123456"))
        assertNull(OtpExtractor.extractOtp("驗證碼 1234元"))
        assertNull(OtpExtractor.extractOtp("密碼 5000塊"))
        assertEquals("654321", OtpExtractor.extractOtp("code NT\$1234 or 654321")!!.code)
    }

    // ---- Keyword coverage ----

    @Test
    fun `simplified chinese keyword`() {
        val otp = OtpExtractor.extractOtp("验证码 654321")
        assertNotNull(otp)
        assertEquals("654321", otp!!.code)
        assertEquals("验证码", otp.matchedKeyword)
    }

    @Test
    fun `simplified dynamic password keyword`() {
        val otp = OtpExtractor.extractOtp("动态密码 112233")
        assertNotNull(otp)
        assertEquals("112233", otp!!.code)
        assertEquals("动态密码", otp.matchedKeyword)
    }

    @Test
    fun `otp keyword is case insensitive`() {
        val otp = OtpExtractor.extractOtp("OTP: 555555")
        assertNotNull(otp)
        assertEquals("555555", otp!!.code)
        assertEquals("otp", otp.matchedKeyword)
    }

    @Test
    fun `pin keyword with four digit minimum`() {
        val otp = OtpExtractor.extractOtp("PIN 1234")
        assertNotNull(otp)
        assertEquals("1234", otp!!.code)
        assertEquals("pin", otp.matchedKeyword)
    }

    @Test
    fun `passcode keyword wins over its inner code substring`() {
        val otp = OtpExtractor.extractOtp("Your passcode is 246810")
        assertNotNull(otp)
        assertEquals("246810", otp!!.code)
        assertEquals("passcode", otp.matchedKeyword)
    }

    @Test
    fun `one-time keyword`() {
        val otp = OtpExtractor.extractOtp("Your one-time password is 909090")
        assertNotNull(otp)
        assertEquals("909090", otp!!.code)
        assertEquals("one-time", otp.matchedKeyword)
    }

    @Test
    fun `keyword without any valid run after it returns null`() {
        assertNull(OtpExtractor.extractOtp("驗證碼 12 345"))
    }

    @Test
    fun `keyword at end of text with no digits returns null`() {
        assertNull(OtpExtractor.extractOtp("請輸入您的驗證碼"))
    }

    @Test
    fun `latin keyword inside a longer word does not anchor`() {
        // "pin" inside "shopping" must not count as a keyword, and a number in a
        // sentence without a keyword is not an OTP.
        assertNull(OtpExtractor.extractOtp("shopping 1234"))
    }

    // ---- Digits-only rules ----

    @Test
    fun `space separated digit groups merge only once`() {
        assertEquals("12345678", OtpExtractor.extractOtp("1234 5678")!!.code)
        assertNull(OtpExtractor.extractOtp("1234 5678 9012"))
    }

    @Test
    fun `standalone nine digit run is rejected`() {
        assertNull(OtpExtractor.extractOtp("ID 123456789"))
    }

    @Test
    fun `five and seven digit codes after a keyword are valid`() {
        assertEquals("12345", OtpExtractor.extractOtp("code 12345")!!.code)
        assertEquals("1234567", OtpExtractor.extractOtp("驗證碼 1234567")!!.code)
    }

    @Test
    fun `three digit run alone is too short`() {
        assertNull(OtpExtractor.extractOtp("只有 123 這個數字"))
    }

    // ---- Codes with letters ----

    private fun code(text: String, letters: Boolean) =
        OtpExtractor.extractOtp(text, 0L, lenient = true, letters = letters)?.code

    @Test
    fun `a code with capitals is taken only when letters are allowed`() {
        for (text in listOf("7K3QX9", " 7K3QX9\n", "您的驗證碼是 7K3QX9，請勿告訴他人", "Your code: 7K3QX9.")) {
            assertEquals(text, "7K3QX9", code(text, letters = true))
            assertNull(text, code(text, letters = false))
        }
    }

    @Test
    fun `the digits of a code with letters are never offered alone`() {
        assertNull(code("驗證碼 AB1234", letters = false))
        assertEquals("AB1234", code("驗證碼 AB1234", letters = true))
        assertNull(OtpExtractor.extractOtp("code AB1234"))
    }

    @Test
    fun `a digits code wins over a token with letters`() {
        assertEquals("482913", code("驗證碼（訂單 AB1234）是 482913", letters = true))
        assertEquals("482913", code("G-482913 is your verification code", letters = true))
    }

    @Test
    fun `digits glued to a keyword or a word are still the code`() {
        assertEquals("1234", OtpExtractor.extractOtp("PIN1234")!!.code)
        assertEquals("482913", OtpExtractor.extractOtp("OTP482913")!!.code)
        assertEquals("482913", OtpExtractor.extractOtp("code 482913Valid for 5 minutes")!!.code)
    }

    @Test
    fun `words and unclear tokens are not codes with letters`() {
        for (text in listOf("HELLO", "iPhone15", "a1b2c3", "A4", "7K3QX9 AB1234", "買 7K3QX9")) {
            assertNull(text, code(text, letters = true))
        }
        assertNull(code("驗證碼 7K3QX9 或 AB1234", letters = true))
    }

    // ---- OtpCode metadata ----

    @Test
    fun `foundAt is the given time and source is the original text`() {
        val text = "驗證碼 123456"
        val otp = OtpExtractor.extractOtp(text, foundAt = 1_000L)!!
        assertEquals(text, otp.source)
        assertEquals(1_000L, otp.foundAt)
        assertTrue(otp.isFresh(otp.foundAt))
        assertFalse(otp.isFresh(otp.foundAt + OTP_TTL_MILLIS + 1))
    }
}
