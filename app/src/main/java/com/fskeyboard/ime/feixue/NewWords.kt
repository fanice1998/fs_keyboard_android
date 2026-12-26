package com.fskeyboard.ime.feixue

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.fskeyboard.ime.decoder.AddedWord
import com.fskeyboard.ime.settings.KeyboardPreferences
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The list of new words that .github/workflows/update-lexicon.yml makes every day, see docs/new-words.md.
 *
 * Its first line is `# fs-new-words 1 2026-12-26`: the format and the day. Other lines with `#` in front are
 * comments. A row is word, reading (a space between syllables), P(word) and P(reading | word), with tabs between.
 */
internal class NewWordList(val date: LocalDate, val words: List<AddedWord>) {
    /** Words, not readings. */
    val size: Int get() = words.distinctBy { it.text }.size

    companion object {
        const val FORMAT = 1
        private const val MOST_ROWS = 40_000

        /** No row may say that its word is more common than this, so a broken list cannot push everyday words away. */
        const val MOST_CHANCE = 1e-5f
        private val HEADER = Regex("""# fs-new-words (\d+) (\d{4}-\d{2}-\d{2})""")

        /** Throws when [text] is not such a list. A row that says nothing readable is left out. */
        fun parse(text: String): NewWordList {
            val lines = text.lineSequence()
            val (format, date) = HEADER.matchEntire(lines.first().trim())?.destructured ?: throw IOException("not a list of new words")
            if (format.toInt() != FORMAT) throw IOException("new words in format $format")
            val words = lines.filter { it.isNotBlank() && !it.startsWith("#") }.take(MOST_ROWS).mapNotNull(::row).toList()
            if (words.isEmpty()) throw IOException("an empty list of new words")
            return NewWordList(LocalDate.parse(date), words)
        }

        private fun row(line: String): AddedWord? {
            val columns = line.split('\t')
            if (columns.size < 4) return null
            val (text, reading) = columns
            val chance = columns[2].toFloatOrNull()?.takeIf { it > 0 } ?: return null
            val share = columns[3].toFloatOrNull()?.takeIf { it > 0 && it <= 1 } ?: return null
            val syllables = reading.split(' ')
            if (text.isEmpty() || !text.all { it in '\u4E00'..'\u9FFF' } || syllables.size != text.length) return null
            return AddedWord(text, syllables, minOf(chance, MOST_CHANCE), share)
        }
    }
}

/**
 * Keeps the newest [NewWordList] on the phone. It asks for it once a day when the keyboard opens. The request is
 * the same for everybody: it names neither the phone nor the version, and nothing about what was typed.
 */
internal class NewWords(
    context: Context,
    private val url: String = "https://raw.githubusercontent.com/fanice1998/fs_keyboard_android/new-words/words.tsv",
    private val now: () -> Long = System::currentTimeMillis,
    private val post: (Runnable) -> Unit = { Handler(Looper.getMainLooper()).post(it) },
) {
    private val app = context.applicationContext
    private val settings = KeyboardPreferences(app)
    private val prefs = app.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    // Not in the backup: another phone downloads its own.
    private val file = File(app.noBackupFilesDir, FILE)

    /** What the engine uses. Nothing while the switch is off. */
    fun words(): List<AddedWord> = if (settings.newWordsEnabled()) list()?.words.orEmpty() else emptyList()

    /** The list on the phone, used or not. Reads the file. */
    fun list(): NewWordList? = if (file.isFile) runCatching { NewWordList.parse(file.readText()) }.getOrNull() else null

    /** Asks for a newer list when a day has passed. [onChanged] runs on the main thread, only when one came. */
    fun maybeUpdate(onChanged: () -> Unit) {
        if (!settings.newWordsEnabled() || now() < prefs.getLong(KEY_NEXT, 0L)) return
        if (!running.compareAndSet(false, true)) return
        Thread({
            try {
                if (update()) post(Runnable { onChanged() })
            } finally {
                running.set(false)
            }
        }, "fskeyboard-new-words").apply { isDaemon = true }.start()
    }

    /** Does not ask before [time]. */
    internal fun waitUntil(time: Long) = prefs.edit().putLong(KEY_NEXT, time).apply()

    /** Whether another list came. Not on the main thread. */
    internal fun update(): Boolean {
        var wait = AFTER_FAILURE_MS
        return try {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            // Android's own would name the phone model and the Android version.
            connection.setRequestProperty("User-Agent", AGENT)
            val known = prefs.getString(KEY_TAG, null)
            if (known != null && file.isFile) connection.setRequestProperty("If-None-Match", known)
            try {
                val changed = when (connection.responseCode) {
                    HttpURLConnection.HTTP_NOT_MODIFIED -> false
                    HttpURLConnection.HTTP_OK -> {
                        val bytes = connection.inputStream.use { it.readAtMost(MOST_BYTES) }
                        // Throws when it is something else, for example a page of the Wi-Fi's owner.
                        NewWordList.parse(bytes.decodeToString())
                        save(bytes)
                        prefs.edit().putString(KEY_TAG, connection.getHeaderField("ETag")).apply()
                        true
                    }
                    else -> throw IOException("new words http ${connection.responseCode}")
                }
                wait = CHECK_INTERVAL_MS
                changed
            } finally {
                connection.disconnect()
            }
        } catch (error: Exception) {
            // Offline, or not a list. The old one stays.
            Log.i(TAG, "no new words: $error")
            false
        } finally {
            waitUntil(now() + wait)
        }
    }

    private fun save(bytes: ByteArray) {
        val partial = File(file.path + ".partial")
        partial.writeBytes(bytes)
        if (!partial.renameTo(file)) throw IOException("could not save the new words")
    }

    private fun InputStream.readAtMost(most: Int): ByteArray {
        val read = ByteArrayOutputStream()
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val count = read(buffer)
            if (count < 0) return read.toByteArray()
            read.write(buffer, 0, count)
            if (read.size() > most) throw IOException("the list of new words is too long")
        }
    }

    companion object {
        private const val TAG = "FsKeyboard"
        private const val NAME = "fsnewwords"
        private const val KEY_NEXT = "nextCheckAt"
        private const val KEY_TAG = "etag"
        private const val AGENT = "FsKeyboard"
        const val FILE = "new-words.tsv"

        /** The list is made once a day. A little less than that, so the check does not move later every day. */
        const val CHECK_INTERVAL_MS = 20L * 60 * 60 * 1000
        const val AFTER_FAILURE_MS = 60L * 60 * 1000
        private const val MOST_BYTES = 3_000_000

        /** One download at a time in this process. */
        private val running = AtomicBoolean()
    }
}
