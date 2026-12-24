package com.fskeyboard.ime.lexicon

import com.fskeyboard.ime.CrashLog
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/**
 * The `lexicon` GitHub release assets, as published 2026-11-30.
 * Sizes and sha256 digests are the release metadata. They are not guessed.
 */
internal object LexiconFiles {
    const val PACK_BYTES = 162_616_526L
    const val PACK_SHA256 = "7e7a91eebaf1b9dcaf3b046c70a09b4d7e87db9ea4e3fc642b8f10dd957ad6a1"

    const val LINGXI_MARKER = "lingxi-open.marker"
    const val LINGXI_ATTEMPTS = "lingxi-open-attempts"
    const val LINGXI_BLOCKED = "lingxi-open-blocked"

    /** One killed open is kept. The second in a row is removed so a bundled copy can return. */
    const val QUARANTINE_AFTER = 2

    /** WorkManager runs 0, 1, then 2. The third failure is terminal. */
    const val MAX_DOWNLOAD_ATTEMPTS = 3

    fun retryDownload(runAttemptCount: Int): Boolean = runAttemptCount < MAX_DOWNLOAD_ATTEMPTS - 1

    fun zipVerified(
        file: File,
        expectedBytes: Long,
        expectedSha256: String,
        requiredEntries: Collection<String>,
    ): Boolean {
        if (!file.isFile || file.length() != expectedBytes) return false
        if (sha256(file) != expectedSha256.lowercase()) return false
        return zipEntriesIntact(file, requiredEntries)
    }

    /**
     * Renames [partial] onto [dest] only when [accept] is true.
     * A short file is left in place so a later attempt can resume.
     * A wrong-sized or rejected file is deleted and does not replace [dest].
     */
    fun publishDownload(
        partial: File,
        dest: File,
        expectedBytes: Long,
        accept: (File) -> Boolean,
    ): Publish {
        if (!partial.isFile) return Publish.REJECTED
        val length = partial.length()
        if (length < expectedBytes) return Publish.INCOMPLETE
        if (length > expectedBytes || !accept(partial)) {
            partial.delete()
            return Publish.REJECTED
        }
        dest.parentFile?.mkdirs()
        if (!partial.renameTo(dest)) {
            partial.copyTo(dest, overwrite = true)
            partial.delete()
        }
        return if (dest.isFile) Publish.PUBLISHED else Publish.REJECTED
    }

    /**
     * A process kill during open leaves [LINGXI_MARKER]. The first time, the pack stays so a
     * slow open can be tried again. The second time in a row it is removed, so the bundled
     * assets can be copied again. Always returns true.
     */
    fun recoverLingxi(root: File, filesDir: File, names: Collection<String>): Boolean {
        File(root, LINGXI_BLOCKED).delete()
        val marker = File(root, LINGXI_MARKER)
        if (marker.isFile) {
            marker.delete()
            val count = bumpAttempts(root, LINGXI_ATTEMPTS)
            if (count < QUARANTINE_AFTER) {
                CrashLog.appendNote(filesDir, "lingxi open did not finish ($count); keeping the pack")
                return true
            }
            deletePack(root, names)
            CrashLog.appendNote(filesDir, "lingxi open did not finish twice; removed the pack")
        }
        val verified = File(root, "verified")
        val present = names.any { File(root, it).isFile }
        val broken = names.any { name ->
            val file = File(root, name)
            file.exists() && (!file.isFile || file.length() <= 0L)
        }
        // A pack written by an older build has no verified flag. Do not open it.
        if (broken || (present && !verified.isFile)) deletePack(root, names)
        return true
    }

    fun noteLingxiOpenFinished(root: File) {
        File(root, LINGXI_ATTEMPTS).delete()
    }

    fun markLingxiVerified(root: File) {
        root.mkdirs()
        File(root, "verified").writeText("1")
    }

    fun clearLingxiBlock(root: File) {
        File(root, LINGXI_BLOCKED).delete()
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    /** CRC-checks each required entry. Accepts a name with or without a `lingxi/` prefix. */
    fun zipEntriesIntact(file: File, requiredEntries: Collection<String>): Boolean {
        return try {
            ZipFile(file).use { zip ->
                requiredEntries.all { name ->
                    val entry = zip.getEntry(name) ?: zip.getEntry("lingxi/$name") ?: return@all false
                    zip.getInputStream(entry).use { input -> drain(input) }
                    true
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Writes pack entries into a stage directory and publishes them only after every
     * required name is a non-empty file. [ZipInputStream.closeEntry] runs before the
     * stage file is kept, so a bad CRC never becomes the published file.
     */
    fun extractPack(input: InputStream, dir: File, required: Collection<String>) {
        val stage = File(dir.parentFile ?: dir, "${dir.name}-stage-${System.nanoTime()}")
        stage.mkdirs()
        try {
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name.removePrefix("lingxi/")
                    if (entry.isDirectory || name !in required || name.contains("..")) {
                        zip.closeEntry()
                        continue
                    }
                    val dest = File(stage, name)
                    dest.parentFile?.mkdirs()
                    val partial = File(dest.parentFile, "${dest.name}.partial")
                    try {
                        partial.outputStream().use { output -> zip.copyTo(output) }
                        zip.closeEntry()
                        if (!partial.renameTo(dest)) {
                            partial.copyTo(dest, overwrite = true)
                            partial.delete()
                        }
                    } catch (error: Exception) {
                        partial.delete()
                        throw error
                    }
                }
            }
            for (name in required) {
                val file = File(stage, name)
                if (!file.isFile || file.length() <= 0L) error("lingxi pack missing $name")
            }
            dir.mkdirs()
            for (name in required) {
                val from = File(stage, name)
                val dest = File(dir, name)
                dest.parentFile?.mkdirs()
                if (dest.exists() && !dest.delete()) error("lingxi replace failed $name")
                if (!from.renameTo(dest)) {
                    from.copyTo(dest, overwrite = true)
                    from.delete()
                }
            }
        } finally {
            stage.deleteRecursively()
        }
    }

    private fun bumpAttempts(dir: File, name: String): Int {
        val file = File(dir, name)
        val count = (runCatching { file.readText().trim().toInt() }.getOrNull() ?: 0) + 1
        if (count < QUARANTINE_AFTER) file.writeText(count.toString()) else file.delete()
        return count
    }

    private fun deletePack(root: File, names: Collection<String>) {
        for (name in names) File(root, name).delete()
    }

    private fun drain(input: InputStream) {
        val buffer = ByteArray(64 * 1024)
        while (input.read(buffer) >= 0) {
            // ZipFile verifies the entry CRC as the bytes are read.
        }
    }

    enum class Publish { PUBLISHED, INCOMPLETE, REJECTED }
}
