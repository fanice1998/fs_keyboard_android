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
    fun `six digits win among multiple standalone runs`() {
        val otp = OtpExtractor.extractOtp("訂單編號 12345678，請輸入 123456，日期 2024")
        assertNotNull(otp)
        assertEquals("123456", otp!!.code)
        assertEquals("", otp.matchedKeyword)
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
        // "pin" inside "shopping" must not count as a keyword; the standalone
        // run rule still applies, so the code is found without a keyword.
        val otp = OtpExtractor.extractOtp("shopping 1234")
        assertNotNull(otp)
        assertEquals("1234", otp!!.code)
        assertEquals("", otp.matchedKeyword)
    }

    // ---- Standalone run rules ----

    @Test
    fun `four digits preferred over eight`() {
        val otp = OtpExtractor.extractOtp("門牌 12345678 與房號 1234")
        assertNotNull(otp)
        assertEquals("1234", otp!!.code)
        assertEquals("", otp.matchedKeyword)
    }

    @Test
    fun `earliest run wins on equal length`() {
        val otp = OtpExtractor.extractOtp("1111 然後 2222")
        assertNotNull(otp)
        assertEquals("1111", otp!!.code)
    }

    @Test
    fun `space separated digit groups are rejected`() {
        assertNull(OtpExtractor.extractOtp("1234 5678"))
    }

    @Test
    fun `standalone nine digit run is rejected`() {
        assertNull(OtpExtractor.extractOtp("ID 123456789"))
    }

    @Test
    fun `five and seven digit standalone runs are valid`() {
        assertEquals("12345", OtpExtractor.extractOtp("流水號 12345")!!.code)
        assertEquals("1234567", OtpExtractor.extractOtp("流水號 1234567")!!.code)
    }

    @Test
    fun `three digit run alone is too short`() {
        assertNull(OtpExtractor.extractOtp("只有 123 這個數字"))
    }

    // ---- OtpCode metadata ----

    @Test
    fun `foundAt is now and source is the original text`() {
        val text = "驗證碼 123456"
        val before = System.currentTimeMillis()
        val otp = OtpExtractor.extractOtp(text)!!
        val after = System.currentTimeMillis()
        assertEquals(text, otp.source)
        assertTrue(otp.foundAt in before..after)
        assertTrue(otp.isFresh(otp.foundAt))
        assertFalse(otp.isFresh(otp.foundAt + OTP_TTL_MILLIS + 1))
    }
}
