package com.fskeyboard.ime.candidate

import com.fskeyboard.ime.keyboard.KeyboardMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BarMicTest {
    private fun showing(
        mode: KeyboardMode = KeyboardMode.ZHUYIN,
        composing: Boolean = false,
        password: Boolean = false,
        message: String = "",
    ) = BarMic.showing(mode, composing, password, message)

    @Test
    fun showsWhenNothingIsInTheWay() {
        assertTrue(showing())
        assertTrue(showing(mode = KeyboardMode.LATIN))
        assertTrue(showing(mode = KeyboardMode.SYMBOLS))
    }

    @Test
    fun hidesWhileComposing() = assertFalse(showing(composing = true))

    @Test
    fun hidesInPasswordField() = assertFalse(showing(password = true))

    @Test
    fun hidesOnNumberKeyboard() = assertFalse(showing(mode = KeyboardMode.NUMBER))

    @Test
    fun hidesWhileTheBarHasAMessage() = assertFalse(showing(message = "更新"))

    @Test
    fun guardBoundary() {
        assertFalse(BarMic.accepts(shownAt = 1000L, downAt = 1000L))
        assertFalse(BarMic.accepts(shownAt = 1000L, downAt = 1299L))
        assertTrue(BarMic.accepts(shownAt = 1000L, downAt = 1300L))
        assertTrue(BarMic.accepts(shownAt = 1000L, downAt = 5000L))
    }
}
