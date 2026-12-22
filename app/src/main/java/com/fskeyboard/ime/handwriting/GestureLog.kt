package com.fskeyboard.ime.handwriting

import java.io.File

/**
 * The pen gesture record: one line per single pen stroke that was sent, for finding out why a scribble
 * was not taken as a delete.
 *
 * It never holds any text from the field, only numbers and reasons: time, which handwriting gestures
 * the editor supports, how many character boxes each source gave, the stroke's size in character
 * heights, turns, path ratio, overlap, the verdict with its reason and what the editor answered.
 *
 * Like [com.fskeyboard.ime.keyboard.DeleteLog] it is one file in the app's private storage, holds at
 * most [capacity] lines, and is never uploaded, logged or sent anywhere. Export is the user's choice.
 */
internal class GestureLog(private val file: File?, val capacity: Int = CAPACITY) {
    private val lines = ArrayDeque<String>()

    @Volatile
    var recording = false

    init {
        load()
    }

    @Synchronized
    fun size(): Int = lines.size

    @Synchronized
    fun snapshot(): List<String> = lines.toList()

    @Synchronized
    fun add(line: String) {
        if (!recording) return
        lines.addLast(line.replace('\n', ' ').replace('\r', ' '))
        while (lines.size > capacity) lines.removeFirst()
        save()
    }

    @Synchronized
    fun clear() {
        lines.clear()
        runCatching { file?.delete() }
    }

    private fun save() {
        val target = file ?: return
        val text = StringBuilder(lines.size * 120)
        for (line in lines) text.append(line).append('\n')
        runCatching {
            val temp = File(target.parentFile, target.name + ".tmp")
            temp.writeText(text.toString(), Charsets.UTF_8)
            if (!temp.renameTo(target)) {
                target.writeText(text.toString(), Charsets.UTF_8)
                temp.delete()
            }
        }
    }

    private fun load() {
        val source = file?.takeIf { it.isFile } ?: return
        runCatching {
            source.bufferedReader(Charsets.UTF_8).useLines { all ->
                for (line in all) {
                    if (line.isEmpty()) continue
                    lines.addLast(line)
                    if (lines.size > capacity) lines.removeFirst()
                }
            }
        }
    }

    companion object {
        const val CAPACITY = 300
        const val FILE_NAME = "gesture-log.txt"

        fun count(file: File): Int {
            if (!file.isFile) return 0
            return runCatching { file.bufferedReader(Charsets.UTF_8).useLines { it.count { line -> line.isNotEmpty() } } }
                .getOrDefault(0)
        }
    }
}
