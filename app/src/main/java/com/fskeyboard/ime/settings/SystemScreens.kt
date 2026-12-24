package com.fskeyboard.ime.settings

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Typeface
import android.net.Uri
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.work.WorkInfo
import com.fskeyboard.ime.CrashLog
import com.fskeyboard.ime.R
import com.fskeyboard.ime.handwriting.GestureLog
import com.fskeyboard.ime.keyboard.DeleteLog
import com.fskeyboard.ime.keyboard.SelectionLog
import com.fskeyboard.ime.keyboard.TouchLog
import com.fskeyboard.ime.latency.KeyLatency
import com.fskeyboard.ime.lexicon.LexiconDownload
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.update.AppUpdater
import com.fskeyboard.ime.update.CheckResult
import java.io.File

/** The version, and the dictionary. */
internal class SystemScreen(activity: Activity, prefs: KeyboardPreferences, onBack: () -> Unit) : SettingsScreen(activity, prefs) {
    override val view = SettingsPageView(activity, R.id.page_system, s(R.string.menu_system), onBack)

    private val lexiconButton = SettingsKit.textButton(activity, R.id.lexicon_download, s(R.string.lexicon_download))
    private lateinit var lexiconStatus: TextView
    private var lexiconWork: LiveData<List<WorkInfo>>? = null
    private val lexiconObserver = Observer<List<WorkInfo>> { infos -> infos.firstOrNull()?.let { showWork(it) } }

    init {
        view.section(R.string.update_section) { card { version() } }
        view.section(R.string.lexicon_section) {
            card { lexiconStatus = action(R.string.lexicon_name, R.id.lexicon_status, lexiconButton) }
        }
        lexiconButton.setOnClickListener { downloadLexicon() }
        showLexicon()
        // The download goes on with the screen off and after this page is left. The activity is not a
        // LifecycleOwner, so the observer is taken off in release().
        lexiconWork = LexiconDownload.workInfoLiveData(activity).also { it.observeForever(lexiconObserver) }
    }

    override fun release() {
        lexiconWork?.removeObserver(lexiconObserver)
        lexiconWork = null
    }

    private fun offerDownload(status: Int) {
        lexiconStatus.setText(status)
        lexiconButton.visibility = View.VISIBLE
        lexiconButton.isEnabled = true
    }

    private fun showLexicon() {
        try {
            if (LexiconDownload.missing(activity) && !LexiconDownload.isRunning(activity)) {
                offerDownload(R.string.lexicon_missing)
                return
            }
            lexiconStatus.setText(if (LexiconDownload.missing(activity)) R.string.lexicon_downloading_plain else R.string.lexicon_installed)
            lexiconButton.visibility = View.GONE
        } catch (_: Throwable) {
            offerDownload(R.string.lexicon_failed)
        }
    }

    private fun downloadLexicon() {
        lexiconButton.isEnabled = false
        try {
            LexiconDownload.download(activity)
            lexiconStatus.setText(R.string.lexicon_downloading_plain)
        } catch (_: Throwable) {
            offerDownload(R.string.lexicon_failed)
        }
    }

    private fun showWork(info: WorkInfo) {
        when (info.state) {
            WorkInfo.State.RUNNING -> {
                val percent = info.progress.getInt("percent", -1)
                lexiconStatus.text = if (percent >= 0) s(R.string.lexicon_downloading, percent) else s(R.string.lexicon_downloading_plain)
                lexiconButton.visibility = View.GONE
            }
            WorkInfo.State.SUCCEEDED -> {
                lexiconStatus.setText(R.string.lexicon_done)
                lexiconButton.visibility = View.GONE
            }
            WorkInfo.State.FAILED -> {
                showLexicon()
                lexiconStatus.setText(R.string.lexicon_failed)
            }
            WorkInfo.State.CANCELLED -> showLexicon()
            else -> Unit
        }
    }

    /** A check from here does not wait for the interval the keyboard keeps. */
    private fun SettingsCard.version() {
        val updater = AppUpdater(activity)
        val check = SettingsKit.textButton(activity, R.id.update_check, s(R.string.update_check))
        val install = SettingsKit.textButton(activity, R.id.update_install, s(R.string.update_install))
        install.visibility = View.GONE
        val status = action(s(R.string.update_name, updater.installedVersion()), R.id.update_status, check, install)
        status.setText(R.string.update_idle)
        fun offer(on: Boolean) {
            install.visibility = if (on) View.VISIBLE else View.GONE
            check.visibility = if (on) View.GONE else View.VISIBLE
        }
        check.setOnClickListener {
            check.isEnabled = false
            status.setText(R.string.update_checking)
            updater.checkNow { result ->
                check.isEnabled = true
                when (result) {
                    is CheckResult.Available -> {
                        status.text = s(R.string.update_available, result.offer.version)
                        offer(true)
                        install.setOnClickListener {
                            install.isEnabled = false
                            status.setText(R.string.update_downloading)
                            updater.install(result.offer) { ok ->
                                install.isEnabled = true
                                // On success the system installer has the stage now.
                                status.text = if (ok) s(R.string.update_available, result.offer.version) else s(R.string.update_download_failed)
                            }
                        }
                    }
                    is CheckResult.Current -> status.setText(R.string.update_current)
                    is CheckResult.Failed -> status.setText(R.string.update_failed)
                }
            }
        }
    }
}

/** The records kept for finding faults, and what is known about speed and crashes. */
internal class LogScreen(activity: Activity, prefs: KeyboardPreferences, onBack: () -> Unit) : SettingsScreen(activity, prefs) {
    override val view = SettingsPageView(activity, R.id.page_log, s(R.string.menu_log), onBack)

    private class Record(
        val request: Int,
        val file: File,
        val name: Int,
        val exportName: String,
        val count: (File) -> Int,
        val onCleared: () -> Unit,
        val row: SettingsLogRow,
    )

    private val records = ArrayList<Record>()
    private lateinit var latency: TextView

    init {
        view.section(R.string.settings_group_records) {
            record(
                R.id.selection_log_switch, R.string.selection_log_switch, R.string.selection_log_summary,
                prefs.selectionLogEnabled(), prefs::setSelectionLogEnabled, prefs::noteSelectionLogCleared,
                R.id.selection_log_count, R.id.selection_log_clear, R.id.selection_log_export,
                REQUEST_EXPORT_SELECTION, SelectionLog.FILE_NAME, "selection-log.txt",
            ) { SelectionLog.count(it) }
            record(
                R.id.touch_log_switch, R.string.touch_log_switch, R.string.touch_log_summary,
                prefs.touchLogEnabled(), prefs::setTouchLogEnabled, prefs::noteTouchLogCleared,
                R.id.touch_log_count, R.id.touch_log_clear, 0,
                0, TouchLog.FILE_NAME, "",
            ) { TouchLog.count(it) }
            record(
                R.id.delete_log_switch, R.string.delete_log_switch, R.string.delete_log_summary,
                prefs.deleteLogEnabled(), prefs::setDeleteLogEnabled, prefs::noteDeleteLogCleared,
                R.id.delete_log_count, R.id.delete_log_clear, R.id.delete_log_export,
                REQUEST_EXPORT_DELETE, DeleteLog.FILE_NAME, "delete-log.txt",
            ) { DeleteLog.count(it) }
            record(
                R.id.gesture_log_switch, R.string.gesture_log_switch, R.string.gesture_log_summary,
                prefs.gestureLogEnabled(), prefs::setGestureLogEnabled, prefs::noteGestureLogCleared,
                R.id.gesture_log_count, R.id.gesture_log_clear, R.id.gesture_log_export,
                REQUEST_EXPORT_GESTURE, GestureLog.FILE_NAME, "gesture-log.txt",
            ) { GestureLog.count(it) }
            note(R.string.records_note)
        }
        view.section(R.string.settings_group_check) {
            card {
                switch(
                    R.id.handwriting_debug_switch, R.string.handwriting_debug_switch,
                    R.string.handwriting_debug_summary, prefs.handwritingDebugEnabled(),
                ) { prefs.setHandwritingDebugEnabled(it) }
                val reset = SettingsKit.textButton(activity, R.id.key_latency_reset, s(R.string.log_clear), danger = true)
                latency = action(R.string.key_latency_label, R.id.key_latency_value, reset)
                reset.setOnClickListener {
                    KeyLatency.stats.clear()
                    showLatency()
                }
            }
        }
        crash()
    }

    private fun SettingsSection.record(
        switchId: Int, name: Int, note: Int,
        on: Boolean, save: (Boolean) -> Unit, onCleared: () -> Unit,
        countId: Int, clearId: Int, exportId: Int,
        request: Int, fileName: String, exportName: String,
        count: (File) -> Int,
    ) {
        val clear = SettingsKit.textButton(activity, clearId, s(R.string.log_clear), danger = true)
        clear.contentDescription = s(R.string.log_clear) + s(name)
        val export = if (exportId == 0) null else SettingsKit.textButton(activity, exportId, s(R.string.log_export))
        export?.contentDescription = s(R.string.log_export) + s(name)
        card {
            val switch = SettingsKit.switchRow(activity, switchId, s(name), s(note), on, save)
            val shown = record(switch, countId, *listOfNotNull(export, clear).toTypedArray())
            val made = Record(
                request, File(activity.filesDir, fileName), name, exportName, count, onCleared, SettingsLogRow(shown, clear, export),
            )
            records += made
            clear.setOnClickListener { askToClear(made) }
            export?.setOnClickListener { askWhereTo(made) }
        }
    }

    /** Debug builds only. A bad log stays off screen. */
    private fun crash() {
        val text = try {
            val debuggable = activity.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
            if (debuggable) CrashLog.read(activity.filesDir) else null
        } catch (_: Throwable) {
            null
        }
        if (text.isNullOrBlank()) return
        view.section(R.string.crash_section) {
            id = R.id.crash_section
            card {
                addView(
                    SettingsKit.note(activity, text).apply {
                        id = R.id.crash_body
                        textSize = 12f
                        typeface = Typeface.MONOSPACE
                        setTextIsSelectable(true)
                        val pad = activity.dp(SettingsKit.ROW_PAD_DP)
                        setPadding(pad, pad, pad, pad)
                    },
                    SettingsKit.fullWidth(),
                )
            }
            addView(
                SettingsKit.tonalButton(activity, R.id.crash_share, s(R.string.crash_share)).apply {
                    setOnClickListener {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, s(R.string.crash_section))
                            putExtra(Intent.EXTRA_TEXT, text)
                        }
                        activity.startActivity(Intent.createChooser(send, s(R.string.crash_share)))
                    }
                },
                SettingsKit.fullWidth().apply { topMargin = activity.dp(SettingsKit.CARD_GAP_DP) },
            )
        }
    }

    override fun onShown() = onResumed()

    override fun onResumed() {
        showLatency()
        refreshCounts()
    }

    private fun showLatency() {
        val summary = KeyLatency.stats.summary()
        latency.text = if (summary == null) {
            s(R.string.key_latency_empty)
        } else {
            s(
                R.string.key_latency_value,
                summary.count, summary.p50Millis, summary.p95Millis, summary.p99Millis, summary.maxMillis,
            )
        }
    }

    /**
     * Typing goes on while this screen is in the background, so the counts are read again each time
     * the page shows. The files are read on another thread: the touch log alone can be 20,000 lines.
     */
    private fun refreshCounts() {
        val now = records.toList()
        Thread({
            val counts = now.map { it.count(it.file) }
            activity.runOnUiThread {
                if (!activity.isDestroyed) now.forEachIndexed { i, record -> record.row.show(counts[i]) }
            }
        }, "fskeyboard-log-counts").start()
    }

    /** A record that took weeks to collect must not go with one stray tap. */
    private fun askToClear(record: Record) {
        AlertDialog.Builder(activity)
            .setTitle(s(R.string.log_clear_title, s(record.name)))
            .setMessage(R.string.log_clear_ask)
            .setPositiveButton(R.string.log_clear_ok) { _, _ ->
                record.file.delete()
                record.onCleared()
                record.row.show(0)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    @Suppress("DEPRECATION")
    private fun askWhereTo(record: Record) {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TITLE, record.exportName)
        activity.startActivityForResult(intent, record.request)
    }

    /** Copies the record to the file the user picked. Nothing else leaves the app. False when [request] is not one of these. */
    fun onPlacePicked(request: Int, uri: Uri): Boolean {
        val record = records.firstOrNull { it.request == request && request != 0 } ?: return false
        Thread {
            val ok = runCatching {
                activity.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    if (record.file.isFile) record.file.inputStream().use { it.copyTo(out) }
                } != null
            }.getOrDefault(false)
            activity.runOnUiThread {
                val said = if (ok) s(R.string.log_exported, s(record.name)) else s(R.string.log_export_failed)
                Toast.makeText(activity, said, Toast.LENGTH_SHORT).show()
            }
        }.start()
        return true
    }

    private companion object {
        const val REQUEST_EXPORT_SELECTION = 42
        const val REQUEST_EXPORT_DELETE = 43
        const val REQUEST_EXPORT_GESTURE = 44
    }
}
