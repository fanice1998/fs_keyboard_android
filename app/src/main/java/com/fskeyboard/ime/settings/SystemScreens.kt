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
import com.fskeyboard.ime.CrashLog
import com.fskeyboard.ime.R
import com.fskeyboard.ime.handwriting.GestureLog
import com.fskeyboard.ime.keyboard.DeleteLog
import com.fskeyboard.ime.keyboard.SelectionLog
import com.fskeyboard.ime.keyboard.TouchLog
import com.fskeyboard.ime.latency.KeyLatency
import com.fskeyboard.ime.latency.TextModelLatency
import com.fskeyboard.ime.shop.Paid
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.update.AppUpdater
import com.fskeyboard.ime.update.CheckResult
import java.io.File

/** Which version this is, what is known about its speed and crashes, and who made what is in it. */
internal class AboutScreen(
    activity: Activity,
    prefs: KeyboardPreferences,
    onBack: () -> Unit,
    openLicences: () -> Unit,
) : SettingsScreen(activity, prefs) {
    override val view = pageOf(SettingsCategory.ABOUT, R.id.page_about, onBack)
    private lateinit var latency: TextView

    init {
        view.section(R.string.update_section) { card { version() } }
        view.section(R.string.settings_group_trouble) {
            card {
                link(R.id.report_row, 0, R.string.report_title) { ProblemReport(activity).start() }.summary = s(R.string.report_row)
                switch(
                    R.id.handwriting_debug_switch, R.string.handwriting_debug_switch,
                    R.string.handwriting_debug_summary, prefs.handwritingDebugEnabled(),
                ) { prefs.setHandwritingDebugEnabled(it) }
                val reset = SettingsKit.textButton(activity, R.id.key_latency_reset, s(R.string.log_clear), danger = true)
                latency = action(R.string.key_latency_label, R.id.key_latency_value, reset)
                reset.setOnClickListener {
                    KeyLatency.stats.clear()
                    TextModelLatency.stats.clear()
                    showLatency()
                }
            }
        }
        crash()
        testShop()
        view.section(R.string.licences_title) {
            card { link(R.id.licences_row, 0, R.string.licences_title) { openLicences() }.summary = s(R.string.licences_row) }
        }
    }

    /** The switches of a test build that has things to sell. */
    private fun testShop() {
        val tester = Paid.shelf?.counter?.tester ?: return
        view.section(R.string.shop_title) { card { tester.fill(activity, this) { } } }
    }

    override fun onShown() = showLatency()

    override fun onResumed() = showLatency()

    private fun showLatency() {
        val keys = KeyLatency.stats.summary()?.let {
            s(R.string.key_latency_value, it.count, it.p50Millis, it.p95Millis, it.p99Millis, it.maxMillis)
        }
        val background = TextModelLatency.stats.summary()?.let {
            s(R.string.text_model_latency_value, it.count, it.p50Millis, it.p95Millis, it.maxMillis)
        }
        latency.text = listOfNotNull(keys, background).joinToString("\n").ifEmpty { s(R.string.key_latency_empty) }
    }

    /** A check from here does not wait for the interval the keyboard keeps. A test build has nothing to check. */
    private fun SettingsCard.version() {
        val updater = AppUpdater(activity)
        if (updater.isTestBuild) {
            action(s(R.string.update_name, updater.installedVersion()), R.id.update_status).setText(R.string.update_test_build)
            return
        }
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
    /** The full record, which only debug builds keep. A bad log stays off screen. */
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
}

/** What the keyboard remembers: what it learned, the records kept to improve it, and the privacy text. */
internal class RecordsScreen(
    activity: Activity,
    prefs: KeyboardPreferences,
    onBack: () -> Unit,
    open: (SettingsPage) -> Unit,
) : SettingsScreen(activity, prefs) {
    override val view = pageOf(SettingsCategory.RECORDS, R.id.page_records, onBack)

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

    init {
        view.section(R.string.settings_group_forget) {
            card { link(R.id.clear_memory_row, 0, R.string.clear_memory) { ClearMemory.ask(activity) }.summary = s(R.string.clear_memory_row) }
        }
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
        view.section(R.string.settings_group_policy) {
            card { link(R.id.privacy_row, 0, R.string.privacy_title) { open(SettingsPage.PRIVACY) }.summary = s(R.string.privacy_row) }
        }
    }

    private fun SettingsSection.record(
        switchId: Int, name: Int, note: Int,
        on: Boolean, save: (Boolean) -> Unit, onCleared: () -> Unit,
        countId: Int, clearId: Int, exportId: Int,
        request: Int, fileName: String, exportName: String,
        count: (File) -> Int,
    ) {
        val clear = SettingsKit.textButton(activity, clearId, s(R.string.log_clear), danger = true)
        clear.contentDescription = s(R.string.log_clear_of, s(name))
        val export = if (exportId == 0) null else SettingsKit.textButton(activity, exportId, s(R.string.log_export))
        export?.contentDescription = s(R.string.log_export_of, s(name))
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

    override fun onShown() = onResumed()

    override fun onResumed() {
        refreshCounts()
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
