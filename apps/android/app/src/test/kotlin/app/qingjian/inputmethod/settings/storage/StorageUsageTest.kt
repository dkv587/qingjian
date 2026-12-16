//! 用临时目录模拟安装包、应用私有目录与更新中间文件，不依赖真实设备数据。

package app.qingjian.inputmethod.settings.storage

import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StorageUsageTest {
    @get:Rule val folder = TemporaryFolder()
    private val root by lazy { folder.newFolder("data") }
    private val now = Instant.parse("2026-12-15T20:00:00Z").toEpochMilli()
    private val day = 86_400_000L

    private fun file(name: String, size: Int = 10, age: Long = 2 * day) = File(root, name).apply {
        parentFile!!.mkdirs()
        writeBytes(ByteArray(size))
        check(setLastModified(now - age))
    }

    private fun scan() = StorageUsage.scan(root, emptyList(), now)

    @Test fun installedVoicePacksAreNeverClearedAsTemporaryFiles() {
        val model = file("no_backup/speech/fixed/encoder.int8.onnx", 1234)
        val usage = scan()
        assertEquals(1234L, usage[StorageGroup.VOICE])
        assertEquals(0L, usage.clear(StorageGroup.TEMPORARY))
        assertTrue(model.isFile)
    }

    @Test fun packagedModelAndDictionariesAreNotCountedTwice() {
        val apk = folder.newFile("app.apk")
        val files = listOf("assets/voice/encoder", "lib/arm64-v8a/libsherpa-onnx-jni.so", "assets/data/dict.qj", "classes.dex")
        ZipOutputStream(apk.outputStream()).use { zip ->
            files.forEach { name ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(ByteArray(800))
                zip.closeEntry()
            }
        }
        file("files/data/dict.qj", 800)
        val usage = StorageUsage.scan(root, listOf(apk, apk), now)
        assertEquals(apk.length() + 800, usage.total)
        ZipFile(apk).use { zip ->
            assertEquals(files.take(2).sumOf { zip.getEntry(it).compressedSize }, usage[StorageGroup.VOICE])
            assertEquals(800 + zip.getEntry(files[2]).compressedSize, usage[StorageGroup.BUNDLED])
        }
    }

    @Test fun clearingFilesKeepsImportsClipboardSettingsAndPendingInstall() {
        val keep = listOf(
            "files/user/dicts/custom.qj", "files/user/downloads/glossaries/en.qj",
            "files/user/clipboard.jsonl", "files/user/clipboard-images/entry.png",
            "files/user/user.tsv", "files/user/usage-hourly.tsv", "files/user/phrases.json",
            "shared_prefs/settings.xml", "cache/updates/青简输入法.apk", "cache/updates/update.part",
            "cache/oat_primary/arm64/base.art", "cache/other.tmp", "files/logs/unknown.log",
            "files/logs/ime.2026-12-15.log", "cache/log-share/manual.zip",
        ).map { file(it) }
        val cache = listOf(
            "cache/import/archive.txt", "cache/log-share/qingjian-logs-2026-12-01.zip",
            "files/user/downloads/dicts/.download-deadbeef00112233/archive.download",
            "files/user/downloads/glossaries/de.qj.part",
        ).map { file(it) }
        val oldLog = file("files/logs/ime.2026-12-01.log")
        val usage = scan()
        assertEquals(20L, usage[StorageGroup.DICTIONARIES])
        assertEquals(20L, usage[StorageGroup.CLIPBOARD])
        assertEquals(30L, usage[StorageGroup.PERSONAL])
        assertEquals(20L, usage[StorageGroup.UPDATES])
        assertEquals(40L, usage.reclaimable(StorageGroup.TEMPORARY))
        assertEquals(40L, usage.clear(StorageGroup.TEMPORARY))
        assertTrue(cache.none { it.exists() })
        assertTrue(oldLog.exists())
        assertEquals(10L, usage.clear(StorageGroup.LOGS))
        assertFalse(oldLog.exists())
        StorageGroup.entries.forEach { assertEquals(0L, usage.clear(it)) }
        assertTrue(keep.all { it.exists() })
        assertEquals(usage.total - 50, scan().total)
    }

    @Test fun ignoresNewFilesAndReplacementsDuringConfirmation() {
        val recent = file("cache/import/live", age = day)
        val active = file("files/logs/ime.2026-12-14.log", age = 1)
        val changed = file("cache/import/demo")
        val replaced = file("cache/import/other")
        val usage = scan()
        changed.appendText("new content")
        val newFile = file("cache/import/new")
        val other = file("files/user/personal")
        assertTrue(replaced.delete())
        Files.createSymbolicLink(replaced.toPath(), other.toPath())
        assertEquals(20L, usage.reclaimable(StorageGroup.TEMPORARY))
        assertEquals(0L, usage.clear(StorageGroup.TEMPORARY))
        assertEquals(0L, usage.clear(StorageGroup.LOGS))
        assertTrue(listOf(recent, active, changed, replaced, newFile, other).all { it.exists() })
    }

    @Test fun neverFollowsSymbolicLinks() {
        val outside = file("files/user/words")
        val cache = file("cache/import/plain")
        Files.createSymbolicLink(File(root, "cache/import/linked").toPath(), outside.toPath())
        Files.createSymbolicLink(File(root, "cache/log-share").toPath(), root.toPath())
        val usage = scan()
        assertEquals(20L, usage.total)
        assertEquals(10L, usage.clear(StorageGroup.TEMPORARY))
        assertTrue(outside.exists())
        assertFalse(cache.exists())
    }
}
