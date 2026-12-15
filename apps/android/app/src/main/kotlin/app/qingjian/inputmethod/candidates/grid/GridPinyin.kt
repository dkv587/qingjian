//! 展开面板在末音定下后保留原来的选项，普通键盘此时已经回到标点列。

package app.qingjian.inputmethod.candidates.grid

data class GridPinyin(val choices: List<String> = emptyList(), val pinned: Boolean = false)
