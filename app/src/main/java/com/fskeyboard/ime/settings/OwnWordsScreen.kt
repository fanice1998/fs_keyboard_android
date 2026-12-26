package com.fskeyboard.ime.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.view.View
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.fskeyboard.ime.R
import com.fskeyboard.ime.decoder.TradeWord
import com.fskeyboard.ime.decoder.WordPack
import com.fskeyboard.ime.feixue.Feixue
import com.fskeyboard.ime.trade.OwnWordFile
import com.fskeyboard.ime.trade.OwnWords
import com.fskeyboard.ime.ui.dp
import java.io.IOException
import java.text.NumberFormat
import kotlin.concurrent.thread

/** What a row says about the user's own list: the file and how many words it has. */
internal fun ownWordsSummary(activity: Activity, prefs: KeyboardPreferences): String {
    val name = prefs.ownWordsName() ?: return activity.getString(R.string.own_words_row)
    return activity.getString(R.string.own_words_have, name, NumberFormat.getIntegerInstance().format(prefs.ownWordsCount()))
}

/** Takes in a file with words of the user's own, and shows how they are read. */
internal class OwnWordsScreen(
    activity: Activity,
    prefs: KeyboardPreferences,
    onBack: () -> Unit,
    private val request: Int,
) : SettingsScreen(activity, prefs) {
    override val view = SettingsPageView(activity, R.id.page_own_words, s(R.string.own_words_title), onBack)
    private val own = OwnWords(activity.applicationContext)
    private lateinit var on: Switch
    private lateinit var pick: SettingsLink
    private lateinit var remove: SettingsLink
    private lateinit var listed: SettingsSection
    private lateinit var words: TextView

    init {
        view.section(0) {
            card {
                on = switch(R.id.own_words_switch, R.string.trade_on, R.string.own_words_row, false) { if (it != prefs.ownWordsOn()) prefs.setOwnWordsOn(it) }
                pick = link(R.id.own_words_pick, 0, R.string.own_words_pick) { pickFile() }
                remove = link(R.id.own_words_remove, 0, R.string.own_words_remove) { remove() }
            }
            note(R.string.own_words_note)
        }
        view.section(R.string.own_words_listed) {
            listed = this
            card {
                words = SettingsKit.note(activity).apply {
                    id = R.id.own_words_list
                    textSize = 16f
                    val pad = activity.dp(SettingsKit.ROW_PAD_DP)
                    setPadding(pad, activity.dp(12), pad, activity.dp(12))
                }
                addView(words, SettingsKit.fullWidth())
            }
        }
        show()
    }

    override fun onShown() = show()

    private fun show() {
        val have = prefs.ownWordsName() != null
        val shown = if (have) View.VISIBLE else View.GONE
        on.visibility = shown
        on.isChecked = prefs.ownWordsOn()
        on.text = SettingsKit.nameAndNote(activity, s(R.string.trade_on), ownWordsSummary(activity, prefs))
        remove.visibility = shown
        pick.summary = s(if (have) R.string.own_words_pick_again else R.string.own_words_pick_note)
        listed.visibility = View.GONE
        if (!have) return
        thread(name = "fs-own-words", isDaemon = true) {
            val read = runCatching { own.english() + own.words().map(::row) }.getOrDefault(emptyList())
            activity.runOnUiThread { list(read) }
        }
    }

    /** A line does not end inside a syllable. */
    private fun unbroken(syllable: String) = syllable.toList().joinToString("\u2060")

    private fun row(word: TradeWord) = "${word.text}　${word.reading.joinToString(" ", transform = ::unbroken)}"

    private fun list(read: List<String>) {
        listed.visibility = if (read.isEmpty()) View.GONE else View.VISIBLE
        val rows = read.take(SHOWN)
        val more = read.size - rows.size
        val tail = if (more > 0) listOf(s(R.string.own_words_more, NumberFormat.getIntegerInstance().format(more))) else emptyList()
        words.text = (rows + tail).joinToString("\n")
    }

    @Suppress("DEPRECATION")
    private fun pickFile() {
        // Some file managers know lists only as "something", so the type is looked at after it was picked.
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        runCatching { activity.startActivityForResult(intent, request) }
    }

    private fun remove() {
        thread(name = "fs-own-words", isDaemon = true) {
            own.remove()
            activity.runOnUiThread { show() }
        }
    }

    /** Reads the file the user picked. False when [asked] is not this page's. */
    fun onFilePicked(asked: Int, uri: Uri): Boolean {
        if (asked != request) return false
        thread(name = "fs-own-words", isDaemon = true) {
            val said = runCatching { take(uri) }.getOrElse { s(R.string.own_words_failed) }
            activity.runOnUiThread {
                Toast.makeText(activity, said, Toast.LENGTH_LONG).show()
                show()
            }
        }
        return true
    }

    /** What to tell the user about it. */
    private fun take(uri: Uri): String {
        val bytes = activity.contentResolver.openInputStream(uri)?.use { it.readNBytesUpTo(OwnWordFile.MOST_BYTES) } ?: throw IOException("no file")
        val list = OwnWordFile.read(OwnWordFile.text(bytes), OwnWordFile.Readings(WordPack(Feixue.data(activity.applicationContext).pack())))
        if (list.size == 0) return s(R.string.own_words_none)
        own.take(nameOf(uri), list)
        val numbers = NumberFormat.getIntegerInstance()
        return if (list.left == 0) s(R.string.own_words_taken, numbers.format(list.size))
        else s(R.string.own_words_taken_some, numbers.format(list.size), numbers.format(list.left))
    }

    private fun nameOf(uri: Uri): String {
        val name = runCatching {
            activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        return name ?: uri.lastPathSegment ?: s(R.string.own_words_title)
    }

    private fun java.io.InputStream.readNBytesUpTo(most: Int): ByteArray {
        val read = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val count = read(buffer)
            if (count < 0) return read.toByteArray()
            read.write(buffer, 0, count)
            if (read.size() > most) throw IOException("the file is too big for a list of words")
        }
    }

    private companion object {
        /** Enough to see whether the readings are right. */
        const val SHOWN = 200
    }
}
