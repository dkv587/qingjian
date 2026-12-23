//! 个人备份的压缩和解包校验。包含离线听写偏好时使用第二版清单。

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
    private const val VOICE_INDEX = "qingjian-v2.dat"

    /** 屏蔽词和按码调序共用文件，互相不能混用。 */
    fun validPriority(scope: String, value: Any): Boolean =
        if (scope == "blocked") value == -2 else value == -1 || value == 1

    fun personal(dir: File, parts: Set<BackupPart> = BackupPart.entries.toSet()) =
        requireNotNull(dir.listFiles()).filter { it.isFile && BackupPart.of(it.name) in parts }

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

    fun write(output: OutputStream, user: File, settings: Map<String, *>, voice: Map<String, *> = emptyMap<String, Any>()) {
        val withVoice = BackupSettings.voice.contains(voice)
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
            zip.putNextEntry(ZipEntry(if (withVoice) VOICE_INDEX else INDEX))
            DataOutputStream(zip).apply {
                writeUTF(if (withVoice) "qingjian-personal-2" else "qingjian-personal-1")
                writeInt(entries.size)
                for (entry in entries) {
                    writeUTF(entry.name)
                    writeLong(entry.crc)
                }
                BackupSettings.keyboard.write(this, settings)
                if (withVoice) BackupSettings.voice.write(this, voice)
            }
            zip.closeEntry()
        }
    }

    /** 在独立临时目录校验完整目录、清单和每项 CRC，绝不直接解压到 user。 */
    fun read(input: InputStream, stage: File): RestorePlan {
        val archive = File(stage, "incoming.zip")
        archive.outputStream().use { copy(input, it, 130 * MB) }
        return ZipFile(archive).use { zip ->
            require(zip.size() in 1..65)
            val withVoice = zip.getEntry(VOICE_INDEX) != null
            val index = requireNotNull(zip.getEntry(if (withVoice) VOICE_INDEX else INDEX))
            require(index.size in 1..MB)
            val bytes = java.io.ByteArrayOutputStream()
            require(zip.getInputStream(index).use { copy(it, bytes, MB) } == index.crc)
            val manifest = DataInputStream(bytes.toByteArray().inputStream())
            val version = if (withVoice) "qingjian-personal-2" else "qingjian-personal-1"
            require(manifest.readUTF() == version)
            val files = mutableMapOf<String, Long>()
            require(manifest.readInt() == zip.size() - 1)
            var remaining = 128 * MB
            repeat(zip.size() - 1) {
                val name = manifest.readUTF()
                require(BackupPart.of(name) != null)
                val entry = requireNotNull(zip.getEntry(name))
                require(entry.crc == manifest.readLong() && entry.size in 0..minOf(32 * MB, remaining))
                val target = File(stage, name)
                require(target.createNewFile())
                val crc = zip.getInputStream(entry).use { source ->
                    target.outputStream().use { copy(source, it, entry.size) }
                }
                require(target.length() == entry.size && crc == entry.crc)
                remaining -= entry.size
                files[name] = entry.size
            }
            val keyboard = BackupSettings.keyboard.read(manifest)
            val voice = if (withVoice) BackupSettings.voice.read(manifest) else emptyMap()
            require(manifest.read() == -1)
            RestorePlan(keyboard, voice, files)
        }
    }
}
