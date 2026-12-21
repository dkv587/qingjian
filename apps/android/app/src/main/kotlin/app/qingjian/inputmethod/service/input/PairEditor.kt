package app.qingjian.inputmethod.service.input

import android.view.KeyEvent
import android.view.inputmethod.InputConnection
import app.qingjian.inputmethod.core.Engine

/** 成对符号的输入、跳过及退格。 */
internal class PairEditor(private val engine: Engine, private val host: Composer.Host) {
    /**
     * 键盘上的标点、符号上屏。成对符号（#928）由 Core 定：左半边连右半边一起上屏、光标停在中间；
     * 补过的右半边在光标后面就跳过它，不在（挪过光标）就照常上屏。`pairable` 为假（网址框、直接输入）时照常上屏。
     */
    fun commitSymbol(text: String, pairable: Boolean, english: Boolean) {
        val edit = if (pairable) engine.pairPunctuation(text, english) else null
        val connection = host.connection
        if (edit == null || connection == null) {
            host.connection?.commitText(text, 1)
            return
        }
        val parts = edit.split(':', limit = 3)
        when (parts[0]) {
            "insert" -> {
                val pair = parts[2]
                val back = parts[1].toInt().coerceIn(0, pair.length)
                val left = pair.dropLast(back)
                val right = pair.takeLast(back)
                connection.beginBatchEdit()
                connection.commitText(left, 1)
                // 光标位置 0 落在这段的开头，也就是左右两半中间
                connection.commitText(right, 0)
                connection.endBatchEdit()
                // 部分第三方输入框或 WebView 会忽略 newCursorPosition = 0，把光标留在右半边后；核对一下，停错位置就补发左方向键退回
                if (back > 0 && cursorAfterInsertedPair(connection, pair, left, right)) {
                    repeat(Character.codePointCount(right, 0, right.length)) {
                        host.sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
                    }
                }
            }
            "skip" -> {
                val closer = parts[1]
                if (connection.getTextAfterCursor(closer.length, 0)?.toString() == closer) {
                    // 换掉光标后的那个再上屏同一个字：光标落到它后面，不用算绝对位置
                    connection.beginBatchEdit()
                    connection.deleteSurroundingText(0, closer.length)
                    connection.commitText(closer, 1)
                    connection.endBatchEdit()
                } else {
                    connection.commitText(closer, 1)
                }
            }
            else -> host.connection?.commitText(text, 1)
        }
    }

    /** 核对成对符号上屏后光标是否错停在右半边之后（输入框忽略了 `commitText(..., 0)`）。 */
    private fun cursorAfterInsertedPair(
        connection: InputConnection,
        pair: String,
        left: String,
        right: String,
    ): Boolean {
        val before = connection.getTextBeforeCursor(pair.length, 0)?.toString() ?: return false
        if (before != pair) return false
        if (left != right) return true
        return connection.getTextAfterCursor(right.length, 0)?.toString() != right
    }

    /** 没在组句时的退格：刚补完一对、光标前后正是这一对就一起删，否则照常退格。 */
    fun deleteBackward() {
        val pair = engine.pairBackspace()
        val connection = host.connection
        if (pair != null && pair.length == 2 && connection != null &&
            connection.getTextBeforeCursor(1, 0)?.toString() == pair.substring(0, 1) &&
            connection.getTextAfterCursor(1, 0)?.toString() == pair.substring(1)
        ) {
            connection.deleteSurroundingText(1, 1)
        } else {
            host.sendKey(KeyEvent.KEYCODE_DEL)
        }
    }
}
