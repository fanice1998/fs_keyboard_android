package com.fskeyboard.ime.lexicon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LexiconFilesTest {
    @Test
    fun aShortDownloadIsNotPublished() {
        val dir = Files.createTempDirectory("lex-trunc").toFile()
        val partial = File(dir, "pack.zip.partial").apply { writeBytes(ByteArray(32)) }
        val dest = File(dir, "pack.zip").apply { writeBytes(byteArrayOf(7)) }
        val result = LexiconFiles.publishDownload(partial, dest, expectedBytes = 64) { false }
        assertEquals(LexiconFiles.Publish.INCOMPLETE, result)
        assertTrue(partial.isFile)
        assertTrue(dest.readBytes().contentEquals(byteArrayOf(7)))
    }

    @Test
    fun aRejectedDownloadIsDeletedAndThePreviousFileStays() {
        val dir = Files.createTempDirectory("lex-bad").toFile()
        val partial = File(dir, "pack.zip.partial").apply { writeBytes(ByteArray(16)) }
        val dest = File(dir, "pack.zip").apply { writeBytes(byteArrayOf(7)) }
        val result = LexiconFiles.publishDownload(partial, dest, expectedBytes = 16) { false }
        assertEquals(LexiconFiles.Publish.REJECTED, result)
        assertFalse(partial.exists())
        assertTrue(dest.readBytes().contentEquals(byteArrayOf(7)))
    }

    @Test
    fun anAcceptedDownloadReplacesTheDestination() {
        val dir = Files.createTempDirectory("lex-ok").toFile()
        val bytes = ByteArray(24) { it.toByte() }
        val partial = File(dir, "pack.zip.partial").apply { writeBytes(bytes) }
        val sha = LexiconFiles.sha256(partial)
        val dest = File(dir, "pack.zip")
        val result = LexiconFiles.publishDownload(partial, dest, expectedBytes = 24) { file ->
            LexiconFiles.sha256(file) == sha
        }
        assertEquals(LexiconFiles.Publish.PUBLISHED, result)
        assertFalse(partial.exists())
        assertTrue(dest.readBytes().contentEquals(bytes))
    }

    @Test
    fun aPartialZipFailsIntegrity() {
        val dir = Files.createTempDirectory("lex-zip").toFile()
        val zip = File(dir, "lingxi-pack.zip")
        val full = zipBytes(mapOf("lingxi/lexicon.bin" to byteArrayOf(1, 2, 3)))
        zip.writeBytes(full.copyOf(8))
        assertFalse(
            LexiconFiles.zipVerified(
                zip,
                expectedBytes = zip.length(),
                expectedSha256 = LexiconFiles.sha256(zip),
                requiredEntries = listOf("lexicon.bin"),
            ),
        )
    }

    @Test
    fun aCompleteZipPassesIntegrity() {
        val dir = Files.createTempDirectory("lex-zip-ok").toFile()
        val zip = File(dir, "lingxi-pack.zip")
        zip.writeBytes(zipBytes(mapOf("lingxi/lexicon.bin" to byteArrayOf(1, 2, 3))))
        assertTrue(
            LexiconFiles.zipVerified(
                zip,
                expectedBytes = zip.length(),
                expectedSha256 = LexiconFiles.sha256(zip),
                requiredEntries = listOf("lexicon.bin"),
            ),
        )
    }

    @Test
    fun anUnverifiedLingxiPackIsRemovedBeforeOpen() {
        val root = Files.createTempDirectory("lex-pack").toFile()
        File(root, "lexicon.bin").writeBytes(byteArrayOf(1, 2, 3))
        assertTrue(LexiconFiles.recoverLingxi(root, root, listOf("lexicon.bin")))
        assertFalse(File(root, "lexicon.bin").exists())
    }

    @Test
    fun oneUnfinishedOpenKeepsThePackAndTheSecondRemovesIt() {
        val root = Files.createTempDirectory("lex-open").toFile()
        val names = listOf("lexicon.bin")
        val pack = File(root, "lexicon.bin").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        LexiconFiles.markLingxiVerified(root)
        File(root, LexiconFiles.LINGXI_MARKER).writeText("1")
        assertTrue(LexiconFiles.recoverLingxi(root, root, names))
        assertTrue(pack.isFile)

        File(root, LexiconFiles.LINGXI_MARKER).writeText("1")
        assertTrue(LexiconFiles.recoverLingxi(root, root, names))
        assertFalse(pack.exists())
        val note = com.fskeyboard.ime.CrashLog.read(root)!!
        assertTrue(note.contains("keeping the pack"))
        assertTrue(note.contains("removed the pack"))
    }

    @Test
    fun retriesStopAfterTheThirdAttempt() {
        assertTrue(LexiconFiles.retryDownload(0))
        assertTrue(LexiconFiles.retryDownload(1))
        assertFalse(LexiconFiles.retryDownload(2))
    }

    private fun zipBytes(entries: Map<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, data) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }
}
