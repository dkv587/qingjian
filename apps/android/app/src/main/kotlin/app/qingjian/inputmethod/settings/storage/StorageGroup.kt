//! 每个文件只归一类，只有临时文件和历史日志能进入清理清单。

package app.qingjian.inputmethod.settings.storage

internal enum class StorageGroup {
    APP, BUNDLED, VOICE, DICTIONARIES, CLIPBOARD, PERSONAL, UPDATES, TEMPORARY, LOGS, OTHER,
}
