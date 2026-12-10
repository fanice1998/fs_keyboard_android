package com.fskeyboard.ime.session

import android.view.inputmethod.InputConnection
import org.junit.Assert.assertNull
import org.junit.Test
import java.lang.reflect.Proxy

class EditorClosedFieldTest {
    @Test
    fun aDeadConnectionDoesNotEscape() {
        val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
        ) { _, method, _ ->
            if (method.name == "toString") return@newProxyInstance "dead"
            if (method.name == "hashCode") return@newProxyInstance 1
            if (method.name == "equals") return@newProxyInstance false
            throw IllegalStateException("field closed")
        } as InputConnection
        val session = EditorSession { connection }
        assertNull(session.textBefore(8))
        session.commitText("字")
        session.finishComposing()
    }
}
