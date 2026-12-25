package com.fskeyboard.ime.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * A newer release found on GitHub. [version] is the tag without the v prefix,
 * so it can be compared with the installed versionName.
 */
internal data class UpdateOffer(val version: String, val apkUrl: String)

/**
 * What a manual check reports to the settings page. Failed is a network or
 * GitHub answer problem; Current means this build is the newest one.
 */
internal sealed interface CheckResult {
    data class Available(val offer: UpdateOffer) : CheckResult
    object Current : CheckResult
    object Failed : CheckResult
}

/**
 * Release tag against versionName. Both accept a v prefix, and both cut at the
 * first '-' or '+', so a debug or snapshot suffix does not change the comparison.
 */
internal object ReleaseVersion {
    internal fun parts(name: String): List<Int> {
        val cleaned = name.trim().trimStart('v', 'V').substringBefore('-').substringBefore('+')
        return cleaned.split('.').mapNotNull { it.toIntOrNull() }
    }

    /** True when [latest] sorts after [installed]. Equal or unreadable names never update. */
    internal fun isNewer(latest: String, installed: String): Boolean {
        val left = parts(latest)
        val right = parts(installed)
        if (left.isEmpty() || right.isEmpty()) return false
        for (index in 0 until maxOf(left.size, right.size)) {
            val a = left.getOrNull(index) ?: 0
            val b = right.getOrNull(index) ?: 0
            if (a != b) return a > b
        }
        return false
    }
}

/**
 * Picks the newest keyboard version from GitHub's list of releases. The repository also publishes
 * model data as releases, so a release counts only when its tag is a version and it carries an .apk.
 * Drafts and prereleases do not count. A body that is not a list of releases throws.
 */
internal object ReleaseJson {
    private val VERSION_TAG = Regex("""[vV]?\d+(\.\d+)+""")

    internal fun newest(body: String): UpdateOffer? {
        val releases = JSONArray(body)
        return (0 until releases.length())
            .mapNotNull { offer(releases.getJSONObject(it)) }
            .reduceOrNull { best, next -> if (ReleaseVersion.isNewer(next.version, best.version)) next else best }
    }

    private fun offer(release: JSONObject): UpdateOffer? {
        if (release.optBoolean("draft") || release.optBoolean("prerelease")) return null
        val tag = release.optString("tag_name").trim()
        if (!VERSION_TAG.matches(tag)) return null
        val assets = release.optJSONArray("assets") ?: return null
        val apk = (0 until assets.length())
            .map { assets.getJSONObject(it).optString("browser_download_url") }
            .firstOrNull { it.endsWith(".apk") } ?: return null
        return UpdateOffer(version = tag.trimStart('v', 'V'), apkUrl = apk)
    }
}

/**
 * Checks GitHub for a release newer than the installed build, at most once per
 * check interval, and remembers a pending offer so the chip survives process
 * death. The download lands in the cache and the system package installer
 * opens through FileProvider. A test build never checks or installs: a release
 * has another package name, so it would become a second app without the learned words.
 */
internal class AppUpdater(
    private val context: Context,
    private val apiUrl: String = "https://api.github.com/repos/fanice1998/fs_keyboard_android/releases?per_page=100",
    private val main: Handler = Handler(Looper.getMainLooper()),
) {
    private val prefs = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    /** The debug build. Its new versions are handed over by hand, not through GitHub releases. */
    val isTestBuild: Boolean get() = context.packageName.endsWith(".debug")

    /**
     * Called when the keyboard opens. A remembered offer comes back at once;
     * a fresh check runs on its own thread and reports on the main thread.
     * Null clears the chip, so an up-to-date build shows the idle row again.
     */
    fun maybeCheck(onUpdate: (UpdateOffer?) -> Unit) {
        if (isTestBuild) return
        val cached = cachedOffer()
        if (cached != null) main.post { onUpdate(cached) }
        if (System.currentTimeMillis() - prefs.getLong(KEY_AT, 0L) < CHECK_INTERVAL_MS) return
        prefs.edit().putLong(KEY_AT, System.currentTimeMillis()).apply()
        Thread({
            try {
                val found = fetch()
                if (found != null) {
                    prefs.edit().putString(KEY_VERSION, found.version).putString(KEY_URL, found.apkUrl).apply()
                    main.post { onUpdate(found) }
                } else {
                    // Up to date. The installer may have run since the last check.
                    prefs.edit().remove(KEY_VERSION).remove(KEY_URL).apply()
                }
            } catch (_: Throwable) {
                // Offline, or GitHub refused. The remembered offer stays as it is.
            }
        }, "fskeyboard-update").apply { isDaemon = true }.start()
    }

    /**
     * The settings page's manual check. The interval does not apply, and the
     * result tells "up to date" apart from "GitHub did not answer".
     */
    fun checkNow(onResult: (CheckResult) -> Unit) {
        Thread({
            val result = try {
                val found = fetch()
                if (found != null) {
                    prefs.edit().putString(KEY_VERSION, found.version).putString(KEY_URL, found.apkUrl).apply()
                    CheckResult.Available(found)
                } else {
                    prefs.edit().remove(KEY_VERSION).remove(KEY_URL).apply()
                    CheckResult.Current
                }
            } catch (_: Throwable) {
                CheckResult.Failed
            }
            main.post { onResult(result) }
        }, "fskeyboard-update-check").apply { isDaemon = true }.start()
    }

    /**
     * Downloads the release APK into the cache and opens the system installer.
     * The caller is the visible IME, so the installer activity may start.
     */
    fun install(offer: UpdateOffer, onDone: (Boolean) -> Unit = {}) {
        Thread({
            val ok = download(offer)
            main.post { onDone(ok) }
        }, "fskeyboard-update-download").apply { isDaemon = true }.start()
    }

    /** The remembered offer, when it is still newer than the installed build. */
    private fun cachedOffer(): UpdateOffer? {
        val version = prefs.getString(KEY_VERSION, null) ?: return null
        val url = prefs.getString(KEY_URL, null) ?: return null
        val offer = UpdateOffer(version, url)
        return if (ReleaseVersion.isNewer(offer.version, installedVersion())) offer else null
    }

    /**
     * The newest keyboard release that is newer than the installed build, or null when this
     * build is current. Throws when GitHub is unreachable or answers another way.
     */
    private fun fetch(): UpdateOffer? {
        val connection = URL(apiUrl).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            if (connection.responseCode !in 200..299) error("release http ${connection.responseCode}")
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val offer = ReleaseJson.newest(body) ?: return null
            return if (ReleaseVersion.isNewer(offer.version, installedVersion())) offer else null
        } finally {
            connection.disconnect()
        }
    }

    private fun download(offer: UpdateOffer): Boolean {
        return try {
            val dir = File(context.cacheDir, "update").apply { mkdirs() }
            // Other versions' apks and partials. This version's partial stays
            // so a resume can continue it; the copy below still rewrites that file.
            deleteStaleUpdateCache(dir, offer.version)
            val partial = File(dir, updatePartialName(offer.version))
            val target = File(dir, updateApkName(offer.version))
            val connection = URL(offer.apkUrl).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = true
            try {
                if (connection.responseCode !in 200..299) return false
                connection.inputStream.use { input ->
                    partial.outputStream().use { output -> input.copyTo(output) }
                }
            } finally {
                connection.disconnect()
            }
            if (!partial.renameTo(target)) {
                partial.copyTo(target, overwrite = true)
                partial.delete()
            }
            openInstaller(target)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun openInstaller(file: File) {
        val uri: Uri = FileProvider.getUriForFile(context, AUTHORITY, file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    /** The installed versionName. Shown on the settings page as it is. */
    fun installedVersion(): String {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    private companion object {
        const val NAME = "fsupdate"
        const val KEY_AT = "checkedAt"
        const val KEY_VERSION = "version"
        const val KEY_URL = "url"
        const val AUTHORITY = "com.fskeyboard.ime.update_provider"

        /** One check per twelve hours. The keyboard opens many times a day. */
        const val CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L
    }
}

internal fun updateApkName(version: String): String = "fskeyboard-$version.apk"

internal fun updatePartialName(version: String): String = "${updateApkName(version)}.partial"

/**
 * Names to remove from `cacheDir/update` before downloading [version].
 * Keeps that version's finished apk until the new file replaces it, and keeps
 * its `.apk.partial` so a resume of the same version still has the bytes.
 * Every other `.apk` and `.partial` goes. Unrelated names stay.
 */
internal fun updateCacheNamesToDelete(names: Collection<String>, version: String): List<String> {
    val keepApk = updateApkName(version)
    val keepPartial = updatePartialName(version)
    return names.filter { name ->
        if (name == keepApk || name == keepPartial) return@filter false
        name.endsWith(".apk") || name.endsWith(".partial")
    }
}

internal fun deleteStaleUpdateCache(dir: File, version: String) {
    val names = dir.list()?.toList() ?: return
    for (name in updateCacheNamesToDelete(names, version)) {
        File(dir, name).delete()
    }
}
