package com.fskeyboard.ime

import java.io.File
import java.io.IOException

/**
 * What of the [CrashLog] may go into a mail: the time, the kinds of error and the places in the code.
 * The message of an exception can hold what was typed, so a line goes in only when it has the form of one of these.
 */
internal object CrashSummary {
    /** The first frames say where it broke. A stack overflow has a thousand of them. */
    const val MAX_FRAMES = 30
    const val MAX_CHARS = 8_000

    // Written out, because \w and \d also match Chinese letters and digits on Android.
    private const val NAME = "[A-Za-z0-9_$]+"
    private val TIME = Regex("""([0-9TZ:.-]{20,40}) thread=.*""")
    private val ERROR = Regex("""\s*(Caused by: |Suppressed: )?((?:$NAME\.)+$NAME(?:Exception|Error|Throwable|Violation))(?:: .*)?""")
    private val FRAME = Regex("""\s*at ([A-Za-z0-9_$.<>/@-]+\([A-Za-z0-9_$. -]*(?::[0-9]+)?\))""")

    /** Null when there is no crash, or nothing in it that may be shown. */
    fun read(filesDir: File): String? = try {
        CrashLog.file(filesDir).takeIf { it.isFile }?.useLines(block = ::of)
    } catch (_: IOException) {
        null
    }

    fun of(lines: Sequence<String>): String? {
        val out = StringBuilder()
        var found = false
        var frames = 0
        for ((at, line) in lines.withIndex()) {
            val error = ERROR.matchEntire(line)
            // Any other line without "Caused by" is a message that goes on.
            if (error != null && (at == 1 || error.groupValues[1].isNotEmpty())) {
                out.append(error.groupValues[1]).append(error.groupValues[2]).append('\n')
                found = true
                frames = 0
            } else if (at == 0) {
                TIME.matchEntire(line)?.let { out.append(it.groupValues[1]).append('\n') }
            } else {
                val frame = FRAME.matchEntire(line) ?: continue
                found = true
                if (frames++ < MAX_FRAMES) out.append("  at ").append(frame.groupValues[1]).append('\n')
            }
            if (out.length > MAX_CHARS) break
        }
        return if (found) out.toString().take(MAX_CHARS).trimEnd() else null
    }
}
