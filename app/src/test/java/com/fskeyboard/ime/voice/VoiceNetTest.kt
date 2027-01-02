package com.fskeyboard.ime.voice

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The real library. Its model is not in the repository, so this is about what must not take the keyboard down. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VoiceNetTest {
    @get:Rule
    val temporary = TemporaryFolder()

    /**
     * Java loads one file into one class loader only, and every Robolectric setup of this run has its own. When
     * another test was first, the same library comes from a copy.
     */
    @Before
    fun theLibraryIsInTheBuild() {
        if (VoiceNet.available) return
        val name = System.mapLibraryName("voice_net")
        val built = System.getProperty("java.library.path").orEmpty().split(File.pathSeparator).map { File(it, name) }.first { it.isFile }
        System.load(built.copyTo(File(temporary.root, name)).path)
    }

    @Test
    fun whatIsNoModelIsNotOpened() {
        val broken = temporary.newFile().apply { writeBytes(ByteArray(5_000) { it.toByte() }) }.path
        val missing = File(temporary.root, "沒有這個檔").path
        for (model in listOf(broken, missing, "")) {
            assertEquals(0L, VoiceNet.open(model, broken))
            assertNull(VoiceEars().listen(listOf(model, broken), VoiceEars.CHINESE, ""))
        }
    }

    @Test
    fun nothingHappensWithoutAnEar() {
        assertEquals(0L, VoiceNet.begin(0L, VoiceEars.CHINESE, ""))
        assertTrue(VoiceNet.hear(0L, ShortArray(10), 10) < 0)
        assertFalse(VoiceNet.finish(0L))
        assertNull(VoiceNet.text(0L))
        VoiceNet.end(0L)
        VoiceNet.close(0L)
    }
}
