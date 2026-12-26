package com.fskeyboard.ime.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import java.io.File

/**
 * One zhuyin touch, kept only on this phone.
 * [key] is the key the touch was judged to be. [dx] and [dy] are the offset from that key's
 * centre in the key's own width and height. [deleted] is set when backspace removed it.
 * [intended] is the key the finally chosen reading had at that place; empty when it is not known.
 */
internal class TouchSample(
    val key: String,
    val dx: Float,
    val dy: Float,
    var deleted: Boolean = false,
    var intended: String = "",
)

/**
 * The touch record. It lives in one file in the app's private storage, holds at most [capacity]
 * samples (the oldest are dropped), and is never uploaded, logged or sent anywhere: nothing here
 * touches the network, [CrashLog] or Logcat.
 *
 * Nothing is recorded while [recording] is false. The service turns it off when the setting is
 * off and for a password field ([isPasswordInputType]).
 */
internal class TouchLog(private val file: File?, val capacity: Int = CAPACITY) {
    private val samples = ArrayDeque<TouchSample>()

    /** Samples of the composition still open, in key order, waiting for the chosen reading. */
    private val open = ArrayList<TouchSample>()

    /** Samples whose reading was chosen, of the composition that is not sent yet. */
    private val chosen = ArrayList<TouchSample>()

    /** Samples of the text sent last, for each of its characters. */
    private var sent: List<List<TouchSample>> = emptyList()
    private var dirty = false

    /** Goes up on every change, so a [ConfusionModel] built from this log knows it is stale. */
    @Volatile
    var version = 0
        private set

    /** Goes up when the record is cleared or read again, so a cached model must be dropped at once. */
    @Volatile
    var epoch = 0
        private set

    @Volatile
    var recording = false

    init {
        load()
    }

    @Synchronized
    fun size(): Int = samples.size

    @Synchronized
    fun snapshot(): List<TouchSample> = samples.toList()

    /** Adds a touch. False when nothing is being recorded. */
    @Synchronized
    fun record(key: String, dx: Float, dy: Float): Boolean {
        if (!recording || key.isEmpty() || !dx.isFinite() || !dy.isFinite()) return false
        val sample = TouchSample(key, dx, dy)
        samples.addLast(sample)
        while (samples.size > capacity) samples.removeFirst()
        open.add(sample)
        if (open.size > MAX_OPEN) open.removeAt(0)
        dirty = true
        version++
        return true
    }

    /** Backspace removed the last key of the open composition. */
    @Synchronized
    fun markDeleted() {
        val last = open.removeLastOrNull() ?: return
        last.deleted = true
        dirty = true
        version++
    }

    /** The composition ended without a chosen reading to compare with. */
    @Synchronized
    fun endRun() {
        open.clear()
        chosen.clear()
    }

    /**
     * The user picked [used] for the keys [typed]. A key whose place holds another glyph in [used]
     * was pressed for that other key. Nothing is learned when the two do not line up, for example
     * after a layer-1 repair changed the typed keys.
     */
    @Synchronized
    fun resolve(typed: String, used: String) {
        if (typed.isEmpty() || open.size < typed.length) return
        val head = open.subList(0, typed.length)
        val aligned = typed.length == used.length && head.indices.all { head[it].key == typed[it].toString() }
        if (aligned) {
            for (index in head.indices) head[index].intended = used[index].toString()
            chosen += head
            dirty = true
            version++
        }
        open.subList(0, typed.length).clear()
    }

    /**
     * The chosen readings were sent, with [keys] keys behind each character. [deleted] characters of the text sent
     * before were deleted first. When these keys are the deleted ones but for a single key, that one was a slip.
     * When they are the very same keys, none was, whatever the text sent before made of them.
     */
    @Synchronized
    fun sent(keys: List<Int>, deleted: Int) {
        val now = ArrayList<List<TouchSample>>(keys.size)
        if (chosen.size == keys.sum()) {
            var at = 0
            for (count in keys) now += chosen.subList(at, at + count).toList().also { at += count }
        }
        if (deleted in 1..sent.size) correct(sent.takeLast(deleted).flatten(), now.flatten())
        sent = now
        chosen.clear()
    }

    private fun correct(before: List<TouchSample>, now: List<TouchSample>) {
        // One key alone may as well be another word.
        if (before.size < 2 || now.size < before.size) return
        if (before.indices.count { before[it].key != now[it].intended } > 1) return
        for (index in before.indices) before[index].intended = now[index].intended
        dirty = true
        version++
    }

    /** Forgets every sample, in memory and on disk. */
    @Synchronized
    fun clear() {
        samples.clear()
        endRun()
        sent = emptyList()
        dirty = false
        version++
        epoch++
        runCatching { file?.delete() }
    }

    /** Reads the file again, for example after settings cleared it. */
    @Synchronized
    fun reload() {
        samples.clear()
        endRun()
        sent = emptyList()
        load()
        version++
        epoch++
    }

    /** Writes the record when it changed. Call it off the key path. */
    @Synchronized
    fun save() {
        val target = file ?: return
        if (!dirty) return
        val text = StringBuilder(samples.size * 24)
        for (sample in samples) {
            text.append(sample.key).append('\t')
                .append(sample.dx).append('\t')
                .append(sample.dy).append('\t')
                .append(if (sample.deleted) '1' else '0').append('\t')
                .append(sample.intended).append('\n')
        }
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
            source.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    val cols = line.split('\t')
                    if (cols.size < 5) continue
                    val dx = cols[1].toFloatOrNull() ?: continue
                    val dy = cols[2].toFloatOrNull() ?: continue
                    if (cols[0].isEmpty() || !dx.isFinite() || !dy.isFinite()) continue
                    samples.addLast(TouchSample(cols[0], dx, dy, cols[3] == "1", cols[4]))
                    if (samples.size > capacity) samples.removeFirst()
                }
            }
        }
    }

    companion object {
        const val CAPACITY = 20_000
        const val FILE_NAME = "touch-log.tsv"
        private const val MAX_OPEN = 64

        /** How many samples the file holds, without opening a log. */
        fun count(file: File): Int {
            if (!file.isFile) return 0
            return runCatching { file.bufferedReader(Charsets.UTF_8).useLines { it.count { line -> line.isNotEmpty() } } }
                .getOrDefault(0)
        }

        /** Password, visible password, web password and numeric password fields are never recorded. */
        fun isPasswordInputType(inputType: Int): Boolean {
            val clazz = inputType and InputType.TYPE_MASK_CLASS
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            return when (clazz) {
                InputType.TYPE_CLASS_TEXT ->
                    variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                        variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                        variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
                else -> false
            }
        }

        /**
         * Whether a field may be recorded when the setting is [enabled]. The keys are kept in the order they
         * were pressed, so password and no-personalized-learning (incognito) fields are never recorded.
         */
        fun shouldRecord(enabled: Boolean, inputType: Int, imeOptions: Int = 0): Boolean =
            enabled && !isPasswordInputType(inputType) && imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0
    }
}
