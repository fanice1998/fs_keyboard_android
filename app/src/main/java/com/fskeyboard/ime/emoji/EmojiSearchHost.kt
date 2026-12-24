package com.fskeyboard.ime.emoji

import android.content.Context
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.fskeyboard.ime.R
import com.fskeyboard.ime.feixue.Feixue
import com.fskeyboard.ime.keyboard.KeyPrior
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.SyllableTable
import com.fskeyboard.ime.keyboard.ZhuyinCorrector
import com.fskeyboard.ime.selection.Decoder
import kotlin.concurrent.thread

/**
 * The emoji search of one keyboard, with the files and the font it looks things up in. Nothing is opened
 * before the first search. Everything here is for the main thread, except reading the list of words.
 */
internal class EmojiSearchHost(
    private val context: Context,
    private val table: SyllableTable?,
    private val history: EmojiHistory,
    private val correctionEnabled: () -> Boolean,
    private val onChange: () -> Unit,
    private val onPick: (String) -> Unit,
    private val onExit: () -> Unit,
) {
    private var decoder: Decoder? = null
    private var words: EmojiSearch? = null
    private var loading = false
    private val paint = Paint()
    private val drawable = HashMap<String, Boolean>()

    /** Null until the first search. */
    private var session: EmojiSearchSession? = null

    /** The search the keys type into, or null while there is none. */
    val open: EmojiSearchSession? get() = session?.takeIf { it.open }

    /** Opens an empty search on the letters of [base]. */
    fun start(base: KeyboardMode) {
        loadWords()
        val session = session ?: newSession().also { session = it }
        session.open(base)
    }

    /** Forgets what was searched. False when no search was open. The caller shows what comes next. */
    fun stop(): Boolean {
        val open = open ?: return false
        open.close()
        return true
    }

    /** The service ends. The engine stays for the next one. */
    fun release() {
        stop()
        decoder?.close()
        decoder = null
        session = null
    }

    private fun newSession(): EmojiSearchSession {
        val decoder = Feixue.attach(context) { session?.reload() }
        this.decoder = decoder
        return EmojiSearchSession(
            decoder = decoder,
            corrector = table?.let { ZhuyinCorrector(it) },
            correctionEnabled = correctionEnabled,
            prior = table?.let { KeyPrior(it) },
            find = { word -> words?.find(word, history.all(), canShow = ::canShow).orEmpty().map { it.emoji } },
            recent = { history.all().ifEmpty { EmojiCatalog.load(context).firstOrNull()?.items.orEmpty() }.take(RECENT) },
            nothingFound = context.getString(R.string.emoji_search_nothing),
            onChange = onChange,
            onPick = onPick,
            onExit = onExit,
        )
    }

    /** An emoji newer than the phone's font would be an empty box. */
    private fun canShow(emoji: String): Boolean = drawable.getOrPut(emoji) { paint.hasGlyph(emoji) }

    private fun loadWords() {
        if (words != null || loading) return
        loading = true
        val main = Handler(Looper.getMainLooper())
        thread(name = "fs-emoji-words", isDaemon = true) {
            // Without the list the search finds nothing, and the next one tries again.
            val read = runCatching { context.assets.open(EmojiSearch.ASSET).bufferedReader().use { EmojiSearch.read(it) } }
                .onFailure { Log.w("FsKeyboard", "emoji words did not open", it) }
                .getOrNull()
            main.post {
                loading = false
                words = read
                session?.reload()
            }
        }
    }

    private companion object {
        const val RECENT = 40
    }
}
