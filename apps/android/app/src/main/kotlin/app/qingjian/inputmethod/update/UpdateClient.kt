package app.qingjian.inputmethod.update

import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CancellationException

/** 每次操作独占一个客户端。重定向逐跳检查，清单、签名和 APK 均限制实际读取量。 */
internal class UpdateClient {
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

    fun <T> fetch(address: String, consume: (InputStream) -> T): T {
        var url = URL(address)
        repeat(6) {
            ensureActive()
            require(UpdateRelease.trusted(url))
            val connection = url.openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 10000
                connection.readTimeout = 15000
                connection.setRequestProperty("User-Agent", "Qingjian-Android-Update")
                connection.setRequestProperty("Accept-Encoding", "identity")
                when (connection.responseCode) {
                    200 -> return connection.inputStream.use(consume)
                    301, 302, 303, 307, 308 -> url = URL(url, connection.getHeaderField("Location") ?: throw IOException())
                    404 -> throw FileNotFoundException()
                    else -> throw IOException()
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException()
    }
}
