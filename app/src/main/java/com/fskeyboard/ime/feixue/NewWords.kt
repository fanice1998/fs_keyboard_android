package com.fskeyboard.ime.feixue

import android.content.Context
import com.fskeyboard.ime.decoder.AddedWord
import com.fskeyboard.ime.settings.KeyboardPreferences
import java.io.IOException
import java.time.LocalDate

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

/** Keeps the newest [NewWordList] on the phone. It asks for it once a day when the keyboard opens. */
internal class NewWords(
    context: Context,
    url: String = "https://raw.githubusercontent.com/fanice1998/fs_keyboard_android/new-words/words.tsv",
    now: () -> Long = System::currentTimeMillis,
    post: (Runnable) -> Unit = ListDownload.ON_MAIN,
) {
    private val settings = KeyboardPreferences(context)
    private val download = ListDownload(context, "fs-new-words", FILE, url, CHECK_INTERVAL_MS, { NewWordList.parse(it) }, now, post)

    /** What the engine uses. Nothing while the switch is off. */
    fun words(): List<AddedWord> = if (settings.newWordsEnabled()) list()?.words.orEmpty() else emptyList()

    /** The list on the phone, used or not. Reads the file. */
    fun list(): NewWordList? =
        if (download.file.isFile) runCatching { NewWordList.parse(download.file.readText()) }.getOrNull() else null

    /** Asks for a newer list when a day has passed. [onChanged] runs on the main thread, only when one came. */
    fun maybeUpdate(onChanged: () -> Unit) {
        if (settings.newWordsEnabled()) download.maybeUpdate(onChanged)
    }

    /** Does not ask before [time]. */
    internal fun waitUntil(time: Long) = download.waitUntil(time)

    /** Whether another list came. Not on the main thread. */
    internal fun update(): Boolean = download.update()

    companion object {
        const val FILE = "new-words.tsv"

        /** The list is made once a day. A little less than that, so the check does not move later every day. */
        const val CHECK_INTERVAL_MS = 20L * 60 * 60 * 1000
    }
}
