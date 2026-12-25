package com.fskeyboard.ime.update

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AppUpdateTest {
    @Test
    fun aHigherReleaseSortsAfterTheInstalledVersion() {
        assertTrue(ReleaseVersion.isNewer("0.0.5", "0.0.4"))
        assertTrue(ReleaseVersion.isNewer("v0.1.10", "0.1.9"))
        assertTrue(ReleaseVersion.isNewer("1.0.0", "0.1.157"))
        assertFalse(ReleaseVersion.isNewer("0.0.4", "0.0.5"))
        assertFalse(ReleaseVersion.isNewer("0.0.5", "0.0.5"))
        assertFalse(ReleaseVersion.isNewer("0.1.157-debug", "0.1.157"))
        assertFalse(ReleaseVersion.isNewer("", "0.0.4"))
        assertFalse(ReleaseVersion.isNewer("latest", "0.0.4"))
    }

    private fun release(tag: String, vararg files: String, draft: Boolean = false, prerelease: Boolean = false, notes: String = ""): JSONObject {
        val assets = files.map { JSONObject().put("name", it).put("browser_download_url", "$DOWNLOADS/$tag/$it") }
        return JSONObject().put("tag_name", tag).put("draft", draft).put("prerelease", prerelease).put("body", notes).put("assets", JSONArray(assets))
    }

    private fun newest(vararg releases: JSONObject) = ReleaseJson.newest(JSONArray(releases.toList()).toString())

    private val data = release("feixue-data-1", "feixue-data-1.zip")

    @Test
    fun aDataReleaseListedFirstIsSkipped() {
        val offer = newest(data, release("v0.0.6", "FsKeyboard-v0.0.6.aab", "FsKeyboard-v0.0.6.apk"), release("v0.0.5", "FsKeyboard-v0.0.5.apk"))
        assertEquals(UpdateOffer("0.0.6", "$DOWNLOADS/v0.0.6/FsKeyboard-v0.0.6.apk"), offer)
    }

    @Test
    fun theNewestVersionWinsWhateverTheOrder() {
        assertEquals("0.1.10", newest(release("v0.1.9", "a.apk"), release("v0.1.10", "a.apk"), data, release("v0.0.6", "a.apk"))?.version)
    }

    @Test
    fun onlyAPublishedVersionWithAnApkCounts() {
        assertNull(newest())
        assertNull(newest(data))
        // A version number inside another name is not a keyboard version, even with an .apk beside it.
        assertNull(newest(release("feixue-data-1.2", "a.apk"), release("v0.3.0-rc1", "a.apk"), release("latest", "a.apk"), release("2", "a.apk")))
        assertNull(newest(release("v0.2.0"), release("v0.2.0", "FsKeyboard-v0.2.0.aab"), JSONObject().put("tag_name", "v0.2.0")))
        val old = release("v0.1.0", "a.apk")
        assertEquals("0.1.0", newest(release("v0.3.0", "a.apk", draft = true), release("v0.2.0", "a.apk", prerelease = true), old)?.version)
    }

    @Test
    fun wordsInTheReleaseNotesAreNotRead() {
        val notes = "\"tag_name\": \"v9.9.9\", \"browser_download_url\": \"https://example.com/x.apk\""
        assertEquals(UpdateOffer("0.1.0", "$DOWNLOADS/v0.1.0/a.apk"), newest(release("v0.1.0", "a.apk", notes = notes)))
    }

    /** An answer that can not be read must show as a failed check, not as "you have the latest version". */
    @Test
    fun anUnreadableAnswerThrows() {
        for (body in listOf("", "{\"message\": \"Not Found\"}", "<html>")) {
            assertThrows(JSONException::class.java) { ReleaseJson.newest(body) }
        }
    }

    @Test
    fun staleUpdateFilesAreRemovedAndTheCurrentResumeFileStays() {
        val names = listOf(
            "fskeyboard-0.9.apk",
            "fskeyboard-0.9.apk.partial",
            "fskeyboard-1.0.apk",
            "fskeyboard-1.0.apk.partial",
            "notes.txt",
            "leftover.partial",
        )
        assertEquals(
            listOf("fskeyboard-0.9.apk", "fskeyboard-0.9.apk.partial", "leftover.partial"),
            updateCacheNamesToDelete(names, "1.0"),
        )

        val dir = Files.createTempDirectory("update-cache").toFile()
        for (name in names) File(dir, name).writeText("x")
        deleteStaleUpdateCache(dir, "1.0")
        assertFalse(File(dir, "fskeyboard-0.9.apk").exists())
        assertFalse(File(dir, "fskeyboard-0.9.apk.partial").exists())
        assertFalse(File(dir, "leftover.partial").exists())
        assertTrue(File(dir, "fskeyboard-1.0.apk").isFile)
        assertTrue(File(dir, "fskeyboard-1.0.apk.partial").isFile)
        assertTrue(File(dir, "notes.txt").isFile)
    }

    private companion object {
        const val DOWNLOADS = "https://github.com/fanice1998/fs_keyboard_android/releases/download"
    }
}
