//! 英文直接上屏。只保留候选所对应的光标前单词，绝不用它恢复输入框。

package app.qingjian.inputmethod.service.input

import android.view.inputmethod.InputConnection
import app.qingjian.inputmethod.core.frame.Frame

internal class EnglishInput {
    private var word = ""

    val active get() = word.isNotEmpty()

    fun reset() {
        word = ""
    }

    /** 只补全用户正在敲的词。读不全的长词不给候选，避免只替换后半段。 */
    fun update(before: String, limit: Int): String {
        val letters = letters(before)
        word = if (letters.length < limit) letters else ""
        return word
    }

    /** 发送、移动光标或外部编辑后，旧候选不得再删除或写回应用里的文字。 */
    fun matches(before: String): Boolean = active && letters(before) == word

    private fun letters(before: String) = before.takeLastWhile { it in 'a'..'z' || it in 'A'..'Z' }

    fun choose(connection: InputConnection, select: (String) -> Frame): Frame? {
        connection.beginBatchEdit()
        try {
            val before = connection.getTextBeforeCursor(word.length + 7, 0)?.toString() ?: return null
            if (!matches(before) || !connection.getSelectedText(0).isNullOrEmpty()) return null
            val typed = word
            reset()
            val frame = select(before.dropLast(typed.length))
            val replacement = frame.commit
            if (replacement.isNotEmpty() && replacement != typed) {
                if (replacement.startsWith(typed)) {
                    connection.commitText(replacement.substring(typed.length), 1)
                } else if (connection.deleteSurroundingText(typed.length, 0)) {
                    connection.commitText(replacement, 1)
                }
            }
            return frame.copy(commit = "")
        } finally {
            connection.endBatchEdit()
        }
    }
}
