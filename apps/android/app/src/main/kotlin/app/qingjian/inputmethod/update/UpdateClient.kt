package app.qingjian.inputmethod.update

import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CancellationException

/** 每次操作独占一个客户端。重定向逐跳检查，清单、签名和 APK 均限制实际读取量。 */
internal class UpdateClient(private val code: String?) {
    class Unauthorized : IOException()

    @Volatile var cancelled = false

    fun ensureActive() {
        if (cancelled) throw CancellationException()
    }

    fun read(url: String, limit: Int): ByteArray = fetch(url) { input ->
        val result = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(result.size() + count <= limit)
            result.write(buffer, 0, count)
        }
        result.toByteArray()
    }

    fun <T> fetch(address: String, offset: Long = 0, consume: (InputStream) -> T): T {
        val url = URL(address)
        ensureActive()
        require(UpdateRelease.trusted(url))
        val password = code ?: throw Unauthorized()
        val connection = url.openConnection() as HttpURLConnection
        try {
            // 访问码只发给指定的 HTTPS 站点，不跟随重定向。
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 10000
            connection.readTimeout = 20000
            connection.setRequestProperty("User-Agent", "Qingjian-Android-Update")
            connection.setRequestProperty("Accept-Encoding", "identity")
            val auth = Base64.encodeToString("qj:$password".toByteArray(), Base64.NO_WRAP)
            connection.setRequestProperty("Authorization", "Basic $auth")
            if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
            when (connection.responseCode) {
                200 -> if (offset != 0L) throw IOException()
                206 -> if (offset == 0L || connection.getHeaderField("Content-Range")
                    ?.startsWith("bytes $offset-") != true) throw IOException()
                401 -> throw Unauthorized()
                404 -> throw FileNotFoundException()
                else -> throw IOException()
            }
            return connection.inputStream.use(consume)
        } finally {
            connection.disconnect()
        }
    }
}
