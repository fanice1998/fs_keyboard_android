package com.fskeyboard.ime.feixue

import com.fskeyboard.ime.lexicon.OldUserWords
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OldPacksTest {
    @get:Rule
    val files = TemporaryFolder()

    private fun file(path: String) = files.root.resolve(path).apply {
        parentFile!!.mkdirs()
        writeText("x")
    }

    @Test
    fun theOldDictionariesGoAndEverythingTheUserTaughtStays() {
        listOf("lingxi/data/lexicon.bin", "lingxi/select/model.onnx", "chiakey/ChiaKeySource.db").forEach(::file)
        val taught = listOf(
            OldUserWords.FILE, "lexicon/pick_memory.tsv", "lexicon/candidate_pref.tsv", "lexicon/user_english.tsv",
            "lexicon/fslexicon.txt", "selection-log.txt",
        )
        taught.forEach(::file)

        Feixue.removeOldPacks(files.root)

        val left = files.root.walk().filter { it.isFile }.map { it.relativeTo(files.root).path }.toSet()
        assertEquals(taught.toSet(), left)
    }
}
