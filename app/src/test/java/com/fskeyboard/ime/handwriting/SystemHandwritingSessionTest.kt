package com.fskeyboard.ime.handwriting

import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SystemHandwritingSessionTest {

    private val host = object : SystemHandwritingHost {
        override fun commit(text: String) = Unit
        override fun deleteBackward() = Unit
        override fun sendEnter() = Unit
        override fun textBefore(): String = ""
        override fun finish(toKeyboard: Boolean) = Unit
    }

    @Test
    fun startReturnsFalseWhenChineseModelNotReady() {
        // InkModels.chineseReady is false until a download check has succeeded.
        val session = SystemHandwritingSession(
            RuntimeEnvironment.getApplication(),
            host,
            englishEnabled = { false },
        )
        assertFalse(session.start(null))
    }
}
