package com.fskeyboard.ime.decoder

import java.io.File

/**
 * Keeps a network that takes the whole app down from doing it at every start: a crash in native code cannot be
 * caught, and a keyboard that ends as soon as it opens cannot even be typed away.
 *
 * [file] is there while a network is opened and tried out for the first time. One that never got past this
 * [MOST] times in a row is left alone for a day, and typing goes on without it. A new [version] of the app
 * starts over.
 */
internal class OpeningGuard(
    private val file: File?,
    private val version: Long = 0,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Runs [open], or throws when it is one of those. */
    fun <T> watch(open: () -> T): T {
        val file = file ?: return open()
        val before = runCatching { file.readText().trim().split(' ').map(String::toLong) }.getOrNull()
            ?.takeIf { it.size == 3 && it[0] == version }
        val unfinished = before?.get(1) ?: 0
        check(before == null || unfinished < MOST || now() - before[2] !in 0 until PAUSE_MS) {
            "the app ended $unfinished times while ${file.name} opened"
        }
        // Where nothing can be written there is no guard.
        runCatching { file.writeText("$version ${unfinished + 1} ${now()}") }
        try {
            return open()
        } finally {
            file.delete()
        }
    }

    private companion object {
        const val MOST = 3
        const val PAUSE_MS = 24 * 60 * 60 * 1000L
    }
}
