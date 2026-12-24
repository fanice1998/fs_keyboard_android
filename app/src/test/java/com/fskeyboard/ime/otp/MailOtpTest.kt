package com.fskeyboard.ime.otp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MailOtpTest {
    private fun code(text: String?) = MailOtp.find(text, 1_000L)?.code

    @Test
    fun theCodeIsFoundBeforeOrAfterItsKeyword() {
        assertEquals("482913", code("482913 is your Instagram code"))
        assertEquals("482913", code("【App】您的驗證碼\n您的驗證碼是 482913，請於 10 分鐘內輸入"))
        assertEquals("482913", code("驗證碼:482913"))
        assertEquals("482913", code("驗證碼：482913。"))
        assertEquals("482913", code("G-482913 is your Google verification code."))
        assertEquals("482913", code("Your verification code is 482 913."))
        assertEquals("482913", code("Your verification code: 482-913"))
        assertEquals("4829", code("Your Uber code is 4829. Never share it."))
        assertEquals("48291357", code("一次性密碼 48291357"))
    }

    @Test
    fun aCodeFarFromItsKeywordIsStillFound() {
        val text = "Verify your identity\nHi, enter this code to finish signing in to your account on a new device.\n\n482913\n\nIf this was not you, change your password."
        assertEquals("482913", code(text))
    }

    @Test
    fun datesYearsAmountsAndOtherNumbersDoNotWin() {
        assertEquals("482913", code("您的驗證碼\n2026/12/25 14:30 您好，訂單 #20261225 的驗證碼為 482913"))
        assertEquals("482913", code("Verification code\n© 2026 Example. Your code is 482913. Call 0800 080 123"))
        assertEquals("482913", code("刷卡驗證碼 482913，金額 NT$12500，卡號末四碼 6688"))
        assertNull(code("您的驗證碼已於 2026 年 12 月 25 日 14:30 使用"))
        assertNull(code("Confirmation code sent on 20261225"))
        assertNull(code("Verification needed: total 12,500 or 1234.50 or \$5000 or 5000元"))
        assertNull(code("Your code: https://example.com/482913"))
    }

    @Test
    fun aMailWithoutAKeywordHasNoCode() {
        assertNull(code("會議改到 1430，分機 482913"))
        assertNull(code("Shopping list 482913"))
        assertNull(code("系統已隱藏這則通知的內容"))
        assertNull(code(""))
        assertNull(code(null))
    }

    @Test
    fun aCutOffCodeIsNotOffered() {
        assertNull(code("Your verification code is 4829…"))
        assertNull(code("Your verification code is 4829..."))
    }

    @Test
    fun codesWithLettersNeedASignInMail() {
        assertEquals("7K3QX9", code("Your sign-in code is 7K3QX9"))
        assertEquals("7K3QX9", code("您的驗證碼：7K3QX9"))
        assertNull(code("Holiday sale! Use code SAVE20 today"))
        // Digits win, whichever stands nearer.
        assertEquals("482913", code("驗證碼（訂單 AB12345）482913"))
    }

    @Test
    fun onlyTheCodeIsKept() {
        val found = MailOtp.find("您的驗證碼是 482913", 1_000L)!!
        assertEquals("", found.source)
        assertEquals(1_000L, found.foundAt)
        assertTrue(found.fromMail)
        assertTrue(found.fitsUnlabeledField)
    }

    @Test
    fun aLongMailIsReadQuickly() {
        val text = "code " + "1234.".repeat(400) + "A1".repeat(4_000)
        val start = System.nanoTime()
        code(text)
        assertTrue((System.nanoTime() - start) / 1_000_000 < 500)
    }

    // ---- The box ----

    private fun otp(code: String, at: Long) = OtpCode(code, "", at, "code", fromMail = true)

    @Test
    fun aCodeIsOfferedOnceEvenWhenItsNotificationIsPostedAgain() {
        var changes = 0
        val box = MailOtpBox().apply { onChange = { changes++ } }
        box.put("a", otp("482913", 1_000L))
        assertEquals("482913", box.current(2_000L)?.code)
        box.markUsed()
        assertNull(box.current(2_000L))
        box.put("a", otp("482913", 1_500L))
        assertNull(box.current(2_000L))
        assertEquals(1, changes)
        // The next mail can bring the same digits.
        box.put("b", otp("482913", 1_800L))
        assertEquals("482913", box.current(2_000L)?.code)
    }

    @Test
    fun theNewestCodeWinsAndGoesAfterFiveMinutes() {
        val box = MailOtpBox()
        box.put("new", otp("222222", 5_000L))
        box.put("old", otp("111111", 1_000L))
        assertEquals("222222", box.current(6_000L)?.code)
        assertNull(box.current(5_000L + OTP_TTL_MILLIS + 1))
        assertNull(box.current(6_000L))
        box.put("c", otp("333333", 7_000L))
        box.clear()
        assertNull(box.current(8_000L))
    }

    @Test
    fun anOldMailPostedAgainIsStillOld() {
        assertEquals(1_000L, receivedAt(postTime = 9_000L, mailTime = 1_000L))
        assertEquals(9_000L, receivedAt(postTime = 9_000L, mailTime = 10_000L))
        assertEquals(9_000L, receivedAt(postTime = 9_000L, mailTime = 0L))
    }
}
