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
            for (name in LexiconDownload.PACK_FILES) {
                zip.putNextEntry(ZipEntry("lingxi/$name"))
                zip.write(1)
                zip.closeEntry()
            }
            zip.putNextEntry(ZipEntry("../evil.txt"))
            zip.write(3)
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("readme.txt"))
            zip.write(4)
            zip.closeEntry()
        }
        LexiconDownload.extractPack(ByteArrayInputStream(bytes.toByteArray()), dir)
        assertTrue(File(dir, "lexicon.bin").isFile)
        assertTrue(File(dir, "lm.bin").isFile)
        assertTrue(File(dir, "english/words.bin").isFile)
        assertTrue(File(dir, "select/model.onnx").isFile)
        assertTrue(File(dir, "select/vocab.json").isFile)
        assertTrue(File(dir, "select/manifest.json").isFile)
        assertFalse(File(dir, "../evil.txt").exists())
        assertFalse(File(dir, "readme.txt").exists())
        assertFalse(File(dir, "lexicon.bin.partial").exists())
    }

    @Test
    fun aShortZipDoesNotReplaceAnExistingPackFile() {
        val dir = Files.createTempDirectory("lingxi-keep").toFile()
        val kept = File(dir, "lexicon.bin")
        kept.parentFile?.mkdirs()
        kept.writeBytes(byteArrayOf(9))
        var failed = false
        try {
            LexiconDownload.extractPack(ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)), dir)
        } catch (_: Exception) {
            failed = true
        }
        assertTrue(failed)
        assertTrue(kept.readBytes().contentEquals(byteArrayOf(9)))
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
