package com.fskeyboard.ime.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import java.io.File

/**
 * The selection record: one line per zhuyin composition that was sent, `context|sentence|zhuyin|first|picks`,
 * the same columns as `data/eval/bopomola`. It is for training and measuring the select model.
 *
 * It lives in one file in the app's private storage, holds at most [capacity] lines (the oldest are
 * dropped), and is never uploaded, logged or sent anywhere: nothing here touches the network,
 * [CrashLog] or Logcat. Export is the user's own choice in settings.
 *
 * Nothing is recorded while [recording] is false. The service turns it off when the setting is off
 * and for fields [shouldRecord] refuses.
 */
internal class SelectionLog(private val file: File?, val capacity: Int = CAPACITY) {
    private val lines = ArrayDeque<String>()
    private var dirty = false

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
     * Adds one sent composition. False when nothing is recorded: not recording, nothing sent, or a
     * field that cannot be written on one line. [context] only loses what lies before its last
     * `|` or line break, so it stays the text next to the composition.
     */
    @Synchronized
    fun record(context: String, sentence: String, zhuyin: String, first: String, picks: Int): Boolean {
        val line = format(context, sentence, zhuyin, first, picks) ?: return false
        addLine(line)
        return true
    }

    /** The newest line, or null when there is none. */
    @Synchronized
    fun lastLine(): String? = lines.lastOrNull()

    /**
     * Swaps the newest line for a corrected one, only when that line is still [expected].
     * When it is not (or the log is empty), the corrected line is added and no other line is touched.
     * False when nothing is recorded, as for [record].
     */
    @Synchronized
    fun replaceLast(
        expected: String,
        context: String,
        sentence: String,
        zhuyin: String,
        first: String,
        picks: Int,
    ): Boolean {
        val line = format(context, sentence, zhuyin, first, picks) ?: return false
        if (lines.isNotEmpty() && lines.last() == expected) {
            lines.removeLast()
            lines.addLast(line)
            dirty = true
        } else {
            addLine(line)
        }
        return true
    }

    private fun format(context: String, sentence: String, zhuyin: String, first: String, picks: Int): String? {
        if (!recording || sentence.isEmpty() || zhuyin.isEmpty()) return null
        if (sentence.any(::isSeparator) || zhuyin.any(::isSeparator) || first.any(::isSeparator)) return null
        val near = context.takeLast(CONTEXT_CHARS)
        val cut = near.indexOfLast(::isSeparator)
        val kept = if (cut >= 0) near.substring(cut + 1) else near
        return "$kept|$sentence|$zhuyin|$first|${picks.coerceAtLeast(0)}"
    }

    private fun addLine(line: String) {
        lines.addLast(line)
        while (lines.size > capacity) lines.removeFirst()
        dirty = true
    }

    /** Forgets every line, in memory and on disk. */
    @Synchronized
    fun clear() {
        lines.clear()
        dirty = false
        runCatching { file?.delete() }
    }

    /** Reads the file again, for example after settings cleared it. */
    @Synchronized
    fun reload() {
        lines.clear()
        dirty = false
        load()
    }

    /** Writes the record when it changed. Call it off the key path. */
    @Synchronized
    fun save() {
        val target = file ?: return
        if (!dirty) return
        val text = StringBuilder(lines.size * 48)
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
                    if (line.count { it == '|' } != 4) continue
                    lines.addLast(line)
                    if (lines.size > capacity) lines.removeFirst()
                }
            }
        }
    }

    companion object {
        /** About 1.3 MB of text at the length people type. */
        const val CAPACITY = 20_000
        const val CONTEXT_CHARS = 20
        const val FILE_NAME = "selection-log.txt"

        private fun isSeparator(ch: Char): Boolean = ch == '|' || ch == '\n' || ch == '\r'

        /** How many lines the file holds, without opening a log. */
        fun count(file: File): Int {
            if (!file.isFile) return 0
            return runCatching { file.bufferedReader(Charsets.UTF_8).useLines { it.count { line -> line.isNotEmpty() } } }
                .getOrDefault(0)
        }

        /** One syllable as the evaluation files write it: the tone mark after the body, 輕聲 before it. */
        fun syllableText(body: String, tone: ZhuyinTone): String =
            if (tone == ZhuyinTone.NEUTRAL) tone.mark + body else body + tone.mark

        /** Email, web email and URL fields hold addresses, not sentences. */
        fun isAddressInputType(inputType: Int): Boolean {
            if (inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
            return when (inputType and InputType.TYPE_MASK_VARIATION) {
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_URI,
                -> true
                else -> false
            }
        }

        /**
         * Whether a field may be recorded when the setting is [enabled]. Password, one-time code
         * ([otpField]), no-personalized-learning (incognito) and address fields are never recorded.
         */
        fun shouldRecord(enabled: Boolean, inputType: Int, imeOptions: Int, otpField: Boolean): Boolean {
            if (!enabled || otpField) return false
            if (TouchLog.isPasswordInputType(inputType) || isAddressInputType(inputType)) return false
            return imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0
        }
    }
}
