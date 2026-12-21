//! 仅保存一次滑删的原文。恢复前再读光标和两侧上下文，应用改写文本后不再插入。
package app.qingjian.inputmethod.service.input

import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

internal class DeleteUndo private constructor(
    private val source: InputConnection,
    val cursor: Int,
    private val deleted: String,
    private val left: String,
    private val right: String,
) {
    private fun matches(): Boolean {
        val snapshot = source.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = 96 }, 0) ?: return false
        val at = snapshot.selectionStart
        val text = snapshot.text ?: return false
        return snapshot.startOffset + at == cursor && at == snapshot.selectionEnd && at in 0..text.length &&
            text.subSequence(maxOf(0, at - SIDE), at).toString() == left &&
            text.subSequence(at, minOf(at + SIDE, text.length)).toString() == right
    }

    fun restore(current: InputConnection?): Boolean =
        current === source && matches() && source.commitText(deleted, 1)

    companion object {
        private const val SIDE = 24

        fun delete(input: InputConnection, before: ExtractedText, expected: String): DeleteUndo? {
            val start = before.selectionStart
            val end = before.selectionEnd
            val text = before.text?.toString()
            val undo = if (text != null && start >= 0 && end <= text.length && text.substring(start, end) == expected) {
                DeleteUndo(input, before.startOffset + start, expected,
                    text.substring(maxOf(0, start - SIDE), start), text.substring(end, minOf(text.length, end + SIDE)))
            } else null
            if (!input.commitText("", 1)) return null
            return undo?.takeIf { it.matches() }
        }
    }
}
