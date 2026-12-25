package com.fskeyboard.ime.session

import android.view.inputmethod.InputConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

class EditorDeleteTest {
    @Test
    fun writtenTextIsToldOnceAndNotWhenNobodyTypedIt() {
        val field = LineField("")
        val session = EditorSession { field.connection() }
        val told = ArrayList<String>()
        session.onWritten = { told += it }

        session.setComposing("ni")
        session.setComposing("你")
        session.commitText("你")
        session.setComposing("hel")
        session.setComposing("hello")
        session.finishComposing()
        session.finishComposing()
        session.commitText(" ")
        session.insertText("from the clipboard")
        session.setComposing("no")
        session.clearUnderline()

        assertEquals(listOf("你", "hello", " "), told)
    }

    @Test
    fun aNewlineThatSurvivesSurroundingDeleteIsRemovedByTheDeleteKey() {
        val field = LineField("前\n")
        val session = EditorSession { field.connection() }

        assertTrue(session.deleteOne())

        assertEquals("前", field.text)
        assertEquals(1, field.surroundingDeletes)
        assertEquals(2, field.deleteKeys)
    }

    @Test
    fun aSecondPressAtTheSameUnchangedTextDoesNotCallSurroundingDeleteAgain() {
        val field = LineField("前\n", acceptDeleteKey = false)
        val session = EditorSession { field.connection() }

        assertFalse(session.deleteOne())
        assertFalse(session.deleteOne())

        assertEquals("前\n", field.text)
        assertEquals(1, field.surroundingDeletes)
        assertEquals(2, field.deleteKeys)
    }

    @Test
    fun aCharacterRemovedBySurroundingDeleteDoesNotAlsoSendTheDeleteKey() {
        val field = LineField("字", surroundingRemoves = true)
        val session = EditorSession { field.connection() }

        assertTrue(session.deleteOne())

        assertEquals("", field.text)
        assertEquals(1, field.surroundingDeletes)
        assertEquals(0, field.deleteKeys)
    }

    @Test
    fun anUnreadableFieldStillDeletesOneSurroundingCharacter() {
        val field = LineField("字", readable = false)
        val session = EditorSession { field.connection() }

        assertTrue(session.deleteOne())

        assertEquals(1, field.surroundingDeletes)
        assertEquals(0, field.deleteKeys)
    }

    @Test
    fun aCharacterRemovedByForwardDeleteDoesNotAlsoSendTheDeleteKey() {
        val field = LineField("字", surroundingRemoves = true)
        val session = EditorSession { field.connection() }

        assertTrue(session.deleteForward())

        assertEquals("", field.text)
        assertEquals(1, field.surroundingDeletes)
        assertEquals(0, field.deletedBefore)
        assertEquals(1, field.deletedAfter)
        assertEquals(0, field.deleteKeys)
    }

    @Test
    fun anUnreadableFieldStillDeletesOneCharacterAfterTheCaret() {
        val field = LineField("字", readable = false)
        val session = EditorSession { field.connection() }

        assertTrue(session.deleteForward())

        assertEquals(1, field.surroundingDeletes)
        assertEquals(0, field.deletedBefore)
        assertEquals(1, field.deletedAfter)
        assertEquals(0, field.deleteKeys)
    }

    @Test
    fun aSecondForwardDeleteAtTheSameUnchangedTextDoesNotCallSurroundingDeleteAgain() {
        val field = LineField("後", acceptDeleteKey = false)
        val session = EditorSession { field.connection() }

        assertFalse(session.deleteForward())
        assertFalse(session.deleteForward())

        assertEquals("後", field.text)
        assertEquals(1, field.surroundingDeletes)
        assertEquals(0, field.deletedBefore)
        assertEquals(1, field.deletedAfter)
        assertEquals(2, field.deleteKeys)
    }

    @Test
    fun aNewPressTriesAgainAfterAStall() {
        val field = LineField("前\n", acceptDeleteKey = false)
        val session = EditorSession { field.connection() }

        assertFalse(session.deleteOne())
        assertFalse(session.deleteOne())
        assertEquals(1, field.surroundingDeletes)

        session.beginDeletePress()
        assertFalse(session.deleteOne())

        assertEquals(2, field.surroundingDeletes)
    }

    @Test
    fun aCaretMoveClearsTheStall() {
        val field = LineField("前\n", acceptDeleteKey = false)
        val session = EditorSession { field.connection() }

        assertFalse(session.deleteOne())
        session.caretMoved()
        assertFalse(session.deleteOne())

        assertEquals(2, field.surroundingDeletes)
    }

    @Test
    fun aLateReadAfterAWorkingDeleteDoesNotSendTheDeleteKeyToo() {
        val field = LineField("字字字", surroundingRemoves = true)
        val session = EditorSession { field.connection() }
        assertTrue(session.deleteOne())

        // The read right after the next delete still shows the old text.
        field.staleReads = 1
        assertTrue(session.deleteOne())

        assertEquals(0, field.deleteKeys)
        assertEquals("字", field.text)
        assertEquals(EditorSession.DeleteOutcome.STALE_READ, session.lastDeleteOutcome)
    }

    @Test
    fun aFieldWhereOnlyTheDeleteKeyWorksGetsItOnEverySingleTapAfterAWorkingField() {
        val working = LineField("字字字", surroundingRemoves = true)
        var current = working
        val session = EditorSession { current.connection() }
        session.beginDeletePress()
        assertTrue(session.deleteOne())

        // A different field: surrounding delete does nothing, the key event works.
        val keyOnly = LineField("甲乙丙丁")
        current = keyOnly
        session.startInput()

        repeat(3) {
            session.beginDeletePress()
            assertTrue(session.deleteOne())
        }

        assertEquals("甲", keyOnly.text)
        assertEquals(3, keyOnly.deleteKeys / 2)
    }

    @Test
    fun aTapAfterAWorkingDeleteStillSendsTheKeyWhenTheTextDidNotChange() {
        val field = LineField("字字字", surroundingRemoves = true)
        val session = EditorSession { field.connection() }
        session.beginDeletePress()
        assertTrue(session.deleteOne())

        // New press, stale read: must not be treated as a read delay.
        field.staleReads = 1
        field.surroundingRemoves = false
        session.beginDeletePress()
        session.deleteOne()

        assertEquals(2, field.deleteKeys)
    }

    @Test
    fun aStaleReadInsideAHoldDoesNotDeleteTwoCharacters() {
        val field = LineField("字字字字", surroundingRemoves = true)
        val session = EditorSession { field.connection() }
        session.beginDeletePress()
        assertTrue(session.deleteOne())

        field.staleReads = 1
        assertTrue(session.deleteOne())
        assertEquals(EditorSession.DeleteOutcome.STALE_READ, session.lastDeleteOutcome)
        assertEquals("字字", field.text)
        assertEquals(0, field.deleteKeys)
    }

    /** At the start of a paragraph there is no text to read, and only the app knows what the key does there. */
    @Test
    fun aPressWithNoTextBeforeTheCaretStillSendsTheDeleteKeyAndAHoldDoesNot() {
        val field = LineField("")
        val session = EditorSession { field.connection() }

        session.beginDeletePress()
        assertFalse(session.deleteOne())
        assertEquals(2, field.deleteKeys)
        assertEquals(0, field.surroundingDeletes)

        assertFalse(session.deleteOne())
        assertEquals(2, field.deleteKeys)
        assertEquals(EditorSession.DeleteOutcome.EMPTY, session.lastDeleteOutcome)
    }

    private class LineField(
        start: String,
        private val acceptDeleteKey: Boolean = true,
        private val readable: Boolean = true,
        var surroundingRemoves: Boolean = false,
        /** Reads that still return the text from before the last delete. */
        var staleReads: Int = 0,
    ) : InvocationHandler {
        private var shown: String = start
        var text: String = start
        var surroundingDeletes: Int = 0
        var deletedBefore: Int = 0
        var deletedAfter: Int = 0
        var deleteKeys: Int = 0

        fun connection(): InputConnection {
            return Proxy.newProxyInstance(
                InputConnection::class.java.classLoader,
                arrayOf(InputConnection::class.java),
                this,
            ) as InputConnection
        }

        override fun invoke(proxy: Any?, method: Method, args: Array<out Any>?): Any? {
            return when (method.name) {
                "getTextBeforeCursor" -> {
                    if (!readable) return null
                    val current = if (staleReads > 0 && shown != text) {
                        staleReads -= 1
                        shown
                    } else {
                        shown = text
                        text
                    }
                    val limit = (args?.get(0) as? Number)?.toInt() ?: current.length
                    if (limit >= current.length) current else current.substring(current.length - limit)
                }
                "getTextAfterCursor" -> {
                    if (!readable) return null
                    val limit = (args?.get(0) as? Number)?.toInt() ?: text.length
                    if (limit >= text.length) text else text.substring(0, limit)
                }
                "deleteSurroundingText" -> {
                    surroundingDeletes += 1
                    val beforeCount = (args?.get(0) as? Number)?.toInt() ?: 0
                    val afterCount = (args?.get(1) as? Number)?.toInt() ?: 0
                    deletedBefore += beforeCount
                    deletedAfter += afterCount
                    if (surroundingRemoves && text.isNotEmpty()) {
                        text = if (afterCount > 0) text.drop(afterCount) else text.dropLast(beforeCount)
                    }
                    true
                }
                "sendKeyEvent" -> {
                    if (deleteKeys % 2 == 0 && acceptDeleteKey && text.isNotEmpty()) {
                        text = text.dropLast(1)
                    }
                    deleteKeys += 1
                    true
                }
                "getSelectedText" -> null
                "toString" -> "LineField"
                "hashCode" -> 1
                "equals" -> proxy === args?.get(0)
                else -> null
            }
        }
    }
}
