package app.qingjian.inputmethod.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import app.qingjian.inputmethod.BuildConfig
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** 只操作 cache/updates 里的两个已知文件。通过全部校验后才把临时文件改名。 */
internal class UpdateFiles(private val context: Context) {
    private val dir = File(context.cacheDir, "updates")
    val apk = File(dir, "青简输入法.apk")
    private val part = File(dir, "update.part")

    fun cleanup(keep: UpdateRelease?) {
        part.delete()
        if (keep == null || apk.length() != keep.bytes) apk.delete()
    }

    fun download(release: UpdateRelease, client: UpdateClient, progress: (Int) -> Unit) {
        cleanup(null)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException()
        checkSpace(dir.usableSpace, release.bytes)
        try {
            val buffer = ByteArray(64 * 1024)
            var percent = -1
            var retries = 0
            while (part.length() < release.bytes) {
                val offset = part.length()
                try {
                    client.fetch(release.url, offset) { input ->
                        java.io.FileOutputStream(part, true).buffered().use { output ->
                            var total = offset
                            while (true) {
                                client.ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                require(total <= release.bytes)
                                output.write(buffer, 0, count)
                                val done = (total * 100 / release.bytes).toInt()
                                if (percent != done) {
                                    percent = done
                                    progress(done)
                                }
                            }
                            if (total != release.bytes) throw java.io.EOFException()
                        }
                    }
                } catch (error: IOException) {
                    if (error is UpdateClient.Unauthorized || error is java.io.FileNotFoundException ||
                        retries++ >= 2) throw error
                    client.ensureActive()
                    Thread.sleep(500L * retries)
                }
            }
            verify(release, part)
            client.ensureActive()
            if (!part.renameTo(apk)) throw IOException()
        } finally {
            part.delete()
        }
    }

    /** 交给系统安装器之前再次核对文件，包含从授权页返回和进程重启的情况。 */
    @Suppress("DEPRECATION")
    fun verify(release: UpdateRelease, file: File = apk) {
        require(file.length() == release.bytes && release.newerThan(BuildConfig.VERSION_CODE))
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        require(digest.digest().joinToString("") { "%02x".format(it) } == release.sha256)
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val local = pm.getPackageInfo(context.packageName, flags)
        val archive = requireNotNull(pm.getPackageArchiveInfo(file.path, flags))
        val code = if (Build.VERSION.SDK_INT >= 28) archive.longVersionCode else archive.versionCode.toLong()
        require(archive.packageName == UpdateRelease.PACKAGE && archive.versionName == release.version)
        require(code == release.code.toLong() && signer(local) == signer(archive))
    }

    @Suppress("DEPRECATION")
    private fun signer(info: PackageInfo) = requireNotNull(
        if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners?.singleOrNull()
        else info.signatures?.singleOrNull(),
    )

    class OutOfSpace : IOException()

    companion object {
        fun checkSpace(available: Long, bytes: Long) {
            if (available < bytes + 8L * 1024 * 1024) throw OutOfSpace()
        }
    }
}
