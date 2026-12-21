//! 按码点保留每个位置的选择。预览不改输入框，只在确认时提交整组下标。
package app.qingjian.inputmethod.candidates.grid

import app.qingjian.inputmethod.core.frame.RepairResults

internal class SentenceEdit(private val result: RepairResults) {
    var position = -1
        private set
    val size get() = result.changes.size
    private val picks = IntArray(size) { -1 }
    val active get() = position >= 0
    val selected get() = picks.getOrNull(position) ?: -1
    val changed get() = picks.any { it >= 0 }
    val choices get() = result.changes.getOrNull(position).orEmpty()
    var preview = result.first
        private set

    fun indices() = picks.copyOf()
    fun changedAt(pos: Int) = picks[pos] >= 0

    fun focus(pos: Int) {
        if (pos in result.changes.indices) position = pos
    }

    fun pick(index: Int) {
        if (index !in choices.indices) return
        picks[position] = if (index == selected) -1 else index
        preview = buildString {
            for (i in picks.indices) {
                append(character(result.changes[i].getOrNull(picks[i]) ?: result.first, i))
            }
        }
    }

    fun cancel() {
        position = -1
        picks.fill(-1)
        preview = result.first
    }

    fun character(text: String, pos: Int): String {
        val start = text.offsetByCodePoints(0, pos)
        return text.substring(start, text.offsetByCodePoints(start, 1))
    }
}
