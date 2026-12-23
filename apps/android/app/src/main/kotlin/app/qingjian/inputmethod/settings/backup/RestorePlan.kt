//! 只展示备份里实际存在的类别，未选中的类别和旧备份缺失的类别保留本机版本。

package app.qingjian.inputmethod.settings.backup

import java.io.File

internal class RestorePlan(
    val keyboard: Map<String, Any>,
    val voice: Map<String, Any>,
    private val files: Map<String, Long>,
) {
    val parts = BackupPart.entries.filter { part ->
        when (part) {
            BackupPart.KEYBOARD -> keyboard.isNotEmpty()
            BackupPart.VOICE -> voice.isNotEmpty()
            else -> files.keys.any { BackupPart.of(it) == part }
        }
    }

    fun bytes(part: BackupPart) = files.filterKeys { BackupPart.of(it) == part }.values.sum()

    fun restore(user: File, stage: File, chosen: Set<BackupPart>, journal: RestoreJournal) {
        require(chosen.isNotEmpty() && parts.containsAll(chosen))
        // 等待确认时系统可能回收缓存，只允许替换仍然完整的分组。
        val expected = files.filterKeys { BackupPart.of(it) in chosen }
        val staged = BackupArchive.personal(stage, chosen)
        check(staged.associate { it.name to it.length() } == expected)
        journal.replace(user, staged, chosen, this)
    }
}
