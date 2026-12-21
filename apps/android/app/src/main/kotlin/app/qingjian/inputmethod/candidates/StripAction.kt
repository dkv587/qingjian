//! 候选条右端按钮的绘制与点击共用同一判断。

package app.qingjian.inputmethod.candidates

import app.qingjian.inputmethod.core.frame.Candidate

internal enum class StripAction { NONE, EXPAND, DISMISS }

internal fun List<Candidate>.stripAction(hasPreedit: Boolean, sideSuggestions: Boolean): StripAction = when {
    isEmpty() || sideSuggestions || singleOrNull()?.undo == true -> StripAction.NONE
    !hasPreedit && (first().followUp || first().contactDetail) -> StripAction.DISMISS
    else -> StripAction.EXPAND
}
