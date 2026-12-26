package com.fskeyboard.ime.candidate

import android.content.Context
import com.fskeyboard.ime.CrashLog
import com.fskeyboard.ime.CrashSummary
import com.fskeyboard.ime.emoji.EmojiHistory
import com.fskeyboard.ime.feixue.Feixue
import com.fskeyboard.ime.handwriting.GestureLog
import com.fskeyboard.ime.keyboard.DeleteLog
import com.fskeyboard.ime.keyboard.SelectionLog
import com.fskeyboard.ime.keyboard.TouchLog
import com.fskeyboard.ime.lexicon.FsLexicon
import com.fskeyboard.ime.lexicon.OldUserWords
import com.fskeyboard.ime.settings.KeyboardPreferences
import com.fskeyboard.ime.trade.TradeAsking
import java.io.File

/** Files of [CandidateController] under filesDir. */
internal object LearnedFiles {
    const val PICKS = "lexicon/pick_memory.tsv"
    const val PREFERENCE = "lexicon/candidate_pref.tsv"
    const val ENGLISH = "lexicon/user_english.tsv"
    const val EMAILS = "lexicon/email_domains.tsv"
    const val SYMBOLS = "lexicon/symbols.tsv"

    /** Before #229 the text of a password field got into this file too, and nothing tells the two apart. */
    const val OLD_SYMBOLS = "lexicon/symbol_freq.tsv"
}

/** What the keyboard remembers, in the parts the user can clear on their own. [files] are under filesDir. */
internal enum class LearnedPart(vararg val files: String) {
    /** Picked, ranked, hidden and taught words. Earlier versions wrote user.tsv and [OldUserWords]. */
    WORDS(
        LearnedFiles.PICKS, LearnedFiles.PREFERENCE, FsLexicon.FILE_NAME, "lexicon/user.tsv", OldUserWords.FILE,
    ),

    /** English words, the symbols after a word, email accounts, and how often words of a trade were typed. */
    TYPING(
        LearnedFiles.ENGLISH, LearnedFiles.SYMBOLS, LearnedFiles.OLD_SYMBOLS, LearnedFiles.EMAILS, TradeAsking.FILE,
    ),
    EMOJI,
    TOUCHES(TouchLog.FILE_NAME),
    LOGS(SelectionLog.FILE_NAME, DeleteLog.FILE_NAME, GestureLog.FILE_NAME, CrashLog.FILE_NAME, CrashSummary.FILE_NAME),
    ;

    /** Deletes the files, with what a save or SQLite may have left beside them. */
    fun deleteFiles(filesDir: File) {
        for (name in files) for (suffix in LEFTOVERS) File(filesDir, name + suffix).delete()
    }

    private companion object {
        val LEFTOVERS = listOf("", ".tmp", ".partial", "-journal", "-wal", "-shm")
    }
}

/**
 * Clears [parts] for good. The keyboard may be running with its own copy in memory, which its next save would
 * write back, so the counters tell it to drop that copy before it is used again. Call it on the main thread.
 */
internal fun clearLearned(context: Context, parts: Set<LearnedPart>) {
    val prefs = KeyboardPreferences(context)
    val oldWords = File(context.filesDir, OldUserWords.FILE).isFile
    for (part in parts) {
        part.deleteFiles(context.filesDir)
        when (part) {
            LearnedPart.WORDS, LearnedPart.TYPING -> prefs.noteLearnedCleared(part)
            LearnedPart.EMOJI -> EmojiHistory(context).clear()
            LearnedPart.TOUCHES -> prefs.noteTouchLogCleared()
            LearnedPart.LOGS -> {
                prefs.noteSelectionLogCleared()
                prefs.noteDeleteLogCleared()
                prefs.noteGestureLogCleared()
            }
        }
    }
    // The engine read these words when it opened. The next show of the keyboard opens it again.
    if (oldWords && LearnedPart.WORDS in parts) Feixue.release()
}
