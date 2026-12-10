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
    const val CHIAKEY_BYTES = 79_634_432L
    const val CHIAKEY_SHA256 = "c822a88d4b3f60909afb1f1e7c0b4f9de3c194eafb1cfeea0c5381350feee03f"
    const val PACK_BYTES = 162_616_526L
    const val PACK_SHA256 = "7e7a91eebaf1b9dcaf3b046c70a09b4d7e87db9ea4e3fc642b8f10dd957ad6a1"

    const val CHIAKEY_MARKER = "chiakey-open.marker"
    const val CHIAKEY_ATTEMPTS = "chiakey-open-attempts"
    const val CHIAKEY_BLOCKED = "chiakey-open-blocked"
    const val LINGXI_MARKER = "lingxi-open.marker"
    const val LINGXI_ATTEMPTS = "lingxi-open-attempts"
    const val LINGXI_BLOCKED = "lingxi-open-blocked"

    /** One killed open is kept. The second in a row is removed so a bundled copy can return. */
    const val QUARANTINE_AFTER = 2

    /** WorkManager runs 0, 1, then 2. The third failure is terminal. */
    const val MAX_DOWNLOAD_ATTEMPTS = 3

    private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    fun retryDownload(runAttemptCount: Int): Boolean = runAttemptCount < MAX_DOWNLOAD_ATTEMPTS - 1

    fun hasSqliteHeader(file: File): Boolean {
        if (!file.isFile || file.length() < SQLITE_MAGIC.size) return false
        return try {
            file.inputStream().use { input ->
                val buf = ByteArray(SQLITE_MAGIC.size)
                input.read(buf) == buf.size && buf.contentEquals(SQLITE_MAGIC)
            }
        } catch (_: Exception) {
            false
        }
    }

    /** Size and header only. Safe on the main thread. The sha256 check is for the download. */
    fun chiaKeyLooksComplete(file: File): Boolean {
        return file.isFile && file.length() == CHIAKEY_BYTES && hasSqliteHeader(file)
    }

    /**
     * A release-sized file must match the release digest. Any other size is kept only
     * when [markBundledCopy] recorded that length at asset install. A truncated download
     * has the SQLite header and no bundled sidecar, so it is not trusted.
     */
    fun chiaKeyTrusted(file: File): Boolean {
        if (!hasSqliteHeader(file)) return false
        if (matchesBundledCopy(file)) return true
        if (file.length() != CHIAKEY_BYTES) return false
        val side = File(file.parentFile, "${file.name}.sha256")
        if (side.isFile && side.readText().trim() == CHIAKEY_SHA256) return true
        val ok = sha256(file) == CHIAKEY_SHA256
        if (ok) side.writeText(CHIAKEY_SHA256)
        return ok
    }

    fun markBundledCopy(file: File) {
        File(file.parentFile, "${file.name}.bundled").writeText(file.length().toString())
    }

    fun matchesBundledCopy(file: File): Boolean {
        if (!file.isFile || !hasSqliteHeader(file)) return false
        val side = File(file.parentFile, "${file.name}.bundled")
        if (!side.isFile) return false
        val expected = side.readText().trim().toLongOrNull() ?: return false
        return file.length() == expected
    }

    fun rememberChiaKey(file: File) {
        File(file.parentFile, "${file.name}.sha256").writeText(CHIAKEY_SHA256)
    }

    /**
     * True when [file] is the release database, or a test fixture of [expectedBytes]
     * whose sha256 is [expectedSha256]. A short or non-SQLite file is rejected
     * before the hash is read.
     */
    fun chiaKeyVerified(file: File, expectedBytes: Long, expectedSha256: String): Boolean {
        if (!file.isFile || file.length() != expectedBytes) return false
        if (!hasSqliteHeader(file)) return false
        return sha256(file) == expectedSha256.lowercase()
    }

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
     * A process kill during open leaves [CHIAKEY_MARKER]. The first time, the file stays
     * so a slow open can be tried again. The second time in a row, the file is removed
     * and the caller copies the bundled database back. A block file from an older build
     * is deleted here. There is no permanent lock.
     */
    fun recoverChiaKey(database: File, filesDir: File): Boolean {
        val dir = database.parentFile
        File(dir, CHIAKEY_BLOCKED).delete()
        val marker = File(dir, CHIAKEY_MARKER)
        if (marker.isFile) {
            marker.delete()
            val count = bumpAttempts(dir, CHIAKEY_ATTEMPTS)
            if (count < QUARANTINE_AFTER) {
                CrashLog.appendNote(filesDir, "chiakey open did not finish ($count); keeping the file")
                return true
            }
            if (database.isFile) database.delete()
            CrashLog.appendNote(filesDir, "chiakey open did not finish twice; removed ChiaKeySource.db")
            return true
        }
        if (database.isFile && !chiaKeyTrusted(database)) {
            database.delete()
            CrashLog.appendNote(filesDir, "chiakey file failed verification; deleted")
        }
        return true
    }

    fun noteChiaKeyOpenFinished(database: File) {
        File(database.parentFile, CHIAKEY_ATTEMPTS).delete()
    }

    fun clearChiaKeyBlock(database: File) {
        File(database.parentFile, CHIAKEY_BLOCKED).delete()
    }

    /**
     * Same counting rule as [recoverChiaKey]. The second unfinished open removes the pack
     * so [install] can copy the bundled assets. Always returns true.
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
