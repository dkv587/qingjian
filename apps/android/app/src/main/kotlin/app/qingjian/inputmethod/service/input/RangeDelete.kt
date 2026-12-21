package app.qingjian.inputmethod.service.input

import android.icu.text.BreakIterator
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

/** 拖动只改变选区。松手前核对连接、范围、原文，防止输入框异步变化导致误删。 */
internal class RangeDelete {
    private var source: InputConnection? = null
    private var text = ""
    private var end = 0
    private var count = 0
    private var boundaries = intArrayOf(0)

    fun begin(connection: InputConnection?, cursor: Int) {
        if (connection == null || cursor <= 0) return
        val before = connection.getTextBeforeCursor(512, 0)?.toString() ?: return
        if (before.isEmpty() || before.length > cursor) return
        val iterator = BreakIterator.getCharacterInstance()
        iterator.setText(before)
        val sizes = mutableListOf(0)
        iterator.last()
        while (sizes.size <= 64) {
            val pos = iterator.previous()
            if (pos == BreakIterator.DONE || pos == 0 && cursor > before.length) break
            sizes.add(before.length - pos)
        }
        source = connection
        text = before
        end = cursor
        boundaries = sizes.toIntArray()
    }

    fun preview(current: InputConnection?, steps: Int) {
        val input = source ?: return
        val next = boundaries[steps.coerceIn(boundaries.indices)]
        if (current === input && next != count && input.setSelection(end - next, end)) count = next
    }

    fun finish(current: InputConnection?, delete: Boolean): DeleteUndo? {
        val input = source
        val size = count
        val expected = text.takeLast(size)
        source = null
        text = ""
        count = 0
        if (input == null || current !== input || size == 0) return null
        val snapshot = input.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = size + 96 }, 0)
        if (snapshot != null && (snapshot.startOffset + snapshot.selectionStart != end - size ||
                snapshot.startOffset + snapshot.selectionEnd != end)) return null
        if (input.getSelectedText(0)?.toString() != expected) return null
        if (delete && snapshot != null) return DeleteUndo.delete(input, snapshot, expected)
        input.setSelection(end, end)
        return null
    }
}
