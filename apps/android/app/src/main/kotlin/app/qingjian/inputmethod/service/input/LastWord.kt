package app.qingjian.inputmethod.service.input

import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

/** 只保存刚上屏的一次九键选词。重选前同时校验输入连接、光标位置和待撤回的文字。 */
internal class LastWord private constructor(
    private val source: InputConnection,
    val end: Int,
    private val text: String,
    val keys: String,
) {
    fun matches(current: InputConnection, cursor: Int): Boolean =
        source === current && cursor == end && current.getTextBeforeCursor(text.length, 0)?.toString() == text

    fun remove(current: InputConnection): Boolean {
        if (source !== current) return false
        val snapshot = current.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = text.length + 16 }, 0)
            ?: return false
        if (snapshot.selectionStart != snapshot.selectionEnd || snapshot.startOffset + snapshot.selectionEnd != end) return false
        if (!matches(current, end)) return false
        return current.deleteSurroundingText(text.length, 0)
    }

    companion object {
        fun capture(source: InputConnection, start: Int, text: String, keys: String): LastWord? {
            if (start < 0 || keys.length !in 1..128 || text.length !in 1..128) return null
            return LastWord(source, start + text.length, text, keys)
        }
    }
}
