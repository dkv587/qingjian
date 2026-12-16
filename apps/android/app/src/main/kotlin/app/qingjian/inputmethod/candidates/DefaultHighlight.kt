//! 候选条和横屏分栏共用的默认高亮下标。负数让渲染器保留普通背景和文字颜色。

package app.qingjian.inputmethod.candidates

import app.qingjian.inputmethod.core.frame.Candidate

internal fun List<Candidate>.defaultHighlight(highlightFirstFollowUp: Boolean): Int {
    val first = firstOrNull() ?: return -1
    return if (first.followUp && !highlightFirstFollowUp) -1 else 0
}
