package com.fskeyboard.ime.engine

import com.fskeyboard.ime.lexicon.LexiconFiles
import java.io.File

/**
 * One ChiaKey runtime for this process. The lexicon file stays beside
 * [writable] so the engine does not overwrite the release database.
 */
internal class ChiaKeySession(private val root: File) : ZhuyinEngine {
    val database: File = File(root, "ChiaKeySource.db")
    val writable: File = File(root, "writable")

    private val gate = Any()
    @Volatile private var handle = 0L
    private var opening = false

    override val ready: Boolean
        get() = handle != 0L

    /**
     * Opens the native runtime. The database load does not hold [gate], so a
     * field switch can reset or ignore a key instead of waiting on this call.
     */
    fun open(): Boolean {
        synchronized(gate) {
            if (handle != 0L) return true
            if (opening) return false
            opening = true
        }
        var opened = 0L
        try {
            opened = openNative()
        } catch (_: Throwable) {
            opened = 0L
        } finally {
            synchronized(gate) {
                opening = false
                if (handle == 0L && opened != 0L) handle = opened
            }
        }
        return handle != 0L
    }

    private fun openNative(): Long {
        if (!database.isFile) return 0L
        // A short or non-SQLite download must not reach the native runtime.
        if (!LexiconFiles.hasSqliteHeader(database)) return 0L
        if (!ChiaKeyNative.ensureLoaded()) return 0L
        writable.mkdirs()
        File(writable, "Preferences").mkdirs()
        val marker = File(database.parentFile, LexiconFiles.CHIAKEY_MARKER)
        marker.writeText("1")
        return try {
            val opened = ChiaKeyNative.nativeOpen(writable.absolutePath, database.absolutePath)
            LexiconFiles.noteChiaKeyOpenFinished(database)
            opened
        } finally {
            // A native abort skips this. The marker is how the next start notices.
            marker.delete()
        }
    }

    fun close() = synchronized(gate) {
        val current = handle
        if (current == 0L) return
        handle = 0L
        try {
            ChiaKeyNative.nativeClose(current)
        } catch (_: Throwable) {
            // The handle is already dropped. A later key must not call into it.
        }
    }

    override fun handleAscii(key: Char): ChiaKeyFrame = call { ChiaKeyNative.nativeAscii(it, key) }

    override fun handleKey(code: Int): ChiaKeyFrame = call { ChiaKeyNative.nativeKey(it, code) }

    override fun select(index: Int): ChiaKeyFrame = call { ChiaKeyNative.nativeSelect(it, index) }

    override fun acknowledge() {
        synchronized(gate) {
            val current = handle
            if (current == 0L) return
            try {
                ChiaKeyNative.nativeAck(current)
            } catch (_: Throwable) {
            }
        }
    }

    override fun reset() {
        synchronized(gate) {
            val current = handle
            if (current == 0L) return
            // A failed clear must not drop the runtime. The next key still
            // needs this handle; closing it left zhuyin dead until relaunch.
            try {
                ChiaKeyNative.nativeReset(current)
            } catch (_: Throwable) {
            }
        }
    }

    private fun call(block: (Long) -> String): ChiaKeyFrame = synchronized(gate) {
        val current = handle
        if (current == 0L) {
            ChiaKeyFrame.parse("")
        } else {
            try {
                ChiaKeyFrame.parse(block(current))
            } catch (_: Throwable) {
                ChiaKeyFrame.parse("")
            }
        }
    }
}
