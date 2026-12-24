package app.qingjian.inputmethod.service

import android.view.inputmethod.InputConnection
import app.qingjian.inputmethod.panel.editor.FloatingEditor
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpaceCursorTest {
    private var before: String? = ""
    private var after: String? = ""
    private var accepted = true
    private val moves = mutableListOf<Int>()
    private val connection = Proxy.newProxyInstance(
        InputConnection::class.java.classLoader, arrayOf(InputConnection::class.java),
    ) { _, method, args ->
        when (method.name) {
            "getTextBeforeCursor" -> before
            "getTextAfterCursor" -> after
            "setSelection" -> {
                assertEquals(args[0], args[1])
                moves.add(args[0] as Int)
                accepted
            }
            else -> error("Unexpected call: ${method.name}")
        }
    } as InputConnection

    private fun swipe(cursor: Int, steps: Int) = SpaceCursor.move(null, connection, cursor, cursor, steps)

    @Test fun overshootStopsAtEitherEdgeAndCanReverseImmediately() {
        before = "验证输入"
        swipe(4, 8)
        swipe(4, -12)
        before = ""
        after = "验证输入"
        swipe(0, -5)
        swipe(0, 2)
        assertEquals(listOf(0, 2), moves)
    }

    @Test fun emptyOrUnavailableEditorNeverReceivesNavigationKeys() {
        swipe(0, 4)
        swipe(0, -4)
        before = null
        after = null
        swipe(2, -1)
        swipe(2, 1)
        before = "旧位置"
        swipe(1, -1)
        swipe(-1, 2)
        assertTrue(moves.isEmpty())
    }

    @Test fun rejectedSelectionNeverFallsBackToKeyEvents() {
        accepted = false
        after = "几个字"
        swipe(6, 12)
        assertEquals(listOf(9), moves)
    }

    @Test fun androidWindowUsesAbsoluteOffsetAndCharacterBoundaries() {
        val text = "甲🙂e\u0301乙"
        SpaceCursor.moveInWindow(connection, text, 17, 1, 1, 1)
        SpaceCursor.moveInWindow(connection, text, 17, 5, 5, -2)
        SpaceCursor.moveInWindow(connection, text, 17, 0, 0, -6)
        SpaceCursor.moveInWindow(connection, text, 17, 6, 6, 3)
        SpaceCursor.moveInWindow(connection, text, 17, -1, 0, 2)
        SpaceCursor.moveInWindow(connection, text, 17, 2, 7, 2)
        assertEquals(listOf(20, 18), moves)
    }

    @Test fun firstStepCollapsesEitherSelectionDirection() {
        SpaceCursor.moveInWindow(connection, "甲乙丙丁", 8, 3, 1, -1)
        SpaceCursor.moveInWindow(connection, "甲乙丙丁", 8, 1, 3, 2)
        SpaceCursor.move(null, connection, 3, 1, 1)
        assertEquals(listOf(9, 12, 3), moves)
    }

    @Test fun localEditorsKeepTheirOwnCursor() {
        val keys = mutableListOf<Int>()
        val local = object : FloatingEditor {
            override val connection get() = this@SpaceCursorTest.connection
            override fun onKey(keyCode: Int) { keys.add(keyCode) }
        }
        SpaceCursor.move(local, connection, 0, 0, -2)
        SpaceCursor.move(local, connection, 0, 0, 1)
        assertEquals(listOf(21, 21, 22), keys)
        assertTrue(moves.isEmpty())
    }
}
