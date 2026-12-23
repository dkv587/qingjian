//! 预览时可能被系统结束进程。下次启动只清理确认属于本应用、尚未替换数据的暂存目录。

package app.qingjian.inputmethod.settings.backup

import java.io.File
import java.nio.file.Files

internal object RestoreCache {
    private val directory = Regex("restore-[0-9]+")
    private val active = mutableSetOf<File>()

    @Synchronized
    fun create(cache: File): File =
        Files.createTempDirectory(cache.toPath(), "restore-").toFile().also { active.add(it) }

    fun release(dir: File, committed: Boolean) {
        try {
            if (committed || !File(dir, "previous").exists()) dir.deleteRecursively()
            else discardPreview(dir)
        } finally {
            synchronized(this) { active.remove(dir) }
        }
    }

    fun cleanInterrupted(cache: File) {
        val old = synchronized(this) {
            cache.listFiles().orEmpty().filter { directory.matches(it.name) && it !in active }
        }
        old.forEach { dir ->
            if (!Files.isSymbolicLink(dir.toPath()) && File(dir, "incoming.zip").isFile) discardPreview(dir)
        }
    }

    private fun discardPreview(dir: File) {
        // 即使确认阶段中断，也不递归删除 previous 中可能仅存的旧文件。
        for (file in dir.listFiles().orEmpty()) {
            if (file.isFile && (file.name == "incoming.zip" || BackupPart.of(file.name) != null)) file.delete()
        }
        File(dir, "previous").takeIf { it.isDirectory }?.delete() // 仅空目录能删掉
        dir.delete()
    }
}
