//! 展开候选的分行和笔画筛选，保留原下标供引擎选词。

package app.qingjian.inputmethod.candidates.grid

import kotlin.math.ceil

/** 单字一格，长词按实测宽度跨格。首屏给右下角的退格留位，末行也能完整滑到退格上方。 */
internal class CandidateRows(
    widths: List<Float>,
    columns: Int,
    visibleRows: Int,
    columnWidth: Float,
    codes: List<String> = emptyList(),
    prefix: String = "",
    reserveBackspace: Boolean = true,
) {
    val cells = mutableListOf<CandidateCell>()
    val scrollRows: Int

    init {
        var row = 0
        var column = 0
        for ((index, width) in widths.withIndex()) {
            if (prefix.isNotEmpty() && codes.getOrNull(index)?.startsWith(prefix) != true) continue
            val span = ceil(width / columnWidth).toInt().coerceIn(1, columns)
            if (column + span > columns) {
                row++
                column = 0
            }
            if (reserveBackspace && row == visibleRows - 1 && column + span >= columns) {
                row++
                column = 0
            }
            cells += CandidateCell(index, row, column, span)
            column += span
        }
        val extra = if (reserveBackspace && column == columns) 1 else 0
        scrollRows = (row + 1 + extra - visibleRows).coerceAtLeast(0)
    }
}
