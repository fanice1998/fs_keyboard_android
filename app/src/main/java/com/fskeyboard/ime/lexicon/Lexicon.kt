package com.fskeyboard.ime.lexicon

import android.content.Context
import com.fskeyboard.ime.candidate.WordContinuations
import java.util.concurrent.Executor

/**
 * The words that often follow a text: [WordContinuations] from assets/lexicon/lexicon.bin.
 * A missing file leaves [following] empty. The read stays off the main thread.
 */
internal class AssetLexicon(
    private val context: Context,
    private val post: (Runnable) -> Unit,
    private val worker: Executor,
    @Volatile private var continuations: WordContinuations?,
) {
    fun following(before: String): List<String> {
        return continuations?.following(before).orEmpty()
    }

    /** The same, with up to [limit] words. */
    fun following(before: String, limit: Int): List<String> {
        return continuations?.following(before, limit).orEmpty()
    }

    /** No-op when a table was already supplied. [onReady] runs on [post] after a successful open. */
    fun ensureContinuations(stillOpen: () -> Boolean, onReady: () -> Unit) {
        if (continuations != null) return
        worker.execute {
            val loaded = try {
                context.assets.open(LEXICON_BIN).use { input ->
                    WordContinuations.open(input.readBytes())
                }
            } catch (_: Throwable) {
                null
            }
            post {
                if (!stillOpen() || loaded == null) return@post
                continuations = loaded
                onReady()
            }
        }
    }

    private companion object {
        const val LEXICON_BIN = "lexicon/lexicon.bin"
    }
}
