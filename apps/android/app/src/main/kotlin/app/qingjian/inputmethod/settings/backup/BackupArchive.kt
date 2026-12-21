package app.qingjian.inputmethod.settings.backup

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** 只接受青简个人备份。旧版「导出数据」缺设置和清单，不能用于覆盖恢复。 */
internal object BackupArchive {
    private const val INDEX = "qingjian-v1.dat"
    private const val MB = 1024L * 1024L
    private val files = setOf(
        "user.tsv", "user-days.tsv", "user-words.tsv", "user-code-words.tsv", "user-choices.tsv",
        "user-ngram.tsv", "user-demoted.tsv", "user-english.tsv", "user-english-days.tsv",
        "user-typos.tsv", "user-typos-days.tsv", "user-vocab.tsv", "vocab-log.tsv",
        "panel-usage.tsv", "usage.tsv", "usage-hourly.tsv", "phrases.json", "candidate-priorities.json",
    )
    private val glossary = Regex("user-glossary-[a-zA-Z0-9-]{1,16}\\.tsv")
    private fun allowed(name: String) = name in files || glossary.matches(name)

    private fun personal(dir: File) = requireNotNull(dir.listFiles()).filter { allowed(it.name) && it.isFile }

    private fun copy(input: InputStream, output: OutputStream, limit: Long): Long {
        val buffer = ByteArray(16384)
        var size = 0L
        val crc = CRC32()
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            size += n
            require(size <= limit)
            output.write(buffer, 0, n)
            crc.update(buffer, 0, n)
        }
        return crc.value
    }

    fun write(output: OutputStream, user: File, settings: Map<String, *>) {
        ZipOutputStream(output.buffered()).use { zip ->
            val data = personal(user)
            require(data.size <= 64)
            var remaining = 128 * MB
            val entries = data.map { file ->
                val entry = ZipEntry(file.name)
                zip.putNextEntry(entry)
                file.inputStream().use { copy(it, zip, minOf(32 * MB, remaining)) }
                zip.closeEntry()
                remaining -= entry.size
                entry
            }
            zip.putNextEntry(ZipEntry(INDEX))
            DataOutputStream(zip).apply {
                writeUTF("qingjian-personal-1")
                writeInt(entries.size)
                for (entry in entries) {
                    writeUTF(entry.name)
                    writeLong(entry.crc)
                }
                BackupSettings.write(this, settings)
            }
            zip.closeEntry()
        }
    }

    /** 在独立临时目录校验完整目录、清单和每项 CRC，绝不直接解压到 user。 */
    fun read(input: InputStream, stage: File): Map<String, Any> {
        val archive = File(stage, "incoming.zip")
        archive.outputStream().use { copy(input, it, 130 * MB) }
        return ZipFile(archive).use { zip ->
            require(zip.size() in 1..65)
            val index = requireNotNull(zip.getEntry(INDEX))
            require(index.size in 1..MB)
            val bytes = java.io.ByteArrayOutputStream()
            require(zip.getInputStream(index).use { copy(it, bytes, MB) } == index.crc)
            val manifest = DataInputStream(bytes.toByteArray().inputStream())
            require(manifest.readUTF() == "qingjian-personal-1")
            require(manifest.readInt() == zip.size() - 1)
            var remaining = 128 * MB
            repeat(zip.size() - 1) {
                val name = manifest.readUTF()
                require(allowed(name))
                val entry = requireNotNull(zip.getEntry(name))
                require(entry.crc == manifest.readLong() && entry.size in 0..minOf(32 * MB, remaining))
                val target = File(stage, name)
                require(target.createNewFile())
                val crc = zip.getInputStream(entry).use { source ->
                    target.outputStream().use { copy(source, it, entry.size) }
                }
                require(target.length() == entry.size && crc == entry.crc)
                remaining -= entry.size
            }
            BackupSettings.read(manifest).also { require(manifest.read() == -1) }
        }
    }

    /** 仅在引擎卸载期间做同一文件系统上的改名。写设置失败也回滚文件。 */
    fun replace(user: File, stage: File, save: () -> Unit) {
        val rollback = File(stage, "previous")
        check(rollback.mkdir())
        val moved = mutableListOf<File>()
        try {
            for (file in personal(user)) check(file.renameTo(File(rollback, file.name)))
            for (file in personal(stage)) {
                val target = File(user, file.name)
                check(file.renameTo(target))
                moved += target
            }
            save()
        } catch (failure: Exception) {
            moved.forEach { it.delete() }
            for (file in personal(rollback)) check(file.renameTo(File(user, file.name)))
            throw failure
        }
    }
}
