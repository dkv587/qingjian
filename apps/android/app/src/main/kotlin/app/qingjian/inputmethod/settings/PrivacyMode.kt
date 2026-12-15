//! 所有入口在同一进程。切换时先停掉原生请求，再通知输入法，保留各服务原本的配置。

package app.qingjian.inputmethod.settings

import android.content.Context
import app.qingjian.inputmethod.clipboard.sync.ClipboardSync
import app.qingjian.inputmethod.core.Native

internal object PrivacyMode {
    const val KEY = "privacy_mode"

    @Volatile
    var active = false
        private set

    fun init(context: Context) {
        active = Settings.preferences(context).getBoolean(KEY, false)
        if (active) Native.setPrivacyMode(true)
    }

    fun set(context: Context, on: Boolean) {
        if (active == on) return
        Native.setPrivacyMode(on)
        active = on
        Settings.preferences(context).edit().putBoolean(KEY, on).apply()
        ClipboardSync.apply(context)
    }
}
