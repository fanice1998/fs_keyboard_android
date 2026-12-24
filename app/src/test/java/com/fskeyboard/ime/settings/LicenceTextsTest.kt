package com.fskeyboard.ime.settings

import com.fskeyboard.ime.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** The texts on the licence page are the ones of what is really in the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LicenceTextsTest {
    private val assets = RuntimeEnvironment.getApplication().assets

    @Test
    fun everyTextButTheWordsIsInEveryBuild() {
        for (text in LicenceText.values()) {
            if (text == LicenceText.WORDS && !text.isIn(assets)) continue
            val lines = text.read(assets)
            assertTrue("$text is empty", lines.isNotEmpty())
            assertTrue("$text has an empty paragraph", lines.none { it.isBlank() })
        }
        assertTrue(LicenceText.APP.read(assets).any { it.contains("Google ML Kit") })
        assertTrue(LicenceText.APACHE.read(assets).any { it.contains("TERMS AND CONDITIONS FOR USE, REPRODUCTION, AND DISTRIBUTION") })
    }

    /** Fails after an update of one of the two libraries. tools/library-notices.py writes the files again. */
    @Test
    fun theLibraryTextsAreOfTheVersionsInTheApp() {
        val build = File("build.gradle.kts").readText()
        for (text in listOf(LicenceText.ONNX, LicenceText.GOOGLE)) {
            val (name, version) = text.read(assets).first().split(' ')
            assertTrue("$name $version is not what the app is built with", build.contains(":$name:$version\""))
        }
    }

    @Test
    fun noWordIsLostOnTheWayToTheScreen() {
        for (text in LicenceText.values().filter { it.isIn(assets) }) {
            val whole = assets.open(text.asset).bufferedReader().use { it.readText() }
            assertEquals("$text", words(whole), words(text.read(assets).joinToString("\n")))
        }
    }

    private fun words(text: String) = text.split(Regex("\\s+")).filter { it.isNotEmpty() }

    @Test
    fun brokenLinesAreJoinedAndListsAreNot() {
        val long = "Permission is hereby granted, free of charge, to any person obtaining"
        assertEquals(
            listOf("$long a copy of this software.", "Ann\nBen", "$long\n- a point"),
            paragraphs("$long\n  a copy of this software.\n\n\nAnn\nBen\r\n\r\n$long\n- a point\n"),
        )
        val name = "A name with a notice and an address that nobody broke at the end of a line, " + "x".repeat(40)
        assertEquals(listOf("$name\n$name"), paragraphs("$name\n$name"))
        val rule = "=".repeat(60)
        assertEquals(listOf("$rule\nAbseil"), paragraphs("$rule\nAbseil"))
        assertEquals(emptyList<String>(), paragraphs("\n \n"))
    }

    @Test
    fun everyTextHasItsOwnRowAndName() {
        val all = LicenceText.values()
        assertEquals(all.size, all.map { it.row }.toSet().size)
        assertEquals(all.size, all.map { it.asset }.toSet().size)
        assertTrue(all.none { it.title == 0 || it.title == R.string.licences_title })
    }
}
