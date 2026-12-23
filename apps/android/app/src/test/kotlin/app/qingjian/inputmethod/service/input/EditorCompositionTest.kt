package app.qingjian.inputmethod.service.input

import android.view.inputmethod.InputConnection
import app.qingjian.inputmethod.core.frame.Frame
import app.qingjian.inputmethod.keyboard.layout.Key
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorCompositionTest {
    private val editor = EditorComposition()
    private val calls = mutableListOf<String>()
    private var before = ""
    private var after: String? = ""
    private val connection = Proxy.newProxyInstance(
        InputConnection::class.java.classLoader, arrayOf(InputConnection::class.java),
    ) { _, method, args ->
        when (method.name) {
            "getTextBeforeCursor" -> {
                calls.add("read")
                before.takeLast(args[0] as Int)
            }
            "getTextAfterCursor" -> {
                calls.add("readAfter")
                after?.take(args[0] as Int)
            }
            else -> {
                calls.add(listOfNotNull(method.name, args?.firstOrNull()).joinToString("/"))
                true
            }
        }
    } as InputConnection

    @Test fun retryValidatesEditorPositionAndOriginalText() {
        before = "我想开发"
        val word = requireNotNull(LastWord.capture(connection, 2, "开发", "52432"))
        assertTrue(word.matches(connection, 4))
        assertFalse(word.matches(connection, 3))
        assertFalse(word.matches(EditorCompositionTest().connection, 4))
        before = "我想开打"
        assertFalse(word.matches(connection, 4))
        assertTrue(LastWord.capture(connection, -1, "开发", "52432") == null)
        assertTrue(LastWord.capture(connection, 2, "开发", "") == null)
    }

    @Test fun retryValidatesADeletedSuffixByCodePoint() {
        before = "请看你𠮷"
        val word = requireNotNull(LastWord.capture(connection, 2, "你𠮷", "6454"))
        assertTrue(word.beforeKey(Key.Backspace, connection, 5) { _, _, _ -> error("too early") })
        before = "请看你"
        assertTrue(word.selection(3, 3))
        assertFalse(word.matches(connection, 3))
        val retry = mutableListOf<Triple<String, String, Int>>()
        assertFalse(word.beforeKey(Key.Digit('5', "JKL"), connection, 3) { text, keys, count ->
            retry.add(Triple(text, keys, count))
        })
        assertEquals(listOf(Triple("你𠮷", "6454", 1)), retry)
    }

    @Test fun retryRejectsCursorMovesAndChangedPrefixes() {
        val word = requireNotNull(LastWord.capture(connection, 2, "你好", "64426"))
        val unexpected = { _: String, _: String, _: Int -> error("stale word") }
        assertFalse(word.selection(3, 3))
        assertFalse(word.selection(2, 4))
        assertTrue(word.beforeKey(Key.Backspace, connection, 4, unexpected))
        assertFalse(word.beforeKey(Key.Digit('4', "GHI"), connection, 4, unexpected))
        assertTrue(word.selection(3, 3))
        before = "请看他"
        assertFalse(word.beforeKey(Key.Digit('4', "GHI"), connection, 3, unexpected))
    }

    @Test fun retractionExemptsOnlyOneEmptyEditorCallback() {
        editor.expectRetraction()
        assertFalse(editor.wasCleared(connection, 2, 0, 0))
        assertTrue(editor.wasCleared(connection, 2, 0, 0))
    }

    private fun type(spelling: String, held: Int = 0, commit: String = "") {
        editor.apply(connection, Frame.EMPTY.copy(preedit = spelling, heldCodePoints = held, commit = commit), true)
    }

    @Test fun spellingAndCancellingNeverTouchExistingTextOrSelection() {
        before = "ni"
        type("n")
        type("ni")
        editor.resume()
        type("ni'hao")
        type("ni")
        type("")
        assertTrue(calls.isEmpty())
    }

    @Test fun sendClearsOnlyPendingSpellingWithoutWritingToEditor() {
        before = "你好"
        type("ma")
        before = ""
        assertTrue(editor.wasCleared(connection, 2, 0, 0))
        assertEquals(listOf("read", "readAfter"), calls)
    }

    @Test fun startingInAnEmptyFieldOrChangingSelectionKeepsSpelling() {
        type("ma")
        assertFalse(editor.wasCleared(connection, 0, 0, 0))
        assertFalse(editor.wasCleared(connection, -1, 0, 0))
        assertFalse(editor.wasCleared(connection, 2, 0, 2))
        assertFalse(editor.wasCleared(connection, 2, 1, 1))
        assertTrue(calls.isEmpty())
    }

    @Test fun movingToStartOrUnreadableContextIsNotASend() {
        type("ma")
        after = "你好"
        assertFalse(editor.wasCleared(connection, 2, 0, 0))
        after = null
        assertFalse(editor.wasCleared(connection, 2, 0, 0))
        assertFalse(editor.wasCleared(null, 2, 0, 0))
        before = "你好"
        after = ""
        assertFalse(editor.wasCleared(connection, 2, 0, 0))
    }

    @Test fun consecutiveRestartsCanConfirmClearOnTheNewConnection() {
        type("ma")
        after = null
        assertFalse(editor.wasCleared(connection, 2, 0, 0))
        editor.resume()
        after = ""
        assertTrue(editor.wasCleared(connection, 0, 0, 0))
        assertFalse(editor.wasCleared(connection, 0, 0, 0))
    }

    @Test fun retryDoesNotClearNewTypingOrFollowCursorMoves() {
        type("ma")
        assertFalse(editor.wasCleared(null, 2, 0, 0))
        type("man")
        assertFalse(editor.wasCleared(connection, 0, 0, 0))
        assertFalse(editor.wasCleared(null, 2, 0, 0))
        after = "你好"
        assertFalse(editor.wasCleared(connection, 0, 0, 0))
        after = ""
        assertFalse(editor.wasCleared(connection, 0, 0, 0))
    }

    @Test fun confirmAfterRestartDoesNotRemoveMatchingOriginalText() {
        before = "ni"
        type("ni")
        editor.resume()
        type("", commit = "你")
        assertEquals(listOf("beginBatchEdit", "commitText/你", "endBatchEdit"), calls)
    }

    @Test fun onlyHeldWordsAreVisibleUntilFinalCommit() {
        type("ni'hao")
        type("你hao", held = 1)
        type("你hao'ma", held = 1)
        type("", commit = "你好吗")
        assertEquals(
            listOf("beginBatchEdit", "setComposingText/你", "endBatchEdit",
                "beginBatchEdit", "commitText/你好吗", "endBatchEdit"), calls,
        )
    }

    @Test fun undoRemovesOnlyTheHeldPrefixAndKeepsWholeCodePoints() {
        type("𠮷ta", held = 1)
        type("ji'ta")
        assertFalse(editor.wasCleared(connection, 2, 0, 0))
        assertEquals(
            listOf("beginBatchEdit", "setComposingText/𠮷", "endBatchEdit",
                "beginBatchEdit", "setComposingText/", "finishComposingText", "endBatchEdit"), calls,
        )
    }

    @Test fun partialCommitLeavesRemainingSpellingOffTheEditor() {
        type("hao", commit = "你")
        type("")
        assertEquals(listOf("beginBatchEdit", "commitText/你", "endBatchEdit"), calls)
    }

    @Test fun inlineCompositionStillReplacesTheOldVersionAfterRestart() {
        editor.apply(connection, Frame.EMPTY.copy(preedit = "cat"), false)
        before = "a cat"
        editor.resume()
        editor.apply(connection, Frame.EMPTY.copy(preedit = "cats"), false)
        assertEquals(
            listOf("beginBatchEdit", "setComposingText/cat", "endBatchEdit",
                "beginBatchEdit", "read", "deleteSurroundingText/3", "setComposingText/cats", "endBatchEdit"), calls,
        )
    }
}
