//! 两种来源共用校验和安装流程。压缩包校验通过才解压，完整目录一次改名生效。

package app.qingjian.inputmethod.voice

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

internal object SpeechArchive {
    // 上次运行可能在下载或解压时被系统终止。已安装的摘要目录不参与清理。
    fun clean(root: File) {
        File(root, ".archive").delete()
        File(root, ".install").deleteRecursively()
    }

    fun install(
        pack: SpeechPack,
        source: InputStream,
        target: File,
        progress: (Int) -> Unit,
    ) {
        require(pack != SpeechPack.LIGHT)
        val root = requireNotNull(target.parentFile)
        root.mkdirs()
        val temp = File(root, ".archive")
        val stage = File(root, ".install")
        try {
            val sha = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            temp.outputStream().use { out ->
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= pack.bytes)
                    sha.update(buffer, 0, count)
                    out.write(buffer, 0, count)
                    progress((100 * total / pack.bytes).toInt())
                }
            }
            require(total == pack.bytes && sha.digest().joinToString("") { "%02x".format(it) } == pack.sha256)
            stage.deleteRecursively()
            check(stage.mkdir())
            val remaining = pack.files.toMutableSet()
            TarArchiveInputStream(BZip2CompressorInputStream(temp.inputStream().buffered(65536))).use { tar ->
                while (remaining.isNotEmpty()) {
                    val entry = requireNotNull(tar.nextEntry)
                    val name = entry.name.substringAfterLast('/')
                    if (entry.name.removePrefix("./") != "${pack.archive}/$name" || !entry.isFile || !remaining.remove(name)) continue
                    val file = File(stage, name)
                    file.outputStream().use { out ->
                        while (true) {
                            val count = tar.read(buffer)
                            if (count < 0) break
                            out.write(buffer, 0, count)
                            progress(100)
                        }
                    }
                    check(file.length() > 0 && file.length() == entry.size)
                }
            }
            progress(100)
            if (target.exists()) check(target.deleteRecursively())
            check(stage.renameTo(target))
        } finally {
            clean(root)
        }
    }
}
