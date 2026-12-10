package com.fskeyboard.ime.lexicon

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LexiconDownloadTest {
    @Test
    fun extractsOnlyPackFiles() {
        val dir = Files.createTempDirectory("lingxi").toFile()
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("lingxi/lexicon.bin"))
            zip.write(1)
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("select/vocab.json"))
            zip.write(2)
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("../evil.txt"))
            zip.write(3)
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("readme.txt"))
            zip.write(4)
            zip.closeEntry()
        }
        LexiconDownload.extractPack(ByteArrayInputStream(bytes.toByteArray()), dir)
        assertTrue(File(dir, "lexicon.bin").isFile)
        assertTrue(File(dir, "select/vocab.json").isFile)
        assertFalse(File(dir, "../evil.txt").exists())
        assertFalse(File(dir, "readme.txt").exists())
        assertFalse(File(dir, "lexicon.bin.partial").exists())
    }

    @Test
    fun givingUpDeletesTheLingxiPartial() {
        val dir = Files.createTempDirectory("lex-cache").toFile()
        val partial = File(dir, "lingxi-pack.zip.partial")
        partial.writeBytes(byteArrayOf(1, 2, 3))
        val kept = File(dir, "other.txt")
        kept.writeText("keep")
        assertTrue(discardLingxiPartial(dir))
        assertFalse(partial.exists())
        assertTrue(kept.isFile)
        assertFalse(discardLingxiPartial(dir))
    }
}
