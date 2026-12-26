package com.fskeyboard.ime.feixue

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps the newest copy of a list of words that a workflow of this repository publishes. The request is the same
 * for everybody: it names neither the phone nor the version, and nothing about what was typed.
 */
internal class ListDownload(
    context: Context,
    /** Of its thread, and where it notes when to ask again. */
    private val name: String,
    fileName: String,
    private val url: String,
    private val interval: Long,
    /** Throws when a text is not such a list. */
    private val check: (String) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    private val post: (Runnable) -> Unit = ON_MAIN,
) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(name.replace("-", ""), Context.MODE_PRIVATE)

    /** Not in the backup: another phone downloads its own. */
    val file = File(app.noBackupFilesDir, fileName)

    /** Asks for a newer list when it is time. [onChanged] runs on the main thread, only when one came. */
    fun maybeUpdate(onChanged: () -> Unit) {
        if (now() < prefs.getLong(KEY_NEXT, 0L) || !running.add(name)) return
        Thread({
            try {
                if (update()) post(Runnable { onChanged() })
            } finally {
                running.remove(name)
            }
        }, name).apply { isDaemon = true }.start()
    }

    /** Does not ask before [time]. */
    fun waitUntil(time: Long) = prefs.edit().putLong(KEY_NEXT, time).apply()

    /** Whether another list came. Not on the main thread. */
    fun update(): Boolean {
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
                        check(bytes.decodeToString())
                        save(bytes)
                        prefs.edit().putString(KEY_TAG, connection.getHeaderField("ETag")).apply()
                        true
                    }
                    else -> throw IOException("http ${connection.responseCode}")
                }
                wait = interval
                changed
            } finally {
                connection.disconnect()
            }
        } catch (error: Exception) {
            // Offline, or not a list. The old one stays.
            Log.i(TAG, "$name: $error")
            false
        } finally {
            waitUntil(now() + wait)
        }
    }

    private fun save(bytes: ByteArray) {
        val partial = File(file.path + ".partial")
        partial.writeBytes(bytes)
        if (!partial.renameTo(file)) throw IOException("could not save the list")
    }

    private fun InputStream.readAtMost(most: Int): ByteArray {
        val read = ByteArrayOutputStream()
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val count = read(buffer)
            if (count < 0) return read.toByteArray()
            read.write(buffer, 0, count)
            if (read.size() > most) throw IOException("the list is too long")
        }
    }

    companion object {
        private const val TAG = "FsKeyboard"
        private const val KEY_NEXT = "nextCheckAt"
        private const val KEY_TAG = "etag"
        private const val AGENT = "FsKeyboard"
        private const val MOST_BYTES = 4_000_000
        const val AFTER_FAILURE_MS = 60L * 60 * 1000
        val ON_MAIN: (Runnable) -> Unit = { Handler(Looper.getMainLooper()).post(it) }

        /** One download of a list at a time in this process. */
        private val running: MutableSet<String> = ConcurrentHashMap.newKeySet()
    }
}
