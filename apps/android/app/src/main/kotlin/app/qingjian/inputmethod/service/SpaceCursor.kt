package app.qingjian.inputmethod.service

import android.os.Build
import android.view.KeyEvent
import android.view.inputmethod.InputConnection
import app.qingjian.inputmethod.panel.editor.FloatingEditor
import java.text.BreakIterator
import kotlin.math.abs

/** 空格横滑只改输入框内的选区。边界上未被消费的方向键会把焦点移到相邻控件。 */
internal object SpaceCursor {
    private const val WINDOW = 128

    fun move(editor: FloatingEditor?, input: InputConnection?, start: Int, end: Int, steps: Int) {
        if (steps == 0) return
        // 浮动编辑条内部消化方向键，不经过应用的焦点导航。
        if (editor != null) {
            val code = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
            repeat(abs(steps)) { editor.onKey(code) }
            return
        }
        if (input == null) return
        // 快速滑动时选区回调可能还没到，优先取同一次快照里的文字和位置。
        if (Build.VERSION.SDK_INT >= 31) {
            val around = input.getSurroundingText(WINDOW, WINDOW, 0)
            if (around != null && around.offset >= 0) {
                moveInWindow(input, around.text, around.offset, around.selectionStart, around.selectionEnd, steps)
                return
            }
        }
        // 老系统或输入框不提供快照位置时，只取滑动方向的文字。读不到或拒绝定位时停在原处。
        slide(input, start, end, steps) { _, left ->
            if (left) input.getTextBeforeCursor(WINDOW, 0) else input.getTextAfterCursor(WINDOW, 0)
        }
    }

    internal fun moveInWindow(input: InputConnection, text: CharSequence, offset: Int, start: Int, end: Int, steps: Int) {
        if (start !in 0..text.length || end !in 0..text.length || offset !in 0..Int.MAX_VALUE - text.length) return
        slide(input, offset + start, offset + end, steps) { edge, left ->
            val at = edge - offset
            if (left) text.subSequence(0, at) else text.subSequence(at, text.length)
        }
    }

    private inline fun slide(
        input: InputConnection, start: Int, end: Int, steps: Int,
        read: (edge: Int, left: Boolean) -> CharSequence?,
    ) {
        if (start < 0 || end < 0 || steps == 0) return
        val left = steps < 0
        val edge = if (left) minOf(start, end) else maxOf(start, end)
        // 第一格先收起选区，剩余步数按可见字符计算，只提交一次绝对位置。
        val count = abs(steps) - if (start == end) 0 else 1
        var position = edge
        if (count > 0) {
            val side = read(edge, left) ?: return
            if (left && side.length > edge) return
            position += distance(side, left, count)
        }
        if (position >= 0 && (position != start || position != end)) input.setSelection(position, position)
    }

    private fun distance(side: CharSequence, left: Boolean, count: Int): Int {
        if (side.isEmpty()) return 0
        val iterator = BreakIterator.getCharacterInstance()
        iterator.setText(side.toString())
        val origin = if (left) iterator.last() else iterator.first()
        var at = origin
        for (i in 0 until count) {
            val next = if (left) iterator.previous() else iterator.next()
            if (next == BreakIterator.DONE) break
            at = next
        }
        return at - origin
    }
}
