//! 用文件长度估算应用占用。清理只接受扫描时列出的普通文件，执行前重新核对。

package app.qingjian.inputmethod.settings.storage

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.time.Instant
import java.time.ZoneOffset
import java.util.zip.ZipFile

internal class StorageUsage private constructor(private val root: Path, private val now: Long) {
    private val today = Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC).toLocalDate()
    private val sizes = mutableMapOf<StorageGroup, Long>()
    private val candidates = mutableMapOf<StorageGroup, MutableMap<Path, BasicFileAttributes>>()

    var incomplete = false
        private set

    val total get() = sizes.values.sum()

    operator fun get(group: StorageGroup) = sizes[group] ?: 0L

    fun reclaimable(group: StorageGroup) = candidates[group]?.values?.sumOf { it.size() } ?: 0L

    private fun add(group: StorageGroup, size: Long) {
        sizes[group] = get(group) + size
    }

    private fun packageSize(apk: File) {
        val length = apk.length()
        var voice = 0L
        var data = 0L
        try {
            ZipFile(apk).use { zip ->
                for (entry in zip.entries()) {
                    val name = entry.name
                    when {
                        name.startsWith("assets/voice/") || name.endsWith("/libsherpa-onnx-jni.so") ->
                            voice += entry.compressedSize
                        name.startsWith("assets/data/") -> data += entry.compressedSize
                    }
                }
            }
        } catch (_: IOException) {
            incomplete = true
        }
        // APK 内按压缩后大小拆分，files/data 是另占空间的词库展开副本。
        add(StorageGroup.APP, length - voice - data)
        add(StorageGroup.VOICE, voice)
        add(StorageGroup.BUNDLED, data)
    }

    private fun record(path: Path, attrs: BasicFileAttributes) {
        val name = root.relativize(path).toString()
        val group = when {
            name.startsWith("no_backup/speech/") -> StorageGroup.VOICE
            name.startsWith("files/data/") -> StorageGroup.BUNDLED
            name.startsWith("cache/updates/") -> StorageGroup.UPDATES
            name.startsWith("files/logs/") -> StorageGroup.LOGS
            TEMP_COPY.matches(name) || TEMP_DOWNLOAD.matches(name) -> StorageGroup.TEMPORARY
            name.startsWith("files/user/downloads/") || name.startsWith("files/user/dicts/") -> StorageGroup.DICTIONARIES
            name.startsWith("files/user/clipboard") -> StorageGroup.CLIPBOARD
            name.startsWith("files/user/") -> StorageGroup.PERSONAL
            else -> StorageGroup.OTHER
        }
        add(group, attrs.size())
        val modified = attrs.lastModifiedTime().toMillis()
        if (attrs.size() <= 0 || modified <= 0 || modified >= now - DAY) return
        val eligible = when (group) {
            StorageGroup.TEMPORARY -> true
            // Rust 按 UTC 日期滚动。即使系统时钟有调整，也保留当天的日志。
            StorageGroup.LOGS -> OLD_LOG.matches(name) && path.fileName.toString() < "ime.$today.log"
            else -> false
        }
        if (eligible) candidates.getOrPut(group) { mutableMapOf() }[path] = attrs
    }

    private fun scanFiles() {
        // walkFileTree 默认不跟随软链接。扫描时输入法可能正在替换文件。
        Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (attrs.isRegularFile) record(file, attrs)
                return FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                if (exc !is java.nio.file.NoSuchFileException) incomplete = true
                return FileVisitResult.CONTINUE
            }
        })
    }

    fun clear(group: StorageGroup): Long {
        var removed = 0L
        for ((path, old) in candidates[group].orEmpty()) {
            try {
                if (path.toRealPath() != path) continue
                val current = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                if (current.isRegularFile && current.fileKey() == old.fileKey() &&
                    current.lastModifiedTime() == old.lastModifiedTime() && current.size() == old.size() &&
                    Files.deleteIfExists(path)
                ) removed += old.size()
            } catch (_: IOException) {
                // 文件可能在确认时被其他操作删除，结果按实际成功的字节数显示。
            }
        }
        return removed
    }

    companion object {
        private const val DAY = 86_400_000L
        private val OLD_LOG = Regex("""files/logs/ime\.\d{4}-\d{2}-\d{2}\.log""")
        private val TEMP_COPY = Regex("""cache/(import/[^/]+|log-share/qingjian-logs-\d{4}-\d{2}-\d{2}\.zip)""")
        private val TEMP_DOWNLOAD = Regex("""files/user/downloads/(dicts|glossaries)/(\.download-[0-9a-f]{16}/archive\.download|[^/]+\.qj\.part)""")

        fun scan(dataDir: File, packages: List<File>, now: Long = System.currentTimeMillis()): StorageUsage =
            StorageUsage(dataDir.toPath().toRealPath(), now).apply {
                packages.distinct().forEach(::packageSize)
                scanFiles()
            }
    }
}
