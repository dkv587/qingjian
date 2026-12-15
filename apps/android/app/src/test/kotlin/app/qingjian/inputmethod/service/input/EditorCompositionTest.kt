package app.qingjian.inputmethod.service.input

import android.view.inputmethod.InputConnection
import app.qingjian.inputmethod.core.frame.Frame
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorCompositionTest {
    private val editor = EditorComposition()
    private val calls = mutableListOf<String>()
    private var before = ""
    private val connection = Proxy.newProxyInstance(
        InputConnection::class.java.classLoader, arrayOf(InputConnection::class.java),
    ) { _, method, args ->
        when (method.name) {
            "getTextBeforeCursor" -> {
                calls.add("read")
                before.takeLast(args[0] as Int)
            }
            else -> {
                calls.add(listOfNotNull(method.name, args?.firstOrNull()).joinToString("/"))
                true
            }
        }
    } as InputConnection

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
