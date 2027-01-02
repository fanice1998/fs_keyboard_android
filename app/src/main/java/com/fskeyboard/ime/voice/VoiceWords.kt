package com.fskeyboard.ime.voice

import com.fskeyboard.ime.candidate.EnglishLexicon
import com.fskeyboard.ime.candidate.LearnedFiles
import java.io.File

/** What the offline recognizer is told before it listens, and the last touch on what it answers. */
internal object VoiceWords {
    /**
     * English words that often stand in a Chinese sentence here. Without them the model writes most as Chinese
     * characters that sound alike. They did not change sentences without English, see docs/voice.md.
     */
    private val COMMON = (
        "meeting bug push share deadline server merge deploy app log Slack email API response pull request review code " +
            "Docker feature GitHub iPhone keyboard Line schedule performance commit branch release Linux Android Claude " +
            "Telegram YouTube Google Instagram Discord Wi-Fi"
        ).split(' ')

    /** The user's own English words first, the ones typed most in front. Nothing of this leaves the phone. */
    fun hints(filesDir: File): String {
        val typed = try {
            EnglishLexicon().apply { loadUser(File(filesDir, LearnedFiles.ENGLISH).readLines()) }.userEntries()
                .filter { (word, count) -> count >= EnglishLexicon.USER_MIN_COUNT && word.length >= SHORTEST }
                .sortedByDescending { it.second }.map { it.first }
        } catch (_: java.io.IOException) {
            emptyList()
        }
        return (typed.take(MOST_TYPED) + COMMON).distinctBy { it.lowercase() }.joinToString("\n")
    }

    /** [text] as it goes into the field. */
    fun tidy(text: String): String {
        var said = text.trim()
        for ((from, to) in HERE) said = said.replace(from, to)
        // A message does not end with a full stop, and the phone's own voice typing writes none. It stays between sentences.
        return said.removeSuffix("。").trimEnd()
    }

    /** The model writes some words the way Hong Kong does. */
    private val HERE = listOf("熒幕" to "螢幕")

    /** TinyASR takes 32 words at most, so the common ones keep some of the room. */
    private const val MOST_TYPED = 16

    /** A shorter one is found everywhere. */
    private const val SHORTEST = 3
}
