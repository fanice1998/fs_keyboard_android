package com.fskeyboard.ime.voice

import com.fskeyboard.ime.candidate.LearnedFiles
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VoiceWordsTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun theUsersOwnWordsComeFirstAndOnce() {
        File(temporary.root, LearnedFiles.ENGLISH).apply { parentFile!!.mkdirs() }.writeText("zellij\t9\nDocker\t4\nonce\t1\nok\t50\nkubectl\t12\n")
        val hints = VoiceWords.hints(temporary.root).lines()
        assertEquals(listOf("kubectl", "zellij"), hints.take(2))
        assertEquals(1, hints.count { it.equals("docker", ignoreCase = true) })
        // Typed once may be a slip, and a short one is found everywhere.
        assertFalse("once" in hints || "ok" in hints)
    }

    @Test
    fun withoutAnyWordsTheCommonOnesAreThere() = assertTrue("meeting" in VoiceWords.hints(temporary.root).lines())

    @Test
    fun aMessageDoesNotEndWithAFullStop() {
        assertEquals("我快到了。等我五分鐘", VoiceWords.tidy(" 我快到了。等我五分鐘。"))
        assertEquals("你吃飽了沒？", VoiceWords.tidy("你吃飽了沒？"))
        assertEquals("分享你的螢幕", VoiceWords.tidy("分享你的熒幕。"))
        assertEquals("", VoiceWords.tidy("。"))
    }
}
