package com.fskeyboard.ime.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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

    @Test
    fun theReleaseBodyYieldsTheTagAndTheApkAsset() {
        val body = """
            {
              "html_url": "https://github.com/fanice1998/fs_keyboard_android/releases/tag/v0.1.0",
              "tag_name": "v0.1.0",
              "assets": [
                {
                  "name": "FsKeyboard-v0.1.0.aab",
                  "browser_download_url": "https://github.com/fanice1998/fs_keyboard_android/releases/download/v0.1.0/FsKeyboard-v0.1.0.aab"
                },
                {
                  "name": "FsKeyboard-v0.1.0.apk",
                  "browser_download_url": "https://github.com/fanice1998/fs_keyboard_android/releases/download/v0.1.0/FsKeyboard-v0.1.0.apk"
                }
              ]
            }
        """.trimIndent()
        val offer = ReleaseJson.parse(body)!!
        assertEquals("0.1.0", offer.version)
        assertEquals(
            "https://github.com/fanice1998/fs_keyboard_android/releases/download/v0.1.0/FsKeyboard-v0.1.0.apk",
            offer.apkUrl,
        )
    }

    @Test
    fun aReleaseWithoutAnApkAssetYieldsNothing() {
        assertNull(ReleaseJson.parse("{\"tag_name\": \"v0.2.0\"}"))
        assertNull(ReleaseJson.parse("{\"assets\": []}"))
        assertNull(ReleaseJson.parse(""))
    }
}
