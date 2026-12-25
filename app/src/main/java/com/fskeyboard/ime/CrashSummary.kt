package com.fskeyboard.ime

import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.Collections
import java.util.IdentityHashMap

/**
 * The last crash as it may go into a mail: the time, the version, the kinds of error and the places in the code.
 * Every build keeps it. The message of an exception can hold what was typed, so it is never read here.
 *
 * R8 renames the code of a release build. docs/crash-record.md says how to read such a record.
 */
internal object CrashSummary {
    const val FILE_NAME = "crash/last-crash-summary.txt"

    /** The first frames say where it broke. A stack overflow has a thousand of them. */
    const val MAX_FRAMES = 30
    const val MAX_CHARS = 8_000

    private val MAPPING = Regex("(r8-map-id-[0-9a-f]{7})[0-9a-f]*")

    fun file(filesDir: File): File = File(filesDir, FILE_NAME)

    fun format(error: Throwable, version: String, atMillis: Long): String {
        val out = StringBuilder("${Instant.ofEpochMilli(atMillis)} $version\n")
        val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        fun add(error: Throwable, role: String) {
            if (out.length >= MAX_CHARS || !seen.add(error)) return
            out.append(role).append(error.javaClass.name).append('\n')
            for (frame in error.stackTrace.take(MAX_FRAMES)) out.append("  at ").append(short(frame.toString())).append('\n')
            for (other in error.suppressed) add(other, "Suppressed: ")
            error.cause?.let { add(it, "Caused by: ") }
        }
        add(error, "")
        return out.toString().take(MAX_CHARS).trimEnd()
    }

    /** In a release build R8 puts the 64 digits of its mapping where the file name was. The first few tell which one. */
    internal fun short(frame: String): String = MAPPING.replace(frame, "$1")

    fun write(filesDir: File, error: Throwable, version: String, atMillis: Long) {
        CrashLog.replace(file(filesDir), format(error, version, atMillis))
    }

    fun read(filesDir: File): String? = try {
        file(filesDir).takeIf { it.isFile }?.readText()?.takeIf { it.isNotBlank() }
    } catch (_: IOException) {
        null
    }
}
