package com.fskeyboard.ime.settings

import android.app.Activity
import android.text.format.DateUtils
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.Switch
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.candidate.CLIP_SHOW_ALWAYS
import com.fskeyboard.ime.candidate.CLIP_SHOW_CHOICES
import com.fskeyboard.ime.feixue.Feixue
import com.fskeyboard.ime.feixue.NewWords
import com.fskeyboard.ime.glide.GlidePause
import com.fskeyboard.ime.ink.InkLanguage
import com.fskeyboard.ime.ink.InkModels
import com.fskeyboard.ime.keyboard.ComputerKeyMap
import com.fskeyboard.ime.otp.MailOtpAccess
import com.fskeyboard.ime.otp.MailOtpListener
import com.fskeyboard.ime.switching.HandwritingSubtype
import com.fskeyboard.ime.ui.dp
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId

/** Whether the right word is offered. */
internal class PickScreen(
    activity: Activity,
    prefs: KeyboardPreferences,
    onBack: () -> Unit,
    openTrades: () -> Unit,
) : SettingsScreen(activity, prefs) {
    override val view = pageOf(SettingsCategory.PICK, R.id.page_pick, onBack)
    private lateinit var trades: SettingsLink
    private val newWords = NewWords(activity)
    private lateinit var newWordsSwitch: Switch

    init {
        view.section(0) {
            card { trades = link(R.id.trades_row, 0, R.string.trades_title) { openTrades() } }
        }
        view.section(R.string.settings_group_correct) {
            card {
                switch(
                    R.id.zhuyin_correction_switch, R.string.zhuyin_correction_switch,
                    R.string.zhuyin_correction_summary, prefs.zhuyinCorrectionEnabled(),
                ) { prefs.setZhuyinCorrectionEnabled(it) }
                switch(
                    R.id.zhuyin_sense_switch, R.string.zhuyin_sense_switch, R.string.zhuyin_sense_summary, prefs.senseByContextEnabled(),
                ) { prefs.setSenseByContextEnabled(it) }
            }
        }
        view.section(R.string.settings_group_new_words) {
            card {
                newWordsSwitch = switch(
                    R.id.new_words_switch, R.string.new_words_switch, R.string.new_words_summary, prefs.newWordsEnabled(),
                ) { on ->
                    prefs.setNewWordsEnabled(on)
                    Feixue.newWordsChanged()
                    if (on) updateNewWords()
                }
            }
        }
        view.section(R.string.settings_group_order) {
            card {
                switch(
                    R.id.unused_habit_switch, R.string.unused_habit_switch, R.string.unused_habit_summary, prefs.forgetUnusedPredictions(),
                ) { prefs.setForgetUnusedPredictions(it) }
                switch(
                    R.id.next_words_context_switch, R.string.next_words_context_switch,
                    R.string.next_words_context_summary, prefs.nextWordsByContext(),
                ) { prefs.setNextWordsByContext(it) }
            }
        }
        view.section(R.string.settings_group_punctuation) {
            card {
                switch(R.id.full_width_switch, R.string.full_width_switch, R.string.full_width_summary, prefs.fullWidthSymbols()) {
                    prefs.setFullWidthSymbols(it)
                }
            }
        }
        showTrades()
    }

    override fun onShown() {
        showTrades()
        showNewWords()
    }

    private fun showTrades() {
        val on = prefs.trades()
        trades.summary = if (on.isEmpty()) s(R.string.trades_row_none) else s(R.string.trades_on, tradeNames(activity, on))
    }

    private fun updateNewWords() = newWords.maybeUpdate {
        Feixue.newWordsChanged()
        showNewWords()
    }

    /** How many there are and from which day. The list is read from a file, so this comes a moment later. */
    private fun showNewWords() {
        Thread {
            val list = newWords.list() ?: return@Thread
            val note = s(R.string.new_words_summary_have, NumberFormat.getIntegerInstance().format(list.size), dayOf(list.date))
            activity.runOnUiThread { newWordsSwitch.text = SettingsKit.nameAndNote(activity, s(R.string.new_words_switch), note) }
        }.start()
    }

    private fun dayOf(date: LocalDate): String = DateUtils.formatDateTime(
        activity,
        date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_YEAR,
    )
}

/** What saves a few taps: the clipboard, codes, and the shortcuts on the English keys. */
internal class QuickScreen(
    activity: Activity,
    prefs: KeyboardPreferences,
    onBack: () -> Unit,
    openDirections: () -> Unit,
) : SettingsScreen(activity, prefs) {
    override val view = pageOf(SettingsCategory.QUICK, R.id.page_quick, onBack)
    private lateinit var mailOtp: Switch
    private lateinit var directions: SettingsLink
    private lateinit var glideEnglish: Switch

    init {
        view.section(R.string.settings_group_clipboard) {
            card {
                choice(
                    R.id.clip_show_choice, R.string.clip_show_label, R.string.clip_show_summary,
                    CLIP_SHOW_CHOICES.map(::clipTime), CLIP_SHOW_CHOICES.indexOf(prefs.clipShowSeconds()),
                ) { prefs.setClipShowSeconds(CLIP_SHOW_CHOICES[it]) }
            }
        }
        view.section(R.string.settings_group_codes) {
            card {
                switch(R.id.otp_switch, R.string.otp_switch, R.string.otp_summary, prefs.otpDetectionEnabled()) {
                    prefs.setOtpDetectionEnabled(it)
                    showMailOtp()
                }
                mailOtp = switch(R.id.mail_otp_switch, R.string.mail_otp_switch, 0, prefs.mailOtpEnabled()) { on ->
                    prefs.setMailOtpEnabled(on)
                    MailOtpListener.follow(activity.applicationContext, on)
                    showMailOtp()
                    if (on && MailOtpAccess.of(activity) == MailOtpAccess.MISSING) openNotificationAccess()
                }
            }
        }
        view.section(R.string.settings_group_glide) {
            card {
                switch(R.id.glide_zhuyin_switch, R.string.glide_zhuyin_switch, R.string.glide_zhuyin_summary, prefs.glideZhuyin()) {
                    prefs.setGlideZhuyin(it)
                }
                glideEnglish = switch(R.id.glide_english_switch, R.string.glide_english_switch, 0, prefs.glideEnglish()) {
                    prefs.setGlideEnglish(it)
                }
                choice(
                    R.id.glide_pause_choice, R.string.glide_pause_label, R.string.glide_pause_summary,
                    listOf(R.string.glide_pause_short, R.string.glide_pause_middle, R.string.glide_pause_long).map(::s),
                    prefs.glidePause().ordinal,
                ) { prefs.setGlidePause(GlidePause.entries[it]) }
                switch(R.id.glide_trail_switch, R.string.glide_trail_switch, R.string.glide_trail_summary, prefs.glideTrail()) {
                    prefs.setGlideTrail(it)
                }
            }
        }
        view.section(R.string.settings_group_shortcuts) {
            card {
                switch(
                    R.id.latin_computer_keys_switch, R.string.latin_computer_keys_switch,
                    R.string.latin_computer_keys_summary, prefs.computerKeys(),
                ) {
                    prefs.setComputerKeys(it)
                    showDirections()
                    showGlideEnglish()
                }
                directions = link(R.id.computer_keys_row, 0, R.string.computer_keys_row) { openDirections() }
            }
        }
        onShown()
    }

    override fun onShown() {
        showMailOtp()
        showDirections()
        showGlideEnglish()
    }

    /** With the shortcuts on, a swipe over an English key sends one of them. */
    private fun showGlideEnglish() {
        val taken = prefs.computerKeys()
        val note = if (taken) R.string.glide_english_taken else R.string.glide_english_summary
        glideEnglish.text = SettingsKit.nameAndNote(activity, s(R.string.glide_english_switch), s(note))
        glideEnglish.isEnabled = !taken
    }

    private fun showDirections() {
        directions.visibility = if (prefs.computerKeys()) View.VISIBLE else View.GONE
        directions.summary = s(
            if (prefs.computerKeyMap().encode() == ComputerKeyMap.DEFAULT.encode()) R.string.computer_keys_row_default else R.string.computer_keys_row_own,
        )
    }

    /** Access is given on a system page, so it is read again on the way back. */
    override fun onResumed() = showMailOtp()

    private fun showMailOtp() {
        val note = when {
            !prefs.otpDetectionEnabled() -> R.string.mail_otp_needs_chip
            !prefs.mailOtpEnabled() -> R.string.mail_otp_summary
            else -> when (MailOtpAccess.of(activity)) {
                MailOtpAccess.MISSING -> R.string.mail_otp_no_access
                MailOtpAccess.HIDDEN -> R.string.mail_otp_hidden
                MailOtpAccess.READY -> R.string.mail_otp_ready
            }
        }
        mailOtp.text = SettingsKit.nameAndNote(activity, s(R.string.mail_otp_switch), s(note))
        mailOtp.isEnabled = prefs.otpDetectionEnabled()
    }

    private fun openNotificationAccess() {
        try {
            activity.startActivity(MailOtpAccess.settingsIntent(activity))
        } catch (_: android.content.ActivityNotFoundException) {
            // The note under the switch already says what is missing.
        }
    }

    private fun clipTime(seconds: Int): String = when {
        seconds == CLIP_SHOW_ALWAYS -> s(R.string.clip_show_always)
        seconds < 60 -> activity.resources.getQuantityString(R.plurals.clip_show_seconds, seconds, seconds)
        else -> (seconds / 60).let { activity.resources.getQuantityString(R.plurals.clip_show_minutes, it, it) }
    }
}

/** The handwriting keyboard, the pen, and the two models they read with. */
internal class PenScreen(
    activity: Activity,
    prefs: KeyboardPreferences,
    onBack: () -> Unit,
    openGestures: () -> Unit,
) : SettingsScreen(activity, prefs) {
    override val view = pageOf(SettingsCategory.PEN, R.id.page_pen, onBack)

    init {
        view.section(R.string.settings_group_where) {
            card {
                switch(R.id.handwriting_switch, R.string.handwriting_switch, R.string.handwriting_summary, prefs.handwritingEnabled()) { on ->
                    prefs.setHandwritingEnabled(on)
                    val app = activity.applicationContext
                    Thread { HandwritingSubtype.sync(app, on) }.start()
                }
                switch(R.id.pen_writing_switch, R.string.pen_writing_switch, R.string.pen_writing_summary, prefs.penWritingEnabled()) {
                    prefs.setPenWritingEnabled(it)
                }
            }
        }
        view.section(R.string.settings_group_gestures) {
            card {
                link(R.id.handwriting_gestures_row, 0, R.string.gestures_title) { openGestures() }.summary = GestureCatalog.summary(activity)
            }
        }
        view.section(R.string.settings_group_models) {
            card {
                model(
                    InkLanguage.CHINESE, R.string.handwriting_zh_title,
                    R.id.handwriting_zh_status, R.id.handwriting_zh_download, R.id.handwriting_zh_delete,
                )
                model(
                    InkLanguage.ENGLISH, R.string.handwriting_en_title,
                    R.id.handwriting_en_status, R.id.handwriting_en_download, R.id.handwriting_en_delete,
                )
            }
            note(R.string.handwriting_models_note)
        }
    }

    private fun SettingsCard.model(language: InkLanguage, title: Int, statusId: Int, downloadId: Int, deleteId: Int) {
        val download = SettingsKit.textButton(activity, downloadId, s(R.string.handwriting_download))
        val delete = SettingsKit.textButton(activity, deleteId, s(R.string.handwriting_delete), danger = true)
        val status = action(title, statusId, download, delete)
        download.contentDescription = s(R.string.handwriting_download_of, s(title))
        delete.contentDescription = s(R.string.handwriting_delete_of, s(title))
        ModelRow(language, status, download, delete).refresh()
    }

    /** Only the button that can do something shows. */
    private inner class ModelRow(
        private val language: InkLanguage,
        private val status: TextView,
        private val download: Button,
        private val delete: Button,
    ) {
        init {
            download.visibility = View.GONE
            delete.visibility = View.GONE
            download.setOnClickListener {
                busy()
                InkModels.download(language) { result ->
                    if (result.isSuccess && language == InkLanguage.ENGLISH) prefs.setHandwritingEnglishEnabled(true)
                    if (result.isSuccess) {
                        refresh()
                    } else {
                        show(have = false)
                        status.setText(R.string.handwriting_failed)
                    }
                }
            }
            delete.setOnClickListener {
                busy()
                InkModels.delete(language) { result ->
                    if (result.isSuccess && language == InkLanguage.ENGLISH) prefs.setHandwritingEnglishEnabled(false)
                    refresh()
                }
            }
        }

        private fun busy() {
            status.setText(R.string.handwriting_busy)
            download.isEnabled = false
            delete.isEnabled = false
        }

        private fun show(have: Boolean) {
            status.setText(if (have) R.string.handwriting_downloaded else R.string.handwriting_missing)
            download.visibility = if (have) View.GONE else View.VISIBLE
            delete.visibility = if (have) View.VISIBLE else View.GONE
            download.isEnabled = !have
            delete.isEnabled = have
        }

        fun refresh() = InkModels.isDownloaded(language) { have -> show(have) }
    }
}

/** The pen gestures, each with a small moving picture. */
internal class GesturesScreen(activity: Activity, prefs: KeyboardPreferences, onBack: () -> Unit) : SettingsScreen(activity, prefs) {
    override val view = SettingsPageView(activity, R.id.page_gestures, s(R.string.gestures_title), onBack)
    private val demos = ArrayList<GestureDemoView>()

    init {
        val configuration = activity.resources.configuration
        // In landscape the page is half the screen.
        val width = if (SettingsKit.isLandscape(activity)) configuration.screenWidthDp / 2 else configuration.screenWidthDp
        val columns = GestureColumns.count(configuration.fontScale, width)
        val grid = GridLayout(activity).apply {
            id = R.id.gestures_grid
            columnCount = columns
        }
        GestureCatalog.listed().forEachIndexed { index, entry ->
            val card = activity.layoutInflater.inflate(R.layout.gesture_card, grid, false)
            SettingsGlass.pane(card)
            card.findViewById<TextView>(R.id.gesture_name).toned(TonePart.TEXT) { setTextColor(it.text) }.setText(entry.name)
            card.findViewById<TextView>(R.id.gesture_desc).toned(TonePart.TEXT) { setTextColor(it.soft) }.setText(entry.description)
            val demo = GestureDemoView(activity)
            demo.bind(entry.demo, s(entry.description))
            demos += demo
            card.findViewById<FrameLayout>(R.id.gesture_demo_host).addView(demo)
            // Cards in one row fill the row height, so the two stay level; the height itself is wrap_content.
            val params = GridLayout.LayoutParams(
                GridLayout.spec(index / columns, 1, GridLayout.FILL),
                GridLayout.spec(index % columns, 1, GridLayout.FILL, 1f),
            )
            params.width = 0
            params.height = GridLayout.LayoutParams.WRAP_CONTENT
            val gap = activity.dp(5)
            params.setMargins(gap, gap, gap, gap)
            grid.addView(card, params)
        }
        view.section(0) {
            addView(grid, SettingsKit.fullWidth())
            note(R.string.gestures_footer)
        }
    }

    override fun onShown() = demos.forEach { it.play() }
}
