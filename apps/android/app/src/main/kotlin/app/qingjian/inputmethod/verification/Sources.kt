//! 已关闭历史的用户升级后不新增剪贴板读取。手动选择智能提示后单独记住开关。

package app.qingjian.inputmethod.verification

import android.content.Context
import app.qingjian.inputmethod.settings.Settings

object Sources {
    const val CLIPBOARD = "verification_clipboard"
    const val SMART = "smart_clipboard"

    fun clipboard(context: Context): Boolean = Settings.preferences(context).getBoolean(CLIPBOARD, false)

    fun smart(context: Context): Boolean = Settings.preferences(context).run {
        getBoolean(SMART, getBoolean(Settings.KEY_RECORD_CLIPBOARD, true))
    }
}
