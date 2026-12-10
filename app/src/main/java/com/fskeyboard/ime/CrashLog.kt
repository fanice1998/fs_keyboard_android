package com.fskeyboard.ime

import android.content.Context
import android.content.pm.ApplicationInfo
import java.io.File
import java.io.PrintWriter
import java.io.RandomAccessFile
import java.io.StringWriter
import java.time.Instant

/**
 * Debug builds keep the last uncaught stack trace at [FILE_NAME] under filesDir.
 * Release builds do not install the handler and do not write the file.
 */
internal object CrashLog {
    const val FILE_NAME = "crash/last-crash.txt"

    /** Settings and the debug launcher show this much of the file, from the end. */
    const val MAX_READ_BYTES = 20 * 1024

    fun file(filesDir: File): File = File(filesDir, FILE_NAME)

    fun format(threadName: String, error: Throwable, atMillis: Long): String {
        val stamp = Instant.ofEpochMilli(atMillis).toString()
        val trace = StringWriter()
        error.printStackTrace(PrintWriter(trace))
        return "$stamp thread=$threadName\n$trace"
    }

    fun write(filesDir: File, threadName: String, error: Throwable, atMillis: Long = System.currentTimeMillis()) {
        val dest = file(filesDir)
        dest.parentFile?.mkdirs()
        val partial = File(dest.parentFile, "${dest.name}.partial")
        partial.writeText(format(threadName, error, atMillis))
        if (!partial.renameTo(dest)) {
            partial.copyTo(dest, overwrite = true)
            partial.delete()
        }
    }

    fun read(filesDir: File): String? {
        val dest = file(filesDir)
        if (!dest.isFile) return null
        return try {
            RandomAccessFile(dest, "r").use { input ->
                val length = input.length()
                if (length <= 0L) return ""
                val start = (length - MAX_READ_BYTES).coerceAtLeast(0L)
                val count = (length - start).toInt()
                val bytes = ByteArray(count)
                input.seek(start)
                input.readFully(bytes)
                String(bytes, Charsets.UTF_8)
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Adds a line at the end. [read] keeps the tail, so a later note stays visible. */
    fun appendNote(filesDir: File, line: String) {
        try {
            val dest = file(filesDir)
            dest.parentFile?.mkdirs()
            dest.appendText("${Instant.now()} $line\n")
        } catch (_: Exception) {
            // A note is diagnostic. Startup must continue when the disk is full.
        }
    }

    fun install(context: Context) {
        if (!isDebuggable(context)) return
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous is Recorder) return
        val dir = context.applicationContext.filesDir
        Thread.setDefaultUncaughtExceptionHandler(Recorder(dir, previous))
    }

    fun isDebuggable(context: Context): Boolean {
        return context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    }

    internal class Recorder(
        private val filesDir: File,
        private val previous: Thread.UncaughtExceptionHandler?,
        private val clock: () -> Long = { System.currentTimeMillis() },
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, error: Throwable) {
            try {
                write(filesDir, thread.name, error, clock())
            } catch (_: Throwable) {
                // The process is already dying. A failed write must not hide the original crash.
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
