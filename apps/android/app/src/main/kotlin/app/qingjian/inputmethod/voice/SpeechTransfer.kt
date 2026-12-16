//! 只由用户点下载或导入触发，跨设置页重建保留任务。监听器只在页面可见时注册。

package app.qingjian.inputmethod.voice

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.File
import java.net.URL
import java.util.concurrent.CancellationException
import javax.net.ssl.HttpsURLConnection
import java.util.concurrent.Executors

internal object SpeechTransfer {
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<() -> Unit>()
    private var task: SpeechPack? = null
    val active get() = task
    var deleting = false
        private set
    var percent = 0
        private set
    var failure: SpeechPack? = null
        private set
    @Volatile private var cancelled = false

    private val installs = Executors.newSingleThreadExecutor { Thread(it, "qingjian-speech-install") }

    fun cleanInterrupted(context: Context) {
        val root = File(context.noBackupFilesDir, "speech")
        if (root.isDirectory) installs.execute { SpeechArchive.clean(root) }
    }

    fun observe(listener: () -> Unit) { listeners += listener }
    fun remove(listener: () -> Unit) { listeners -= listener }
    private fun notifyChanged() = listeners.toList().forEach { it() }

    fun cancel() { cancelled = true }

    fun delete(context: Context, pack: SpeechPack, onDone: (Boolean) -> Unit) {
        if (task != null) return
        deleting = true
        task = pack
        notifyChanged()
        SpeechModels.remove(context, pack) { removed ->
            main.post {
                task = null
                deleting = false
                notifyChanged()
                onDone(removed)
            }
        }
    }

    fun install(context: Context, pack: SpeechPack, uri: Uri? = null) {
        if (task != null || pack.installed(context)) return
        val app = context.applicationContext
        task = pack
        failure = null
        percent = 0
        cancelled = false
        notifyChanged()
        installs.execute {
            val result = runCatching {
                var previous = 0
                val update: (Int) -> Unit = { value ->
                    if (cancelled) throw CancellationException()
                    if (value != previous) {
                        previous = value
                        main.post {
                            percent = value
                            notifyChanged()
                        }
                    }
                }
                val folder = pack.directory(app)
                update(0)
                if (uri != null) {
                    require(uri.scheme == "content")
                    requireNotNull(app.contentResolver.openInputStream(uri)).use {
                        SpeechArchive.install(pack, it, folder, update)
                    }
                } else {
                    val connection = URL(pack.url).openConnection() as HttpsURLConnection
                    try {
                        connection.connectTimeout = 15000
                        connection.readTimeout = 30000
                        connection.useCaches = false
                        check(connection.responseCode == 200)
                        connection.inputStream.use { SpeechArchive.install(pack, it, folder, update) }
                    } finally {
                        connection.disconnect()
                    }
                }
            }
            main.post {
                task = null
                if (!cancelled) {
                    if (result.isSuccess && pack.installed(app)) pack.select(app) else failure = pack
                }
                notifyChanged()
            }
        }
    }
}
