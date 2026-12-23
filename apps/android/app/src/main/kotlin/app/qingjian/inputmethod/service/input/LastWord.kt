package app.qingjian.inputmethod.service.input

import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import app.qingjian.inputmethod.keyboard.layout.Key

/** 只保存刚上屏的一次九键选词。重选前同时校验输入连接、光标位置和待撤回的文字。 */
internal class LastWord private constructor(
    private val source: InputConnection,
    val end: Int,
    private val text: String,
    val keys: String,
) {
    private var remaining = text.length
    private var pendingDelete = false

    fun selection(start: Int, finish: Int): Boolean {
        if (start != finish) return false
        val expected = end - text.length + remaining
        if (finish == expected) return true
        if (!pendingDelete || remaining == 0) return false
        val next = text.offsetByCodePoints(remaining, -1)
        if (finish != end - text.length + next) return false
        remaining = next
        pendingDelete = false
        return true
    }

    /** 只有键盘发起的退格、光标回报和剩余前缀都吻合，才允许下一个同码候选修正学习。 */
    fun beforeKey(
        key: Key, current: InputConnection?, cursor: Int,
        onRetry: (String, String, Int) -> Unit,
    ): Boolean {
        if (current !== source || pendingDelete || cursor != end - text.length + remaining) return false
        if (key == Key.Backspace && remaining > 0) {
            pendingDelete = true
            return true
        }
        if (key is Key.Digit && key.digit in '2'..'9' && remaining < text.length &&
            (remaining == 0 || current.getTextBeforeCursor(remaining, 0)?.toString() == text.take(remaining))
        ) onRetry(text, keys, text.codePointCount(remaining, text.length))
        return false
    }

    fun retry(onRetry: (String, String, Int) -> Unit) = onRetry(text, keys, text.codePointCount(0, text.length))

    fun matches(current: InputConnection, cursor: Int): Boolean =
        remaining == text.length && !pendingDelete && source === current && cursor == end &&
            current.getTextBeforeCursor(text.length, 0)?.toString() == text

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
