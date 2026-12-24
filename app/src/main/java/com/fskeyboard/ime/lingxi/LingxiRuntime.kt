package com.fskeyboard.ime.lingxi

import android.content.Context
import android.os.Debug
import java.io.File

/**
 * Builds one [LingxiEngine]. Tests pass a stand-in. Production reads the
 * installed pack. A thrown [OutOfMemoryError] is a failed load, not a crash.
 */
internal fun interface LingxiLoader {
    fun load(context: Context, log: (String) -> Unit): LingxiEngine
}

/**
 * The Lingxi engine lives for the process, not for one
 * [android.inputmethodservice.InputMethodService] instance. Switching to
 * another keyboard destroys that service. Loading the pack again allocated a
 * second lexicon and a second OrtSession, and the previous ones were never
 * closed. The slot is replaced when a new service attaches, and the engine
 * already built is handed to that slot. A load already running is not started
 * again.
 */
internal object LingxiRuntime {
    private val gate = Any()
    private var engine: LingxiEngine? = null
    private var loading = false
    private var discard = false
    private var oomBlocked = false
    private var releasedForTrim = false
    private var generation = 0
    private var residentKb = -1L
    private val slots = ArrayList<LingxiSlot>()
    private val waiters = ArrayList<Waiter>()

    fun start(context: Context, slot: LingxiSlot, log: (String) -> Unit) {
        start(context, slot, log, defaultLoader)
    }

    fun start(context: Context, slot: LingxiSlot, log: (String) -> Unit, loader: LingxiLoader) {
        val decision = synchronized(gate) {
            if (slot !in slots) slots.add(slot)
            val ready = engine
            if (ready != null) {
                slot.engine = ready
                Ready(residentKb)
            } else if (loading) {
                // A trim asked to drop this load. The keyboard wants it after all.
                discard = false
                releasedForTrim = false
                replaceWaiter(slot, log)
                Joined
            } else if (oomBlocked) {
                Blocked
            } else {
                loading = true
                releasedForTrim = false
                replaceWaiter(slot, log)
                Begin(generation)
            }
        }
        when (decision) {
            is Ready -> log("lingxi resident kb=${decision.kb}")
            is Begin -> load(context, log, loader, decision.token)
            Joined, Blocked -> Unit
        }
    }

    private fun load(context: Context, log: (String) -> Unit, loader: LingxiLoader, token: Int) {
        Thread({
            if (synchronized(gate) { generation != token }) return@Thread
            var built: LingxiEngine? = null
            var error: Throwable? = null
            try {
                built = loader.load(context, log)
            } catch (thrown: Throwable) {
                error = thrown
                built?.close()
                built = null
            }
            if (built != null) rememberResident()
            val outcome = synchronized(gate) {
                if (generation != token) {
                    Drop(built)
                } else {
                    loading = false
                    if (discard) {
                        discard = false
                        releasedForTrim = true
                        waiters.clear()
                        Drop(built)
                    } else if (built != null) {
                        engine = built
                        releasedForTrim = false
                        for (attached in slots) attached.engine = built
                        val copy = waiters.toList()
                        waiters.clear()
                        Publish(copy)
                    } else {
                        if (error is OutOfMemoryError) oomBlocked = true
                        val copy = waiters.toList()
                        waiters.clear()
                        Fail(copy, error)
                    }
                }
            }
            when (outcome) {
                is Publish -> notify(outcome.waiters, "lingxi resident kb=$residentKb")
                is Fail -> {
                    val name = outcome.error?.javaClass?.simpleName ?: "Error"
                    notify(outcome.waiters, "lingxi pack refused $name")
                }
                is Drop -> outcome.engine?.close()
            }
        }, "fskeyboard-lingxi").apply { isDaemon = true }.start()
    }

    /** One callback per slot. A second attach replaces the first. */
    private fun replaceWaiter(slot: LingxiSlot, log: (String) -> Unit) {
        waiters.removeAll { it.slot === slot }
        waiters.add(Waiter(slot, log))
    }

    /** The service is gone. The engine stays for the next one. */
    fun detach(slot: LingxiSlot) = synchronized(gate) {
        slots.remove(slot)
        waiters.removeAll { it.slot === slot }
    }

    /**
     * Drops the resident engine so the process can give memory back.
     * A load still running is closed when it finishes, unless a new [start]
     * asks to keep it. The next show of the keyboard loads the pack again.
     */
    fun release() {
        val closing = synchronized(gate) {
            for (slot in slots) slot.engine = null
            val current = engine
            engine = null
            if (loading) {
                discard = true
                releasedForTrim = true
                null
            } else {
                if (current != null) {
                    releasedForTrim = true
                    oomBlocked = false
                }
                current
            }
        }
        closing?.close()
    }

    /** True after [release] until a load is published again. */
    fun releasedForTrim(): Boolean = synchronized(gate) { releasedForTrim }

    /** True once a load died with [OutOfMemoryError] and has not been released. */
    fun oomBlocked(): Boolean = synchronized(gate) { oomBlocked }

    /** Drops process state. Unit tests call this so later tests start clean. */
    fun resetForTest() {
        val closing = synchronized(gate) {
            generation += 1
            loading = false
            discard = false
            oomBlocked = false
            releasedForTrim = false
            residentKb = -1L
            waiters.clear()
            for (slot in slots) slot.engine = null
            slots.clear()
            val current = engine
            engine = null
            current
        }
        closing?.close()
    }

    private fun rememberResident() {
        residentKb = runCatching { Debug.getPss() }.getOrDefault(residentKb)
    }

    private fun notify(waiting: List<Waiter>, line: String) {
        for (waiter in waiting) {
            runCatching { waiter.log(line) }
        }
    }

    private class Waiter(val slot: LingxiSlot, val log: (String) -> Unit)

    private sealed interface Start
    private class Ready(val kb: Long) : Start
    private object Joined : Start
    private object Blocked : Start
    private class Begin(val token: Int) : Start

    private sealed interface Outcome
    private class Publish(val waiters: List<Waiter>) : Outcome
    private class Fail(val waiters: List<Waiter>, val error: Throwable?) : Outcome
    private class Drop(val engine: LingxiEngine?) : Outcome

    private val defaultLoader = LingxiLoader { context, log ->
        val app = context.applicationContext
        val root = File(app.filesDir, "lingxi")
        com.fskeyboard.ime.lexicon.LexiconFiles.recoverLingxi(
            root,
            app.filesDir,
            com.fskeyboard.ime.lexicon.LexiconDownload.PACK_FILES,
        )
        val installed = install(app)
        val names = com.fskeyboard.ime.lexicon.LexiconDownload.PACK_FILES
        val complete = names.all { name ->
            val file = File(root, name)
            file.isFile && file.length() > 0L
        }
        if (complete) com.fskeyboard.ime.lexicon.LexiconFiles.markLingxiVerified(root)
        val marker = File(root, com.fskeyboard.ime.lexicon.LexiconFiles.LINGXI_MARKER)
        marker.parentFile?.mkdirs()
        marker.writeText("1")
        try {
            // Earlier versions kept an 80 MB database there. Nothing opens it any more.
            File(app.filesDir, "chiakey/ChiaKeySource.db").delete()
            val user = File(app.filesDir, com.fskeyboard.ime.lexicon.OldUserWords.FILE)
            val engine = loadLingxiEngine(installed, user, log, bundledRules(app, log))
            com.fskeyboard.ime.lexicon.LexiconFiles.noteLingxiOpenFinished(root)
            engine
        } finally {
            marker.delete()
        }
    }

    private fun bundledRules(context: Context, log: (String) -> Unit): LingxiRules {
        fun read(name: String): List<String>? = try {
            context.assets.open("lingxi-rules/$name").bufferedReader(Charsets.UTF_8).use { it.readLines() }
        } catch (_: Exception) {
            null
        }
        return try {
            LingxiRules.parse(read("variant-order.tsv"), read("rerank-protect.tsv"), read("word-boost.tsv"), log)
        } catch (error: Throwable) {
            log("lingxi rules skipped ${error.javaClass.simpleName}")
            LingxiRules.EMPTY
        }
    }

    private fun install(context: Context): File {
        val root = File(context.filesDir, "lingxi")
        for (name in ASSETS) copyAsset(context, root, name)
        // A stale marker would describe a lexicon this pack did not merge.
        if (assetExists(context, MERGED_MARKER)) {
            copyAsset(context, root, MERGED_MARKER)
        } else {
            File(root, MERGED_MARKER).delete()
        }
        return root
    }

    private fun assetExists(context: Context, name: String): Boolean {
        return try {
            context.assets.open("lingxi/$name").close()
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun copyAsset(context: Context, root: File, name: String) {
        val asset = "lingxi/$name"
        val dest = File(root, name)
        // A pack the settings page downloaded has no bundled asset. The
        // downloaded file stands in for it, and the load below reads it as is.
        val input = try {
            context.assets.open(asset)
        } catch (_: Exception) {
            if (!dest.isFile) error("lingxi pack is neither bundled nor downloaded: $asset")
            return
        }
        // openFd only works for uncompressed assets. The big tables are stored
        // that way and skipped when the copy already matches. Compressed json
        // falls through and is copied from the stream.
        val packed = runCatching { context.assets.openFd(asset).use { it.length } }.getOrNull()
        if (packed != null && dest.isFile && dest.length() == packed) {
            input.close()
            return
        }
        dest.parentFile?.mkdirs()
        val partial = File(dest.parentFile, "${dest.name}.partial")
        input.use { stream ->
            partial.outputStream().use { output -> stream.copyTo(output) }
        }
        if (!partial.renameTo(dest)) {
            partial.copyTo(dest, overwrite = true)
            partial.delete()
        }
    }

    private val ASSETS = listOf(
        "lexicon.bin",
        "lm.bin",
        "english/words.bin",
        "select/model.onnx",
        "select/vocab.json",
        "select/manifest.json",
    )

    private const val MERGED_MARKER = "lexicon.merged"
}

internal class LingxiSlot {
    @Volatile var engine: LingxiEngine? = null
}
