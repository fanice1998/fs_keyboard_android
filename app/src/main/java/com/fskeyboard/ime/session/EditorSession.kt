package com.fskeyboard.ime.session

import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.os.Bundle
import java.util.ArrayDeque
import java.util.IdentityHashMap

/**
 * The only type that writes the field or reads the caret.
 * Callers keep their own try/catch; these methods do not swallow failures.
 */
internal class EditorSession(
    private val connection: () -> InputConnection?,
) {
    fun hasField(): Boolean = connection() != null

    /** What the app has told of our writes, and what is still to come. */
    val reports = FieldReports()

    /** The composing text as we wrote it last. The app may have ended it since. */
    private var word = ""

    /** How often a write found that the app had ended the composing text. For the delete record. */
    var mendedWords = 0
        private set

    /** Told of all text that was typed and is in the field to stay, a word or a sign at a time. */
    var onWritten: ((String) -> Unit)? = null

    /**
     * Whether the field is a terminal. The composing text is all it has of its own, so it never ends one unasked,
     * and what is taken out as text would first go to the program and then need deletes there.
     */
    var isTerminal: () -> Boolean = { false }

    /** False while something goes into the field that nobody typed. */
    private var typing = true

    /** Like [commitText], for text that was not typed, like a clip or a code. */
    fun insertText(text: String) {
        typing = false
        try {
            commitText(text)
        } finally {
            typing = true
        }
    }

    private fun written(text: String) {
        if (typing && text.isNotEmpty()) onWritten?.invoke(text)
    }

    /** Replaces the composing text, also when the app has ended it: the letters are in the field all the same. */
    fun commitText(text: String) {
        val open = openWord()
        when {
            open == null -> writeCommit(text)
            open.tail.isEmpty() && text.startsWith(word) -> batch {
                // The letters stay as they are. Only what comes behind them is new.
                val rest = text.substring(word.length)
                finishComposing()
                if (rest.isNotEmpty()) writeCommit(rest)
            }
            reports.keepsWords == true -> writeCommit(text)
            else -> batch {
                takeOut(open)
                writeCommit(text)
            }
        }
    }

    private fun writeCommit(text: String) {
        safely(Unit) { it.commitText(text, 1) }
        word = ""
        reports.wrote(text.length, composing = false)
        written(text)
    }

    /**
     * Shows [text] in place of the composing text before it. An app may have ended that one, and the news of it can
     * be on its way still. The new text would then come behind the old one ("hel" + "hell"). While that is possible
     * the field is read again, and the old text taken out.
     */
    fun setComposing(text: String) {
        val open = openWord()
        if (open == null) {
            writeComposing(text)
            return
        }
        val reach = word.length + text.length + READ_CHARS
        batch {
            val before = readBefore(reach)
            writeComposing(text)
            val after = readBefore(reach)
            if (before == null || after == null || !before.endsWith(open.head)) return@batch
            val replaced = before.dropLast(open.head.length) + text
            if (isEndOf(replaced, after, reach) || !isEndOf(before + text, after, reach)) return@batch
            mendedWords++
            reports.wasBehind(open.head.length)
            endComposing()
            deleteAround(open.head.length + text.length, open.tail.length)
            writeComposing(text)
        }
    }

    private fun writeComposing(text: String) {
        safely(Unit) { it.setComposingText(text, 1) }
        word = text
        reports.wrote(text.length, composing = true)
    }

    /** Whether [read], up to [reach] characters in front of the caret, is what [text] ends with. All of it, if it is shorter. */
    private fun isEndOf(text: String, read: String, reach: Int): Boolean =
        if (read.length < reach && text.length < reach) read == text else {
            val length = minOf(read.length, text.length)
            read.regionMatches(read.length - length, text, text.length - length, length)
        }

    /** The composing text on both sides of the caret. */
    private class OpenWord(val head: String, val tail: String)

    /** The composing text, when it cannot be trusted to be one still. */
    private fun openWord(): OpenWord? {
        if (word.isEmpty() || !reports.wordInDoubt || isTerminal()) return null
        val place = reports.now ?: return null
        val at = place.start - place.wordStart
        if (place.start != place.end || at !in 0..word.length || place.wordEnd - place.wordStart != word.length) return null
        return OpenWord(word.take(at), word.drop(at))
    }

    /**
     * The app reported the caret at [caret] and no composing text, while the word that began at [start] is to stay open.
     * True when its letters are still there. They are then replaced as text by the next write. False when they are not,
     * as after a message was sent: writing the word again would bring it back.
     */
    fun keepsWord(start: Int, caret: Int): Boolean {
        val at = caret - start
        if (word.isEmpty() || at !in 0..word.length) return false
        val before = readBefore(at + READ_CHARS) ?: return true
        val after = readAfter(word.length - at + 1) ?: return true
        if (!before.endsWith(word.take(at)) || !after.startsWith(word.drop(at))) return false
        reports.keepWord(start, start + word.length)
        return true
    }

    /** Takes the letters of [open] out, whether or not they are composing text still. */
    private fun takeOut(open: OpenWord) {
        val there = readBefore(open.head.length + READ_CHARS)?.endsWith(open.head) == true
        if (there) {
            endComposing()
            deleteAround(open.head.length, open.tail.length)
        } else {
            writeComposing("")
        }
    }

    private fun deleteAround(before: Int, after: Int) {
        safely(Unit) { it.deleteSurroundingText(before, after) }
        reports.deleted(before)
    }

    /** Ends the composing text. It stays in the field as it is. */
    fun finishComposing() {
        val left = word
        endComposing()
        written(left)
    }

    private fun endComposing() {
        safely(Unit) { it.finishComposingText() }
        word = ""
        reports.finished()
    }

    /** Empty underline, both calls on one connection. */
    fun clearUnderline() {
        val open = openWord()
        if (open != null && reports.keepsWords != true) {
            batch { takeOut(open) }
            return
        }
        safely(Unit) {
            it.setComposingText("", 1)
            it.finishComposingText()
        }
        word = ""
        reports.wrote(0, composing = true)
    }

    fun deleteBefore(n: Int) = deleteAround(n, 0)

    /**
     * Deletes one character before the caret, which for an emoji is more than one unit.
     * A newline that [deleteSurroundingText] leaves in place is sent as
     * [KeyEvent.KEYCODE_DEL]. When neither call changes the text, later calls
     * at that same text do not call [deleteSurroundingText] again.
     * A field that cannot be read keeps the single surrounding delete, of one unit.
     */
    fun deleteOne(): Boolean {
        // Nothing is being composed for the keyboard, so nothing may be for the app: it deletes in front of that.
        if (word.isNotEmpty()) finishComposing()
        val before = readBefore()
        val firstOfPress = pressJustBegan
        pressJustBegan = false
        lastDeleteOutcome = DeleteOutcome.CHANGED
        if (before == null) {
            deleteBefore(1)
            stalledBefore = null
            lastDeleteOutcome = DeleteOutcome.UNREADABLE
            return true
        }
        if (before.isEmpty()) {
            lastDeleteOutcome = DeleteOutcome.EMPTY
            // No text here, but the key can still mean something to the app: join this paragraph to the one
            // before it, or take out a name that is not text. Only for a press, so a hold stops here.
            if (!firstOfPress) return false
            sendDel()
            return !readBefore().isNullOrEmpty()
        }
        if (before == stalledBefore) {
            lastDeleteOutcome = DeleteOutcome.STALLED
            return false
        }
        deleteBefore(lastCharacterLength(before))
        val midway = readBefore()
        if (midway != null && midway != before) {
            stalledBefore = null
            deletesTakeEffect = true
            skippedAt = null
            return true
        }
        // Some editors read the old text for a moment after a delete. When this field's deletes have
        // been working, a read that did not change is that delay, not a delete that failed. This only
        // holds inside one hold: the first delete of a new press always gets the key event.
        // A newline is the one thing deleteSurroundingText is known to leave, so it also gets it.
        val newline = before.endsWith('\n') || before.endsWith('\r')
        if (midway != null && deletesTakeEffect && !firstOfPress && !newline && before != skippedAt) {
            skippedAt = before
            lastDeleteOutcome = DeleteOutcome.STALE_READ
            return true
        }
        skippedAt = null
        // The delete did not do what was expected of it.
        reports.unknown()
        sendDel()
        val after = readBefore()
        val changed = after != null && after != before
        stalledBefore = if (changed) null else before
        // deleteSurroundingText did not change the text here, so it does not count as working.
        deletesTakeEffect = false
        if (!changed) lastDeleteOutcome = DeleteOutcome.STALLED
        return changed
    }

    /** What the last [deleteOne] did, for the delete record. Holds no text. */
    enum class DeleteOutcome(val label: String) {
        CHANGED("changed"),
        STALE_READ("stale-read"),
        STALLED("stalled"),
        EMPTY("empty"),
        UNREADABLE("unreadable"),
    }

    var lastDeleteOutcome: DeleteOutcome = DeleteOutcome.CHANGED
        private set

    /**
     * A new press of a delete key. A stall only holds within one hold, so a fresh tap always tries.
     */
    fun beginDeletePress() {
        stalledBefore = null
        stalledAfter = null
        skippedAt = null
        pressJustBegan = true
    }

    /** A new field: nothing learned about the old one applies. */
    fun startInput(start: Int = -1, end: Int = -1) {
        word = ""
        reports.startInput(start, end)
        stalledBefore = null
        stalledAfter = null
        skippedAt = null
        deletesTakeEffect = false
        pressJustBegan = false
    }

    /** The caret moved, so what an earlier delete saw no longer applies. */
    fun caretMoved() {
        stalledBefore = null
        stalledAfter = null
        skippedAt = null
    }

    /**
     * Deletes one unit after the caret.
     * Text that [deleteSurroundingText] leaves in place is sent as
     * [KeyEvent.KEYCODE_FORWARD_DEL]. When neither call changes the text, later calls
     * at that same text do not call [deleteSurroundingText] again.
     * A field that cannot be read keeps the single surrounding delete.
     * The stall is separate from [deleteOne].
     */
    fun deleteForward(): Boolean {
        val after = readAfter()
        if (after == null) {
            deleteAfter(1)
            stalledAfter = null
            return true
        }
        if (after.isEmpty() || after == stalledAfter) return false
        deleteAfter(1)
        val midway = readAfter()
        if (midway != null && midway != after) {
            stalledAfter = null
            return true
        }
        sendForwardDel()
        val later = readAfter()
        val changed = later != null && later != after
        stalledAfter = if (changed) null else after
        return changed
    }

    private var stalledBefore: String? = null
    private var skippedAt: String? = null
    private var deletesTakeEffect = false
    private var pressJustBegan = false
    private var stalledAfter: String? = null

    private fun readBefore(n: Int = READ_CHARS): String? {
        return try {
            textBefore(n)?.toString()
        } catch (_: Exception) {
            null
        }
    }

    private fun readAfter(n: Int = READ_CHARS): String? {
        return try {
            textAfter(n)?.toString()
        } catch (_: Exception) {
            null
        }
    }

    private fun deleteAfter(n: Int) {
        deleteAround(0, n)
    }

    private fun sendDel() {
        sendPlain(KeyEvent.KEYCODE_DEL)
    }

    private fun sendForwardDel() {
        sendPlain(KeyEvent.KEYCODE_FORWARD_DEL)
    }

    private fun sendPlain(keyCode: Int) {
        val time = System.currentTimeMillis()
        val flags = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        reports.unknown()
        safely(Unit) {
            it.sendKeyEvent(softKeyEvent(time, KeyEvent.ACTION_DOWN, keyCode, 0, flags))
            it.sendKeyEvent(softKeyEvent(time, KeyEvent.ACTION_UP, keyCode, 0, flags))
        }
    }

    fun selectedText(): CharSequence? = safely(null) { it.getSelectedText(0) }

    fun textBefore(n: Int): CharSequence? = safely(null) { it.getTextBeforeCursor(n, 0) }

    fun textAfter(n: Int): CharSequence? = safely(null) { it.getTextAfterCursor(n, 0) }

    fun extractedText(maxChars: Int): ExtractedText? {
        val request = ExtractedTextRequest().apply { hintMaxChars = maxChars }
        return safely(null) { it.getExtractedText(request, 0) }
    }

    fun setSelection(start: Int, end: Int): Boolean {
        return safely(false) { it.setSelection(start, end) }.also { if (it) reports.selected(start, end) }
    }

    /**
     * Navigation keys leave touch mode unless they are marked as a soft-keyboard event.
     * The editor then paints a gray focus wash over the field.
     */
    fun sendDownUp(keyCode: Int, meta: Int) {
        val time = System.currentTimeMillis()
        val flags = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        val left = word
        word = ""
        reports.unknown()
        written(left)
        safely(Unit) {
            it.finishComposingText()
            it.sendKeyEvent(softKeyEvent(time, KeyEvent.ACTION_DOWN, keyCode, meta, flags))
            it.sendKeyEvent(softKeyEvent(time, KeyEvent.ACTION_UP, keyCode, meta, flags))
        }
    }

    /** Null when the field is gone. False when the editor ignored the action. */
    fun performAction(actionId: Int): Boolean? {
        return safely(null) { it.performEditorAction(actionId) }
    }

    fun commitContent(info: InputContentInfo, flags: Int, opts: Bundle?): Boolean {
        return safely(false) { it.commitContent(info, flags, opts) }
    }

    /**
     * A field that closed under the key throws [IllegalStateException].
     * Null means there is no connection. Either way the key must not kill the process.
     */
    private fun <T> safely(fallback: T, block: (InputConnection) -> T): T {
        val ic = connection() ?: return fallback
        return try {
            block(ic)
        } catch (_: Throwable) {
            fallback
        }
    }

    inline fun batch(block: () -> Unit) {
        val ic = connection()
        reports.beginBatch()
        try {
            try {
                ic?.beginBatchEdit()
            } catch (_: Throwable) {
                // The field can close mid-edit. The caller still covers the commit.
            }
            block()
        } finally {
            try {
                ic?.endBatchEdit()
            } catch (_: Throwable) {
                // The text is already in the field.
            }
            reports.endBatch()
        }
    }

    private companion object {
        /** How much text in front of the caret a look at the field takes. */
        const val READ_CHARS = 64
    }

    private fun softKeyEvent(time: Long, action: Int, keyCode: Int, meta: Int, flags: Int): KeyEvent {
        val deviceId = KeyCharacterMap.VIRTUAL_KEYBOARD
        val event = KeyEvent(
            time,
            time,
            action,
            keyCode,
            0,
            meta,
            deviceId,
            0,
            flags,
        )
        rememberDispatched(
            event,
            DispatchedKey(
                action = action,
                keyCode = keyCode,
                meta = meta,
                deviceId = deviceId,
                flags = flags,
            ),
        )
        return event
    }
}

/** Arguments passed into a [KeyEvent]. The JVM android.jar drops them, and [KeyEvent.equals] throws. */
internal data class DispatchedKey(
    val action: Int,
    val keyCode: Int,
    val meta: Int,
    val deviceId: Int,
    val flags: Int,
)

private const val DISPATCHED_CAP = 32
private val dispatchedKeys = IdentityHashMap<KeyEvent, DispatchedKey>()
private val dispatchedOrder = ArrayDeque<KeyEvent>()
private val dispatchedLock = Any()

internal fun dispatchedKey(event: KeyEvent): DispatchedKey? {
    synchronized(dispatchedLock) {
        return dispatchedKeys[event]
    }
}

private fun rememberDispatched(event: KeyEvent, record: DispatchedKey) {
    synchronized(dispatchedLock) {
        if (dispatchedKeys.put(event, record) != null) return
        dispatchedOrder.addLast(event)
        while (dispatchedOrder.size > DISPATCHED_CAP) {
            dispatchedKeys.remove(dispatchedOrder.removeFirst())
        }
    }
}
