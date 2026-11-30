package com.fskeyboard.ime.lexicon

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * The zhuyin lexicon a store build does not carry. ChiaKey opens its database
 * from files/chiakey, and the 靈犀 pack unzips into files/lingxi. Every file
 * lands through a .partial rename, so an interrupted download never reaches
 * the engine. The URLs are the attachments of the repo's lexicon release.
 */
internal object LexiconDownload {
    private const val CHIAKEY_URL =
        "https://github.com/fanice1998/fs_keyboard_android/releases/download/lexicon/ChiaKeySource.db"
    private const val PACK_URL =
        "https://github.com/fanice1998/fs_keyboard_android/releases/download/lexicon/lingxi-pack.zip"

    private const val CHIAKEY_DB = "chiakey/ChiaKeySource.db"
    private const val PACK_DIR = "lingxi"

    /** The pack files LingxiRuntime copies and loads. */
    internal val PACK_FILES = listOf(
        "lexicon.bin",
        "lm.bin",
        "english/words.bin",
        "select/model.onnx",
        "select/vocab.json",
        "select/manifest.json",
    )

    /** True when the ChiaKey database is in place, bundled in this build, or downloaded. */
    fun chiaKeyInstalled(context: Context): Boolean {
        return File(context.filesDir, CHIAKEY_DB).isFile || hasAsset(context, CHIAKEY_DB)
    }

    /** True when every 靈犀 pack file is in place, bundled in this build, or downloaded. */
    fun lingxiInstalled(context: Context): Boolean {
        return PACK_FILES.all { File(context.filesDir, "$PACK_DIR/$it").isFile || hasAsset(context, "$PACK_DIR/$it") }
    }

    /** True when the settings page should offer the download. */
    fun missing(context: Context): Boolean {
        return !chiaKeyInstalled(context) || !lingxiInstalled(context)
    }

    /**
     * Downloads the missing pieces and reports on the main thread. [onProgress]
     * carries the percent of the current file, or -1 when the server does not
     * say the size. [onDone] is false when any step failed.
     */
    fun download(context: Context, onProgress: (Int) -> Unit, onDone: (Boolean) -> Unit) {
        val app = context.applicationContext
        val main = Handler(Looper.getMainLooper())
        Thread({
            val ok = try {
                if (!chiaKeyInstalled(app)) {
                    fetch(URL(CHIAKEY_URL), File(app.filesDir, CHIAKEY_DB)) { percent ->
                        main.post { onProgress(percent) }
                    }
                }
                if (!lingxiInstalled(app)) {
                    val zip = File(app.cacheDir, "lingxi-pack.zip")
                    fetch(URL(PACK_URL), zip) { percent ->
                        main.post { onProgress(percent) }
                    }
                    extractPack(zip.inputStream(), File(app.filesDir, PACK_DIR))
                    zip.delete()
                }
                true
            } catch (_: Exception) {
                false
            }
            main.post { onDone(ok) }
        }, "fskeyboard-lexicon-download").apply { isDaemon = true }.start()
    }

    private fun hasAsset(context: Context, name: String): Boolean {
        return try {
            context.assets.open(name).close()
            true
        } catch (_: Exception) {
            false
        }
    }

    /** One HTTP GET into [dest] through a .partial file. */
    private fun fetch(url: URL, dest: File, report: (Int) -> Unit) {
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 60_000
        connection.instanceFollowRedirects = true
        try {
            if (connection.responseCode !in 200..299) {
                error("lexicon http " + connection.responseCode)
            }
            val total = connection.contentLengthLong
            dest.parentFile?.mkdirs()
            val partial = File(dest.parentFile, "${dest.name}.partial")
            connection.inputStream.use { input ->
                partial.outputStream().use { output -> copy(input, output, total, report) }
            }
            if (!partial.renameTo(dest)) {
                partial.copyTo(dest, overwrite = true)
                partial.delete()
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun copy(input: InputStream, output: OutputStream, total: Long, report: (Int) -> Unit) {
        val buffer = ByteArray(64 * 1024)
        var done = 0L
        var percent = -1
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            output.write(buffer, 0, read)
            done += read
            if (total > 0) {
                val next = ((done * 100) / total).toInt().coerceIn(0, 100)
                if (next != percent) {
                    percent = next
                    report(next)
                }
            }
        }
        if (total <= 0) report(-1)
    }

    /**
     * Unzips the 靈犀 pack into [dir]. Only the files the runtime loads are
     * written, each through a .partial rename; anything else inside the zip
     * is skipped, so a repackaged zip cannot drop a file outside the pack.
     */
    internal fun extractPack(input: InputStream, dir: File) {
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.removePrefix("lingxi/")
                if (entry.isDirectory || name !in PACK_FILES) {
                    zip.closeEntry()
                    continue
                }
                val dest = File(dir, name)
                dest.parentFile?.mkdirs()
                val partial = File(dest.parentFile, "${dest.name}.partial")
                partial.outputStream().use { output -> zip.copyTo(output) }
                if (!partial.renameTo(dest)) {
                    partial.copyTo(dest, overwrite = true)
                    partial.delete()
                }
                zip.closeEntry()
            }
        }
    }
}
