package com.fskeyboard.ime.lexicon

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.fskeyboard.ime.R
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

/**
 * Background lexicon download that survives the settings Activity closing,
 * screen-off, and process death. Runs as a foreground data-sync service so
 * Doze does not kill it, resumes from the .partial file with HTTP Range,
 * and reports progress through WorkManager so the UI can observe it.
 */
internal class LexiconDownloadWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    private val nm: NotificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override suspend fun doWork(): Result {
        val app = applicationContext
        createChannel()

        // Show as a foreground service so the system does not kill the download.
        setForegroundAsync(foregroundInfo(0, null))

        return try {
            var overall = 0
            val totalSteps = (if (!LexiconDownload.chiaKeyInstalled(app)) 1 else 0) +
                (if (!LexiconDownload.lingxiInstalled(app)) 1 else 0)
            if (totalSteps == 0) {
                postDoneNotification(true)
                return Result.success()
            }

            if (!LexiconDownload.chiaKeyInstalled(app)) {
                val dest = File(app.filesDir, LexiconDownload.CHIAKEY_DB)
                fetchVerified(
                    url = LexiconDownload.CHIAKEY_URL,
                    dest = dest,
                    label = "ChiaKeySource.db",
                    expectedBytes = LexiconFiles.CHIAKEY_BYTES,
                    accept = { file ->
                        LexiconFiles.chiaKeyVerified(
                            file,
                            LexiconFiles.CHIAKEY_BYTES,
                            LexiconFiles.CHIAKEY_SHA256,
                        )
                    },
                ) { filePercent ->
                    val p = if (totalSteps == 2) (overall + filePercent / 2) else filePercent
                    reportProgress(p, "ChiaKeySource.db")
                }
                LexiconFiles.rememberChiaKey(dest)
                LexiconFiles.clearChiaKeyBlock(dest)
                overall = 50
            }

            if (!LexiconDownload.lingxiInstalled(app)) {
                val zip = File(app.cacheDir, "lingxi-pack.zip")
                val packDir = File(app.filesDir, LexiconDownload.PACK_DIR)
                fetchVerified(
                    url = LexiconDownload.PACK_URL,
                    dest = zip,
                    label = "lingxi-pack.zip",
                    expectedBytes = LexiconFiles.PACK_BYTES,
                    accept = { file ->
                        LexiconFiles.zipVerified(
                            file,
                            LexiconFiles.PACK_BYTES,
                            LexiconFiles.PACK_SHA256,
                            LexiconDownload.PACK_FILES,
                        )
                    },
                ) { filePercent ->
                    val p = if (totalSteps == 2) overall + filePercent / 2 else filePercent
                    reportProgress(p, "lingxi-pack.zip")
                }
                zip.inputStream().use { input -> LexiconDownload.extractPack(input, packDir) }
                zip.delete()
                LexiconFiles.markLingxiVerified(packDir)
                LexiconFiles.clearLingxiBlock(packDir)
            }

            setProgressAsync(workDataOf(KEY_PERCENT to 100, KEY_FILE to ""))
            postDoneNotification(true)
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            // A notification failure must not escape doWork and crash the process.
            runCatching { postDoneNotification(false) }
            if (LexiconFiles.retryDownload(runAttemptCount)) {
                Result.retry()
            } else {
                runCatching { discardLingxiPartial(applicationContext.cacheDir) }
                Result.failure()
            }
        }
    }

    // ---------------------------------------------------------------
    // Range-resumable download
    // ---------------------------------------------------------------

    /**
     * Downloads [url] into [dest] through a .partial file. If a .partial
     * already exists, sends a Range header to resume from its size. Falls
     * back to a full download when the server ignores Range (HTTP 200).
     */
    private suspend fun fetchVerified(
        url: String,
        dest: File,
        label: String,
        expectedBytes: Long,
        accept: (File) -> Boolean,
        report: suspend (Int) -> Unit,
    ) {
        dest.parentFile?.mkdirs()
        val partial = File(dest.parentFile, "${dest.name}.partial")
        val offset = if (partial.isFile) partial.length() else 0L

        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 60_000
        connection.instanceFollowRedirects = true
        if (offset > 0) {
            connection.setRequestProperty("Range", "bytes=$offset-")
        }
        try {
            val code = connection.responseCode
            val resuming = offset > 0 && code == HttpURLConnection.HTTP_PARTIAL
            if (code != HttpURLConnection.HTTP_OK && !resuming) {
                error("lexicon http $code for $label")
            }
            val remaining = connection.contentLengthLong
            val total = if (remaining > 0) offset + remaining else -1L
            connection.inputStream.use { input ->
                if (resuming) {
                    RandomAccessFile(partial, "rw").use { raf ->
                        raf.seek(offset)
                        copy(input, raf, total, offset, label, report)
                    }
                } else {
                    // Server ignored Range (or first attempt): start fresh.
                    partial.outputStream().use { output ->
                        copy(input, output, total, 0L, label, report)
                    }
                }
            }
            when (LexiconFiles.publishDownload(partial, dest, expectedBytes, accept)) {
                LexiconFiles.Publish.PUBLISHED -> Unit
                LexiconFiles.Publish.INCOMPLETE -> error("lexicon incomplete $label")
                LexiconFiles.Publish.REJECTED -> error("lexicon rejected $label")
            }
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun copy(
        input: InputStream,
        output: Any, // OutputStream or RandomAccessFile
        total: Long,
        base: Long,
        label: String,
        report: suspend (Int) -> Unit,
    ) {
        val buffer = ByteArray(64 * 1024)
        var done = base
        var lastPercent = -1
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            when (output) {
                is OutputStream -> output.write(buffer, 0, read)
                is RandomAccessFile -> output.write(buffer, 0, read)
            }
            done += read
            if (total > 0) {
                val next = ((done * 100) / total).toInt().coerceIn(0, 100)
                if (next != lastPercent) {
                    lastPercent = next
                    report(next)
                    // Also update the foreground notification.
                    setForegroundAsync(foregroundInfo(next, label))
                }
            }
        }
        if (total <= 0) report(-1)
    }

    // ---------------------------------------------------------------
    // Progress + notifications
    // ---------------------------------------------------------------

    private suspend fun reportProgress(percent: Int, file: String) {
        setProgressAsync(workDataOf(KEY_PERCENT to percent, KEY_FILE to file))
        setForegroundAsync(foregroundInfo(percent, file))
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    applicationContext.getString(R.string.lexicon_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply { description = applicationContext.getString(R.string.lexicon_channel_desc) },
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    DONE_CHANNEL_ID,
                    applicationContext.getString(R.string.lexicon_done_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
    }

    private fun foregroundInfo(percent: Int, file: String?): ForegroundInfo {
        val text = if (percent >= 100) {
            applicationContext.getString(R.string.lexicon_done)
        } else if (file != null) {
            applicationContext.getString(R.string.lexicon_notification_progress, percent, file)
        } else {
            applicationContext.getString(R.string.lexicon_notification_starting)
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle(applicationContext.getString(R.string.lexicon_notification_title))
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setProgress(100, percent.coerceIn(0, 100), percent < 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIF_ID, notification)
        }
    }

    private fun postDoneNotification(success: Boolean) {
        // Tapping the notification opens the app settings page if possible,
        // otherwise just dismisses. For an IME, opening the system keyboard
        // settings is the most useful target.
        val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
        val pi = PendingIntent.getActivity(
            applicationContext,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(applicationContext, DONE_CHANNEL_ID)
            .setContentTitle(applicationContext.getString(R.string.lexicon_notification_title))
            .setContentText(
                if (success) {
                    applicationContext.getString(R.string.lexicon_done)
                } else {
                    applicationContext.getString(R.string.lexicon_failed)
                },
            )
            .setSmallIcon(
                if (success) android.R.drawable.stat_sys_download_done
                else android.R.drawable.stat_notify_error,
            )
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        // POST_NOTIFICATIONS is required on API 33+; the system no-ops if not granted.
        nm.notify(DONE_NOTIF_ID, notification)
    }

    private companion object {
        const val KEY_PERCENT = "percent"
        const val KEY_FILE = "file"
        const val CHANNEL_ID = "lexicon_download"
        const val DONE_CHANNEL_ID = "lexicon_done"
        const val NOTIF_ID = 1001
        const val DONE_NOTIF_ID = 1002
    }
}

/** Deletes `cacheDir/lingxi-pack.zip.partial`. False when there was nothing to delete. */
internal fun discardLingxiPartial(cacheDir: File): Boolean {
    return File(cacheDir, "lingxi-pack.zip.partial").delete()
}
