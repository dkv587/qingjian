//! 键盘操作回执使用当前系统语言。
package app.qingjian.inputmethod.service

import android.content.Context
import app.qingjian.inputmethod.R

internal fun Context.candidateNotice(notice: String): String = when (notice) {
    "habit.blocked" -> getString(R.string.habit_blocked_notice)
    "habit.failed" -> getString(R.string.habit_failed)
    else -> notice
}
