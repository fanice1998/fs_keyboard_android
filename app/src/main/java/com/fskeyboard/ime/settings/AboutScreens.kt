package com.fskeyboard.ime.settings

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.fskeyboard.ime.R
import com.fskeyboard.ime.pet.Pets
import com.fskeyboard.ime.ui.dp
import java.io.IOException

/**
 * What the keyboard reads, what stays on the phone and what leaves it. docs/privacy.md has the same words,
 * and PrivacyTextTest keeps the two the same. Change both with the code they describe.
 */
internal class PrivacyScreen(activity: Activity, prefs: KeyboardPreferences, onBack: () -> Unit) : SettingsScreen(activity, prefs) {
    override val view = SettingsPageView(activity, R.id.page_privacy, s(R.string.privacy_title), onBack)

    init {
        view.section(0) { note(R.string.privacy_intro) }
        for (group in PrivacyText.GROUPS) {
            val rows = if (group.title == R.string.privacy_stays && Pets.all.isNotEmpty()) group.rows + PrivacyText.PET else group.rows
            view.section(group.title) { card { for ((name, note) in rows) text(name, note) } }
        }
        view.section(R.string.privacy_contact) {
            card {
                val mail = s(R.string.privacy_mail_address)
                link(R.id.privacy_mail_row, 0, R.string.privacy_mail_to) {
                    writeTo(mail)
                }.summary = s(R.string.privacy_mail_to_note, mail)
            }
        }
        view.section(0) { note(R.string.privacy_end) }
    }

    private fun writeTo(address: String) {
        try {
            activity.startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", address, null)))
        } catch (_: ActivityNotFoundException) {
            // No mail app: show the address, so it can be used elsewhere.
            Toast.makeText(activity, address, Toast.LENGTH_LONG).show()
        }
    }
}

/** The privacy text in the order it is read. */
internal object PrivacyText {
    class Group(val title: Int, val rows: List<Pair<Int, Int>>)

    val GROUPS = listOf(
        Group(
            R.string.privacy_leaves,
            listOf(
                R.string.privacy_backup to R.string.privacy_backup_note,
                R.string.privacy_voice to R.string.privacy_voice_note,
                R.string.privacy_voice_model to R.string.privacy_voice_model_note,
                R.string.privacy_ink to R.string.privacy_ink_note,
                R.string.privacy_new_words to R.string.privacy_new_words_note,
                R.string.privacy_trade_words to R.string.privacy_trade_words_note,
                R.string.privacy_update to R.string.privacy_update_note,
                R.string.report_title to R.string.privacy_report_note,
            ),
        ),
        Group(
            R.string.privacy_stays,
            listOf(
                R.string.privacy_own_voice to R.string.privacy_own_voice_note,
                R.string.privacy_learned to R.string.privacy_learned_note,
                R.string.privacy_trades to R.string.privacy_trades_note,
                R.string.privacy_own_words to R.string.privacy_own_words_note,
                R.string.privacy_clipboard to R.string.privacy_clipboard_note,
                R.string.privacy_mail to R.string.privacy_mail_note,
                R.string.privacy_touch to R.string.privacy_touch_note,
                R.string.privacy_logs to R.string.privacy_logs_note,
                R.string.privacy_photo to R.string.privacy_photo_note,
            ),
        ),
        Group(
            R.string.privacy_control,
            listOf(
                R.string.privacy_erase to R.string.privacy_erase_note,
                R.string.privacy_permissions to R.string.privacy_permissions_note,
            ),
        ),
    )

    /** Only in builds that have pets, so docs/privacy.md does not speak of them. */
    val PET = R.string.pet_privacy to R.string.pet_privacy_note
}

/** Who made what is in the app, in short, and the way to the full texts. */
internal class LicencesScreen(
    activity: Activity,
    prefs: KeyboardPreferences,
    onBack: () -> Unit,
    open: (LicenceText) -> Unit,
) : SettingsScreen(activity, prefs) {
    override val view = SettingsPageView(activity, R.id.page_licences, s(R.string.licences_title), onBack)

    init {
        val here = LicenceText.values().filter { it.isIn(activity.assets) }
        view.section(R.string.licences_app) { card { text(R.string.licence_code, R.string.licence_code_note) } }
        view.section(R.string.licences_words) {
            card {
                if (LicenceText.WORDS in here) {
                    text(R.string.licence_words, R.string.licence_words_note)
                    text(R.string.licence_new_words, R.string.licence_new_words_note)
                    text(R.string.licence_select, R.string.licence_select_note)
                    text(R.string.licence_huiyi, R.string.licence_huiyi_note)
                }
                text(R.string.licence_next, R.string.licence_next_note)
                text(R.string.licence_trades, R.string.licence_trades_note)
            }
            note(if (LicenceText.WORDS in here) R.string.licence_share_alike else R.string.licence_words_missing)
        }
        view.section(R.string.licences_fonts) { card { text(R.string.licence_fonts, R.string.licence_fonts_note) } }
        view.section(R.string.licences_libraries) {
            card {
                text(R.string.licence_google, R.string.licence_google_note)
                text(R.string.licence_libraries, R.string.licence_libraries_note)
            }
        }
        view.section(R.string.licences_full) {
            card { for (text in here) link(text.row, 0, text.title) { open(text) } }
        }
    }
}

/** One text in full, in a list, because the longest has thousands of lines. */
internal class LicenceTextScreen(activity: Activity, prefs: KeyboardPreferences, onBack: () -> Unit) : SettingsScreen(activity, prefs) {
    override val view = SettingsPageView(activity, R.id.page_licence_text, s(R.string.licences_title), onBack)

    /** Set before the page is shown. */
    var shown = LicenceText.APP
    private var loaded: LicenceText? = null
    private val paragraphs = Paragraphs()
    private val list = ListView(activity).apply {
        id = R.id.licence_text_list
        adapter = paragraphs
        divider = null
        selector = activity.getDrawable(android.R.color.transparent)
        clipToPadding = false
        val edge = activity.dp(SettingsKit.EDGE_DP + 8)
        setPadding(edge, activity.dp(4), edge, activity.dp(32))
    }

    init {
        view.fill(list)
    }

    override fun onShown() {
        val text = shown
        view.title = s(text.title)
        if (text == loaded) return
        loaded = text
        paragraphs.lines = emptyList()
        val assets = activity.assets
        Thread({
            val lines = try {
                text.read(assets)
            } catch (_: IOException) {
                null
            }
            activity.runOnUiThread {
                if (activity.isDestroyed || loaded != text) return@runOnUiThread
                // Could not be read: the next time the page is shown tries again.
                if (lines == null) loaded = null
                paragraphs.lines = lines.orEmpty()
                list.setSelection(0)
            }
        }, "fskeyboard-licence").start()
    }

    private inner class Paragraphs : BaseAdapter() {
        var lines: List<String> = emptyList()
            set(value) {
                field = value
                notifyDataSetChanged()
            }

        override fun getCount(): Int = lines.size
        override fun getItem(position: Int): Any = lines[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun areAllItemsEnabled(): Boolean = false
        override fun isEnabled(position: Int): Boolean = false

        override fun getView(position: Int, old: View?, parent: ViewGroup): View {
            val row = old as? TextView ?: SettingsKit.note(activity).apply { setPadding(0, activity.dp(6), 0, activity.dp(6)) }
            row.text = lines[position]
            return row
        }
    }
}
