//! 网格位置及其在原始候选中的下标。

package app.qingjian.inputmethod.candidates.grid

internal data class CandidateCell(val index: Int, val row: Int, val column: Int, val span: Int)
