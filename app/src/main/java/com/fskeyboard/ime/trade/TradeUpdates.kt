package com.fskeyboard.ime.trade

import android.content.Context
import com.fskeyboard.ime.decoder.TradeWord
import com.fskeyboard.ime.feixue.ListDownload
import com.fskeyboard.ime.settings.KeyboardPreferences
import java.io.File
import java.io.IOException
import java.time.LocalDate

/**
 * The lists of all trades in one file, as .github/workflows/update-trade-words.yml makes it every month.
 *
 * Its first line is `# fs-trade-words 1 2026-12-26`: the format and the day. `## it` starts the list of a trade,
 * with rows as in the packaged ones. Other lines with `#` in front are comments.
 */
internal object TradeFile {
    const val FORMAT = 1

    /** A list much shorter than this means that something broke. */
    private const val LEAST_WORDS = 100
    private const val SECTION = "## "
    private val HEADER = Regex("""# fs-trade-words (\d+) (\d{4}-\d{2}-\d{2})""")

    /** The day in the first line of such a file. Throws when it is something else. */
    fun date(line: String): LocalDate {
        val (format, date) = HEADER.matchEntire(line.trim())?.destructured ?: throw IOException("not the trades' words")
        if (format.toInt() != FORMAT) throw IOException("trades' words in format $format")
        return LocalDate.parse(date)
    }

    /** The lists of [trades]. Throws when one of them is missing. */
    fun parse(lines: Sequence<String>, trades: Collection<Trade>): Map<Trade, List<TradeWord>> {
        val rows = trades.associateWith { ArrayList<String>() }
        var into: MutableList<String>? = null
        lines.forEachIndexed { at, line ->
            when {
                at == 0 -> date(line)
                line.startsWith(SECTION) -> into = rows.entries.firstOrNull { it.key.id == line.substring(SECTION.length).trim() }?.value
                else -> into?.add(line)
            }
        }
        return rows.mapValues { (trade, own) ->
            val words = TradeWord.parse(own.asSequence()).filter { it.reading.size == it.text.length }
            if (words.size < LEAST_WORDS) throw IOException("only ${words.size} words of ${trade.id}")
            words
        }
    }
}

/**
 * Asks once a week whether this month's file is out, while a trade is on. Everybody gets the same file with every
 * trade in it, so the request does not tell which ones are on.
 */
internal class TradeUpdates(
    context: Context,
    url: String = "https://raw.githubusercontent.com/fanice1998/fs_keyboard_android/trade-words/words.tsv",
    now: () -> Long = System::currentTimeMillis,
    post: (Runnable) -> Unit = ListDownload.ON_MAIN,
) {
    private val settings = KeyboardPreferences(context)
    private val download = ListDownload(
        context, "fs-trade-words", FILE, url, CHECK_INTERVAL_MS, { TradeFile.parse(it.lineSequence(), Trade.entries) }, now, post,
    )
    private val file: File get() = download.file

    /** From which day the downloaded file is. Null while there is none. */
    fun date(): LocalDate? =
        if (file.isFile) runCatching { TradeFile.date(file.useLines { it.first() }) }.getOrNull() else null

    /** What was downloaded for [trades]. Null when there is nothing to use. */
    fun words(trades: Collection<Trade>): Map<Trade, List<TradeWord>>? =
        if (file.isFile) runCatching { file.useLines { TradeFile.parse(it, trades) } }.getOrNull() else null

    /** [onChanged] runs on the main thread, only when another file came. */
    fun maybeUpdate(onChanged: () -> Unit) {
        if (settings.updatesTrades() && settings.trades().isNotEmpty()) download.maybeUpdate(onChanged)
    }

    internal fun waitUntil(time: Long) = download.waitUntil(time)

    internal fun update(): Boolean = download.update()

    companion object {
        const val FILE = "trade-words.tsv"
        const val CHECK_INTERVAL_MS = 7L * 24 * 60 * 60 * 1000
    }
}

/** The words of the trades: this month's when they were downloaded, else the packaged ones. */
internal class TradeLists(private val context: Context) {
    fun read(trades: Collection<Trade>): Map<Trade, List<TradeWord>> = when {
        trades.isEmpty() -> emptyMap()
        else -> TradeUpdates(context).words(trades) ?: trades.associateWith { it.packaged(context.assets) }
    }

    fun read(trade: Trade): List<TradeWord> = read(listOf(trade)).getValue(trade)
}
