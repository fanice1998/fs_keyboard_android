package com.fskeyboard.ime.keyboard

import java.io.File

/**
 * The delete record: one line per press of the delete key, for finding out why a delete did nothing.
 *
 * It never holds any text from the field. A line has only: time, keyboard mode, computer keys on or off,
 * phase (down / up / repeat, or state for [state]), finger travel in dp, the judged direction, whether the finger was still on the
 * key, what was sent (or why nothing was), the English composition state (caret / length), what
 * the editor did, and the package name of the field's app.
 *
 * It lives in one file in the app's private storage, holds at most [capacity] lines (the oldest are
 * dropped), and is never uploaded, logged or sent anywhere: nothing here touches the network,
 * [CrashLog] or Logcat. Export is the user's own choice in settings.
 */
internal class DeleteLog(private val file: File?, val capacity: Int = CAPACITY) {
    private val lines = ArrayDeque<String>()
    private var dirty = false
    private var pending: Pending? = null

    /** The key side of a line. It waits for the controller's side when a delete was sent. */
    private class Pending(val head: String)

    @Volatile
    var recording = false

    init {
        load()
    }

    @Synchronized
    fun size(): Int = lines.size

    @Synchronized
    fun snapshot(): List<String> = lines.toList()

    /**
     * The key side of one delete press. [sent] is what the keyboard did: `delete`, `forward-delete`, or
     * `none:<reason>`. A `delete` line waits for [finish]; the others are written at once.
     */
    @Synchronized
    fun key(
        time: Long,
        mode: String,
        computerKeys: Boolean,
        phase: String,
        dxDp: Float,
        dyDp: Float,
        direction: String,
        onKey: Boolean,
        sent: String,
    ) {
        if (!recording) return
        flushPending()
        val head = "$time|$mode|${if (computerKeys) "computer" else "plain"}|$phase|" +
            "${dxDp.toInt()},${dyDp.toInt()}|$direction|${if (onKey) "on" else "off"}|$sent"
        if (sent == SENT_DELETE) {
            pending = Pending(head)
        } else {
            addLine("$head|-|-|-")
        }
    }

    /**
     * The controller side: [composition] is `none` or `caret/length`, [result] is what the editor did,
     * [packageName] the app that owns the field.
     */
    @Synchronized
    fun finish(composition: String, result: String, packageName: String?) {
        if (!recording) return
        val waiting = pending ?: return
        pending = null
        addLine("${waiting.head}|$composition|$result|${packageName.orEmpty().filterNot(::isSeparator)}")
    }

    /**
     * The open word of the keyboard and that of the app had come apart, and were brought together again.
     * [what] is `dropped` when the app ended the word, `mended` when a letter would have been written twice.
     */
    @Synchronized
    fun state(time: Long, mode: String, what: String, packageName: String?) {
        if (!recording) return
        addLine("$time|$mode|-|state|0,0|none|-|none|-|$what|${packageName.orEmpty().filterNot(::isSeparator)}")
    }

    private fun flushPending() {
        val waiting = pending ?: return
        pending = null
        addLine("${waiting.head}|-|unreported|-")
    }

    private fun addLine(line: String) {
        lines.addLast(line)
        while (lines.size > capacity) lines.removeFirst()
        dirty = true
    }

    @Synchronized
    fun clear() {
        lines.clear()
        pending = null
        dirty = false
        runCatching { file?.delete() }
    }

    @Synchronized
    fun reload() {
        lines.clear()
        pending = null
        dirty = false
        load()
    }

    /** Writes the record when it changed. Call it off the key path. */
    @Synchronized
    fun save() {
        val target = file ?: return
        flushPending()
        if (!dirty) return
        val text = StringBuilder(lines.size * 64)
        for (line in lines) text.append(line).append('\n')
        runCatching {
            val temp = File(target.parentFile, target.name + ".tmp")
            temp.writeText(text.toString(), Charsets.UTF_8)
            if (!temp.renameTo(target)) {
                target.writeText(text.toString(), Charsets.UTF_8)
                temp.delete()
            }
            dirty = false
        }
    }

    private fun load() {
        val source = file?.takeIf { it.isFile } ?: return
        runCatching {
            source.bufferedReader(Charsets.UTF_8).useLines { all ->
                for (line in all) {
                    if (line.count { it == '|' } != FIELDS - 1) continue
                    lines.addLast(line)
                    if (lines.size > capacity) lines.removeFirst()
                }
            }
        }
    }

    companion object {
        const val CAPACITY = 500
        const val FILE_NAME = "delete-log.txt"
        const val SENT_DELETE = "delete"
        const val SENT_FORWARD = "forward-delete"
        private const val FIELDS = 11

        private fun isSeparator(ch: Char): Boolean = ch == '|' || ch == '\n' || ch == '\r'

        fun count(file: File): Int {
            if (!file.isFile) return 0
            return runCatching { file.bufferedReader(Charsets.UTF_8).useLines { it.count { line -> line.isNotEmpty() } } }
                .getOrDefault(0)
        }

        /** Password and one-time-code fields are never recorded. */
        fun shouldRecord(enabled: Boolean, inputType: Int, otpField: Boolean): Boolean {
            if (!enabled || otpField) return false
            return !TouchLog.isPasswordInputType(inputType)
        }
    }
}
