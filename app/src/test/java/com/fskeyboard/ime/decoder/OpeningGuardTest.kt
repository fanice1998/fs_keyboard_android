package com.fskeyboard.ime.decoder

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OpeningGuardTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "opening") }
    private var now = 1_000_000L

    private fun guard(version: Long = 7) = OpeningGuard(file, version) { now }

    /** What is on the disk when the app ends in the middle. */
    private fun crash(guard: OpeningGuard = guard()) {
        lateinit var left: String
        guard.watch { left = file.readText() }
        file.writeText(left)
    }

    @Test
    fun nothingIsLeftOfAnOpeningThatCameToItsEnd() {
        assertEquals("open", guard().watch { "open" })
        assertFalse(file.exists())
        assertThrows(IOException::class.java) { guard().watch { throw IOException("no such file") } }
        assertFalse("an exception does not end the app", file.exists())
    }

    @Test
    fun afterThreeCrashesInARowItIsLeftAloneForADay() {
        repeat(3) { crash() }
        assertThrows(IllegalStateException::class.java) { guard().watch { error("must not run") } }
        assertTrue("still there for the next start", file.exists())
        now += 23 * 60 * 60 * 1000L
        assertThrows(IllegalStateException::class.java) { guard().watch { "open" } }
        now += 2 * 60 * 60 * 1000L
        assertEquals("open", guard().watch { "open" })
        assertEquals("and it is forgiven", "open", guard().watch { "open" })
    }

    @Test
    fun oneCrashADayIsAllAfterThat() {
        repeat(3) { crash() }
        now += 25 * 60 * 60 * 1000L
        crash()
        assertThrows(IllegalStateException::class.java) { guard().watch { "open" } }
    }

    @Test
    fun oneThatOpensInBetweenStartsTheCountAgain() {
        repeat(2) { crash() }
        guard().watch { }
        repeat(2) { crash() }
        assertEquals("open", guard().watch { "open" })
    }

    @Test
    fun aNewVersionOfTheAppTriesAgain() {
        repeat(3) { crash() }
        assertEquals("open", guard(version = 8).watch { "open" })
    }

    @Test
    fun aClockSetBackOrAStrangeFileDoesNotShutItOut() {
        repeat(3) { crash() }
        now -= 60_000
        assertEquals("open", guard().watch { "open" })
        for (text in listOf("", "7 x 9", "7 5")) {
            file.writeText(text)
            assertEquals("open", guard().watch { "open" })
        }
        assertEquals("open", OpeningGuard(File(folder.root, "no/such/folder")).watch { "open" })
    }
}
