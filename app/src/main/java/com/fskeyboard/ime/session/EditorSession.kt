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

    fun commitText(text: String) {
        safely(Unit) { it.commitText(text, 1) }
    }

    fun setComposing(text: String) {
        safely(Unit) { it.setComposingText(text, 1) }
    }

    fun finishComposing() {
        safely(Unit) { it.finishComposingText() }
    }

    /** Empty underline, both calls on one connection. */
    fun clearUnderline() {
        safely(Unit) {
            it.setComposingText("", 1)
            it.finishComposingText()
        }
    }

    fun deleteBefore(n: Int) {
        safely(Unit) { it.deleteSurroundingText(n, 0) }
    }

    /**
     * Deletes one character before the caret, which for an emoji is more than one unit.
     * A newline that [deleteSurroundingText] leaves in place is sent as
     * [KeyEvent.KEYCODE_DEL]. When neither call changes the text, later calls
     * at that same text do not call [deleteSurroundingText] again.
     * A field that cannot be read keeps the single surrounding delete, of one unit.
     */
    fun deleteOne(): Boolean {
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
            return false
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
    fun startInput() {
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

    private fun readBefore(): String? {
        return try {
            textBefore(64)?.toString()
        } catch (_: Exception) {
            null
        }
    }

    private fun readAfter(): String? {
        return try {
            textAfter(64)?.toString()
        } catch (_: Exception) {
            null
        }
    }

    private fun deleteAfter(n: Int) {
        safely(Unit) { it.deleteSurroundingText(0, n) }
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
        return safely(false) { it.setSelection(start, end) }
    }

    /**
     * Navigation keys leave touch mode unless they are marked as a soft-keyboard event.
     * The editor then paints a gray focus wash over the field.
     */
    fun sendDownUp(keyCode: Int, meta: Int) {
        val time = System.currentTimeMillis()
        val flags = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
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
        }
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
