//! 确认恢复后，在不可被系统清缓存的私有目录暂存原件。只有主线程可以替换或回滚。

package app.qingjian.inputmethod.settings.backup

import android.content.Context
import app.qingjian.inputmethod.settings.Settings
import app.qingjian.inputmethod.voice.VoiceConfig
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import java.util.zip.CheckedOutputStream

internal class RestoreJournal(
    private val dir: File,
    private val read: (BackupPart) -> Map<String, *>,
    private val write: (BackupPart, Map<String, *>) -> Unit,
) {
    private val marker = File(dir, "pending")
    val pending get() = marker.exists()

    fun replace(user: File, staged: List<File>, chosen: Set<BackupPart>, plan: RestorePlan) {
        check(!pending)
        clean()
        check(dir.mkdir())
        val originals = BackupArchive.personal(user, chosen)
        val added = staged.map { it.name } - originals.map { it.name }.toSet()
        val draft = File(dir, "draft")
        try {
            draft.outputStream().use { file ->
                val checksum = CRC32()
                val out = DataOutputStream(CheckedOutputStream(file.buffered(), checksum))
                out.writeUTF(VERSION)
                out.writeInt(added.size)
                added.forEach(out::writeUTF)
                for ((part, fields) in preferences) {
                    out.writeBoolean(part in chosen)
                    if (part in chosen) fields.write(out, read(part))
                }
                out.writeLong(checksum.value)
                out.flush()
                file.fd.sync()
            }
            // 原设置也必须能完整回读。所有原件仍在原位，预检失败可安全放弃。
            decode(draft)
            check(draft.renameTo(marker))
            for (file in originals) check(file.renameTo(File(dir, file.name)))
            for (file in staged) check(file.renameTo(File(user, file.name)))
            if (BackupPart.KEYBOARD in chosen) write(BackupPart.KEYBOARD, plan.keyboard)
            if (BackupPart.VOICE in chosen) write(BackupPart.VOICE, plan.voice)
            // 提交点。此后即使在清理原件时退出，也不能撤销已经确认的恢复。
            check(marker.delete())
        } catch (failure: Exception) {
            recover(user)
            throw failure
        }
        clean()
    }

    /** 每个原件原子移回，重复执行时已移回的文件不再出现。只删原先不存在的新增文件。 */
    fun recover(user: File) {
        if (pending) {
            val (added, old) = decode(marker)
            val originals = requireNotNull(dir.listFiles()).filter { it != marker }
            check(originals.all {
                BackupPart.of(it.name) != null && it.name !in added && it.isFile && !Files.isSymbolicLink(it.toPath())
            })
            for (name in added) {
                val file = File(user, name)
                if (file.exists()) check(file.isFile && file.delete())
            }
            for (file in originals) check(file.renameTo(File(user, file.name)))
            old.forEach { (part, values) -> write(part, values) }
            check(marker.delete())
        }
        clean()
    }

    private fun decode(file: File): Pair<Set<String>, Map<BackupPart, Map<String, Any>>> =
        CheckedInputStream(file.inputStream().buffered(), CRC32()).use { checked ->
            val input = DataInputStream(checked)
            require(input.readUTF() == VERSION)
            val added = buildSet {
                repeat(input.readInt().also { require(it in 0..64) }) {
                    val name = input.readUTF()
                    require(BackupPart.of(name) != null && add(name))
                }
            }
            val old = buildMap {
                for ((part, fields) in preferences) {
                    if (input.readBoolean()) put(part, fields.read(input))
                }
            }
            require(checked.checksum.value == input.readLong() && input.read() == -1)
            added to old
        }

    private fun clean() {
        if (pending || !dir.isDirectory) return
        for (file in dir.listFiles().orEmpty()) {
            if (file.isFile && (file.name == "draft" || BackupPart.of(file.name) != null)) file.delete()
        }
        dir.delete()
    }

    companion object {
        private const val VERSION = "qingjian-rollback-1"
        private val preferences by lazy {
            mapOf(BackupPart.KEYBOARD to BackupSettings.keyboard, BackupPart.VOICE to BackupSettings.voice)
        }

        private fun directory(context: Context) = File(context.noBackupFilesDir, "personal-restore")

        fun pending(context: Context) = File(directory(context), "pending").exists()

        fun recoverOnStartup(context: Context, user: () -> File) {
            if (directory(context).exists()) forApp(context).recover(user())
        }

        fun forApp(context: Context): RestoreJournal {
            fun prefs(part: BackupPart) =
                if (part == BackupPart.KEYBOARD) Settings.preferences(context) else VoiceConfig.prefs(context)
            return RestoreJournal(
                directory(context),
                { prefs(it).all },
                { part, values -> preferences.getValue(part).apply(prefs(part), values) },
            )
        }
    }
}
