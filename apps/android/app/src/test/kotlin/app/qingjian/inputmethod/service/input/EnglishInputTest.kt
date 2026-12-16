//! 英文补全必须锚定仍在光标前的单词，应用清空后不得回写。

package app.qingjian.inputmethod.service.input

import android.view.inputmethod.InputConnection
import app.qingjian.inputmethod.core.frame.Frame
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class EnglishInputTest {
    private val input = EnglishInput()
    private var before = "你说 ok"
    private var selected = ""
    private var writes = 0
    private var batches = 0

    private val connection = Proxy.newProxyInstance(
        InputConnection::class.java.classLoader, arrayOf(InputConnection::class.java),
    ) { _, method, args ->
        when (method.name) {
            "getTextBeforeCursor" -> before.takeLast(args[0] as Int)
            "getSelectedText" -> selected
            "beginBatchEdit" -> { batches++; true }
            "endBatchEdit" -> { batches--; true }
            "deleteSurroundingText" -> {
                assertEquals(0, args[1])
                before = before.dropLast(args[0] as Int)
                writes++
                true
            }
            "commitText" -> {
                before += args[0].toString()
                writes++
                true
            }
            else -> error(method.name)
        }
    } as InputConnection

    @Test fun sendingOrMovingInvalidatesSuggestionsBeforeSelection() {
        for (changed in listOf("", "你说 o", "你说 book", "你说 OK", "你说 ok ")) {
            input.update("你说 ok", 80)
            before = changed
            assertFalse(input.matches(before))
            assertNull(input.choose(connection) { error("stale candidate") })
        }
        assertEquals(0, writes)
        assertEquals(0, batches)
    }

    @Test fun selectedTextIsNeverOverwritten() {
        input.update(before, 80)
        selected = "保留"
        assertNull(input.choose(connection) { error("selection changed") })
        assertEquals(0, writes)
        assertEquals(0, batches)
    }

    @Test fun originalSpellingDoesNotWriteAndCompletionOnlyAppendsSuffix() {
        assertEquals("ok", input.update(before, 80))
        assertEquals("", input.choose(connection) { Frame.EMPTY.copy(commit = "ok") }?.commit)
        assertEquals(0, writes)
        input.update(before, 80)
        assertEquals("", input.choose(connection) { Frame.EMPTY.copy(commit = "okay") }?.commit)
        assertEquals("你说 okay", before)
        assertEquals(1, writes)
        assertFalse(input.active)
        assertEquals(0, batches)
    }

    @Test fun alternateCaseAndTranslationOnlyReplaceCurrentWord() {
        for (replacement in listOf("OK", "Okay", "好")) {
            before = "🙂 hello ok"
            input.update(before, 80)
            input.choose(connection) { Frame.EMPTY.copy(commit = replacement) }
            assertEquals("🙂 hello " + replacement, before)
        }
    }

    @Test fun boundariesAndTruncatedContext() {
        assertEquals("Go", input.update("中文123Go", 80))
        assertEquals("iOS", input.update("iOS", 80))
        assertEquals("", input.update("iOS.", 80))
        assertEquals("", input.update("a".repeat(80), 80))
        assertFalse(input.active)
    }
}
