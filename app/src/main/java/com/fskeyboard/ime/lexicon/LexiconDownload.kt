package com.fskeyboard.ime.lexicon

import android.content.Context
import androidx.lifecycle.LiveData
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * The zhuyin lexicon a store build does not carry. ChiaKey opens its database
 * from files/chiakey, and the 靈犀 pack unzips into files/lingxi. Every file
 * lands through a .partial rename, so an interrupted download never reaches
 * the engine. The URLs are the attachments of the repo's lexicon release.
 *
 * Downloads run in [LexiconDownloadWorker] via WorkManager, so they survive
 * the settings page closing, screen-off, and process death, and resume from
 * the .partial file with an HTTP Range request.
 */
internal object LexiconDownload {
    internal const val CHIAKEY_URL =
        "https://github.com/fanice1998/fs_keyboard_android/releases/download/lexicon/ChiaKeySource.db"
    internal const val PACK_URL =
        "https://github.com/fanice1998/fs_keyboard_android/releases/download/lexicon/lingxi-pack.zip"

    internal const val CHIAKEY_DB = "chiakey/ChiaKeySource.db"
    internal const val PACK_DIR = "lingxi"

    /** WorkManager unique-work name for the lexicon download. */
    private const val WORK_NAME = "fskeyboard-lexicon-download"

    /** The pack files LingxiRuntime copies and loads. */
    internal val PACK_FILES = listOf(
        "lexicon.bin",
        "lm.bin",
        "english/words.bin",
        "select/model.onnx",
        "select/vocab.json",
        "select/manifest.json",
    )

    /** True when a verified database is in place, or this build still has the asset. */
    fun chiaKeyInstalled(context: Context): Boolean {
        val file = File(context.filesDir, CHIAKEY_DB)
        if (file.isFile && LexiconFiles.chiaKeyLooksComplete(file)) return true
        return hasAsset(context, CHIAKEY_DB)
    }

    /** True when every pack file is non-empty, or this build still has the assets. */
    fun lingxiInstalled(context: Context): Boolean {
        val root = File(context.filesDir, PACK_DIR)
        val filesOk = PACK_FILES.all { name ->
            val file = File(root, name)
            file.isFile && file.length() > 0L
        }
        if (filesOk) return true
        return PACK_FILES.all { hasAsset(context, "$PACK_DIR/$it") }
    }

    /** True when the settings page should offer the download. */
    fun missing(context: Context): Boolean {
        return !chiaKeyInstalled(context) || !lingxiInstalled(context)
    }

    /**
     * Enqueues the background download as unique WorkManager work. Returns the
     * work ID so the caller can observe it. If a download is already running or
     * queued, the existing work is kept (no duplicate).
     */
    fun download(context: Context): UUID {
        val request = OneTimeWorkRequestBuilder<LexiconDownloadWorker>()
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request,
        )
        return request.id
    }

    /**
     * LiveData of the unique lexicon download work list. Observe this with a
     * lifecycle owner; on each emission inspect [WorkInfo.getState] and
     * [WorkInfo.getProgress] (keys "percent" and "file") to update the UI.
     * The list is empty before the first [download] call.
     */
    fun workInfoLiveData(context: Context): LiveData<List<WorkInfo>> {
        return WorkManager.getInstance(context.applicationContext)
            .getWorkInfosForUniqueWorkLiveData(WORK_NAME)
    }

    /** True when a lexicon download is currently queued or running. */
    fun isRunning(context: Context): Boolean {
        val infos = WorkManager.getInstance(context.applicationContext)
            .getWorkInfosForUniqueWork(WORK_NAME).get()
        return infos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }
    }

    private fun hasAsset(context: Context, name: String): Boolean {
        return try {
            context.assets.open(name).close()
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Unzips the 靈犀 pack into [dir]. Entries are staged and published only after
     * the zip finishes and every pack file is non-empty. A bad CRC or a short
     * zip leaves [dir] unchanged.
     */
    internal fun extractPack(input: InputStream, dir: File) {
        LexiconFiles.extractPack(input, dir, PACK_FILES)
    }
}
