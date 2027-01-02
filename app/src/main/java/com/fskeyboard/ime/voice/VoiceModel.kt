package com.fskeyboard.ime.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/** One file of the model: where it is, packed, and what it has to be. */
internal data class VoiceFile(val name: String, val url: String, val bytes: Long, val sha256: String)

/** How the model on this phone stands. */
internal sealed interface VoiceModelState {
    data object Missing : VoiceModelState

    /** [percent] is from 0 to 100. */
    data class Coming(val percent: Int) : VoiceModelState

    /** The last download did not get through. */
    data object Failed : VoiceModelState
    data object Ready : VoiceModelState
}

/**
 * Keeps the offline model on the phone: downloads it when the user asks, unpacks it and deletes it. There is one
 * for the process, as the keyboard and the settings show the same download. Call it on the main thread.
 */
internal class VoiceModel(
    /** Not in the backup: another phone downloads its own. */
    private val folder: File,
    private val files: List<VoiceFile> = FILES,
    private val post: (() -> Unit) -> Unit = Handler(Looper.getMainLooper()).let { main -> { main.post(it) } },
) {
    private val watchers = LinkedHashSet<() -> Unit>()

    /** The download that counts. An older one that was called off may still be finishing. */
    private var job: Job? = null

    var state: VoiceModelState = if (files.all { file(it).isFile }) VoiceModelState.Ready else VoiceModelState.Missing
        private set(value) {
            if (field == value) return
            field = value
            for (watcher in watchers.toList()) watcher()
        }

    /** What has to be downloaded, in bytes. */
    private val download: Long get() = files.sumOf { it.bytes }

    val downloadMegabytes: Int get() = ((download + MEGABYTE / 2) / MEGABYTE).toInt()

    /** What it takes on the phone, in bytes. */
    val sizeMegabytes: Int get() = ((files.sumOf { file(it).length() } + MEGABYTE / 2) / MEGABYTE).toInt()

    /** The recognizer and the voice detector, in the order of [FILES]. */
    val paths: List<String> get() = files.map { file(it).path }

    /** [watcher] runs on the main thread after every change of [state]. */
    fun watch(watcher: () -> Unit) {
        watchers += watcher
    }

    fun unwatch(watcher: () -> Unit) {
        watchers -= watcher
    }

    fun download() {
        if (state == VoiceModelState.Ready || job != null) return
        state = VoiceModelState.Coming(0)
        job = Job().also { Thread(it, "fs-voice-model").apply { isDaemon = true }.start() }
    }

    /** Calls off a download. What has come so far is thrown away. */
    fun cancel() {
        val running = job ?: return
        running.cancelled = true
        job = null
        state = VoiceModelState.Missing
    }

    fun delete() {
        cancel()
        for (file in files) file(file).delete()
        state = VoiceModelState.Missing
    }

    private fun file(file: VoiceFile) = File(folder, file.name)

    private inner class Job : Runnable {
        @Volatile
        var cancelled = false

        private var done = 0L
        private var percent = 0

        override fun run() {
            // Each download writes files of its own, so one that was called off cannot get into the next.
            val parts = files.map { File(folder, "${it.name}.${System.nanoTime()}$PARTIAL") }
            val worked = try {
                folder.mkdirs()
                // Left behind by one that Android ended halfway.
                folder.listFiles { old -> old.name.endsWith(PARTIAL) }?.forEach { it.delete() }
                for ((file, part) in files.zip(parts)) fetch(file, part)
                true
            } catch (error: IOException) {
                Log.i(TAG, "voice model: $error")
                false
            }
            post {
                // Not called off in between, so the files are still wanted.
                if (job === this) {
                    job = null
                    val kept = worked && files.zip(parts).all { (file, part) -> part.renameTo(file(file)) }
                    state = if (kept) VoiceModelState.Ready else VoiceModelState.Failed
                }
                for (part in parts) part.delete()
            }
        }

        private fun fetch(file: VoiceFile, part: File) {
            val connection = URL(file.url).openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            // Android's own would name the phone model and the Android version.
            connection.setRequestProperty("User-Agent", AGENT)
            // The file is packed already. Otherwise Android may ask for it packed once more and hide its size.
            connection.setRequestProperty("Accept-Encoding", "identity")
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("http ${connection.responseCode}")
                val counted = Counted(connection.inputStream, MessageDigest.getInstance("SHA-256"), file.bytes)
                GZIPInputStream(counted, BUFFER).use { packed -> part.outputStream().use { packed.copyTo(it, BUFFER) } }
                counted.finish(file)
            } finally {
                connection.disconnect()
            }
        }

        /** Passes the packed bytes on, counts them for [percent] and sums them up. */
        private inner class Counted(private val from: InputStream, private val sum: MessageDigest, private val most: Long) : InputStream() {
            private var count = 0L

            override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xFF }

            override fun read(into: ByteArray, offset: Int, length: Int): Int {
                if (cancelled) throw IOException("called off")
                val size = from.read(into, offset, length)
                if (size <= 0) return size
                count += size
                if (count > most) throw IOException("more than there should be")
                sum.update(into, offset, size)
                done += size
                val now = (done * 100 / download).toInt()
                if (now > percent) {
                    percent = now
                    post { if (job === this@Job) state = VoiceModelState.Coming(now) }
                }
                return size
            }

            override fun close() = from.close()

            /** Throws when it was not [file], for example a page of the Wi-Fi's owner. */
            fun finish(file: VoiceFile) {
                val found = sum.digest().joinToString("") { "%02x".format(it) }
                if (count != file.bytes || found != file.sha256) throw IOException("${file.name} is not what it should be")
            }
        }
    }

    companion object {
        private const val TAG = "FsKeyboard"
        private const val AGENT = "FsKeyboard"
        private const val PARTIAL = ".partial"
        private const val MEGABYTE = 1_000_000L
        private const val BUFFER = 1 shl 16

        /** The commit that belongs to the version in engine/voice_net/Cargo.toml. See docs/voice.md before changing it. */
        private const val SOURCE = "https://raw.githubusercontent.com/dkaraush/tinyasr/1aeee83863b9fd795a8b994965d379735dfdab67/models"

        val FILES = listOf(
            VoiceFile("zh.tzf", "$SOURCE/zh.tzf.gz", 37_248_441, "5c381dab6ed388ac485c957835e3fe0d67edaebf00c98163b0666dabab478eea"),
            VoiceFile("silero_vad.onnx", "$SOURCE/silero_vad.onnx.gz", 1_936_861, "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13"),
        )

        /** In the folder of the version, so a later model never meets files of this one. */
        private const val FOLDER = "voice/tinyasr-11"

        @Volatile
        private var one: VoiceModel? = null

        fun of(context: Context): VoiceModel =
            one ?: VoiceModel(File(context.applicationContext.noBackupFilesDir, FOLDER)).also { one = it }
    }
}
