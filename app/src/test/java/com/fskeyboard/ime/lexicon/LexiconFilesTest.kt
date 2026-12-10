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
    fun aTruncatedDatabaseIsNotPublished() {
        val dir = Files.createTempDirectory("lex-trunc").toFile()
        val partial = sqliteFile(dir, "ChiaKeySource.db.partial", 32)
        val dest = File(dir, "ChiaKeySource.db")
        dest.writeBytes(byteArrayOf(7))
        val result = LexiconFiles.publishDownload(partial, dest, expectedBytes = 64) { false }
        assertEquals(LexiconFiles.Publish.INCOMPLETE, result)
        assertTrue(partial.isFile)
        assertTrue(dest.readBytes().contentEquals(byteArrayOf(7)))
    }

    @Test
    fun aBadSqliteHeaderIsRejectedAndThePreviousFileStays() {
        val dir = Files.createTempDirectory("lex-header").toFile()
        val partial = File(dir, "ChiaKeySource.db.partial")
        partial.writeBytes(ByteArray(16) { 0 })
        val dest = File(dir, "ChiaKeySource.db")
        dest.writeBytes(sqliteBytes(16))
        val result = LexiconFiles.publishDownload(partial, dest, expectedBytes = 16) { file ->
            LexiconFiles.hasSqliteHeader(file)
        }
        assertEquals(LexiconFiles.Publish.REJECTED, result)
        assertFalse(partial.exists())
        assertTrue(LexiconFiles.hasSqliteHeader(dest))
    }

    @Test
    fun aVerifiedDatabaseReplacesTheDestination() {
        val dir = Files.createTempDirectory("lex-ok").toFile()
        val bytes = sqliteBytes(24)
        val partial = File(dir, "ChiaKeySource.db.partial")
        partial.writeBytes(bytes)
        val sha = LexiconFiles.sha256(partial)
        val dest = File(dir, "ChiaKeySource.db")
        val result = LexiconFiles.publishDownload(partial, dest, expectedBytes = 24) { file ->
            LexiconFiles.chiaKeyVerified(file, 24, sha)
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
    fun aTruncatedSqliteDatabaseIsDeletedUnlessItIsTheBundledCopy() {
        val root = Files.createTempDirectory("lex-short").toFile()
        val bad = File(root, "ChiaKeySource.db")
        bad.writeBytes(ByteArray(32))
        assertTrue(LexiconFiles.recoverChiaKey(bad, root))
        assertFalse(bad.exists())

        val truncated = sqliteFile(root, "ChiaKeySource.db", 32)
        assertFalse(LexiconFiles.chiaKeyTrusted(truncated))
        assertTrue(LexiconFiles.recoverChiaKey(truncated, root))
        assertFalse(truncated.exists())

        val bundled = sqliteFile(root, "ChiaKeySource.db", 32)
        LexiconFiles.markBundledCopy(bundled)
        assertTrue(LexiconFiles.chiaKeyTrusted(bundled))
        assertTrue(LexiconFiles.recoverChiaKey(bundled, root))
        assertTrue(bundled.isFile)
    }

    @Test
    fun anUnverifiedLingxiPackIsRemovedBeforeOpen() {
        val root = Files.createTempDirectory("lex-pack").toFile()
        File(root, "lexicon.bin").writeBytes(byteArrayOf(1, 2, 3))
        assertTrue(LexiconFiles.recoverLingxi(root, root, listOf("lexicon.bin")))
        assertFalse(File(root, "lexicon.bin").exists())
    }

    @Test
    fun oneUnfinishedOpenKeepsTheFileAndTheSecondRemovesIt() {
        val root = Files.createTempDirectory("lex-open").toFile()
        val db = sqliteFile(root, "ChiaKeySource.db", 64)
        File(root, LexiconFiles.CHIAKEY_MARKER).writeText("1")
        assertTrue(LexiconFiles.recoverChiaKey(db, root))
        assertTrue(db.isFile)
        assertFalse(File(root, LexiconFiles.CHIAKEY_BLOCKED).exists())

        File(root, LexiconFiles.CHIAKEY_MARKER).writeText("1")
        assertTrue(LexiconFiles.recoverChiaKey(db, root))
        assertFalse(db.exists())
        assertFalse(File(root, LexiconFiles.CHIAKEY_BLOCKED).exists())
        val note = com.fskeyboard.ime.CrashLog.read(root)!!
        assertTrue(note.contains("keeping the file"))
        assertTrue(note.contains("removed ChiaKeySource.db"))
    }

    @Test
    fun retriesStopAfterTheThirdAttempt() {
        assertTrue(LexiconFiles.retryDownload(0))
        assertTrue(LexiconFiles.retryDownload(1))
        assertFalse(LexiconFiles.retryDownload(2))
    }

    private fun sqliteBytes(size: Int): ByteArray {
        val bytes = ByteArray(size)
        val magic = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
        magic.copyInto(bytes)
        return bytes
    }

    private fun sqliteFile(dir: File, name: String, size: Int): File {
        return File(dir, name).apply { writeBytes(sqliteBytes(size)) }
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
