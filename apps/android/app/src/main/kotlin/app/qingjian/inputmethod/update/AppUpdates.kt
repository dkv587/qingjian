package app.qingjian.inputmethod.update

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Base64
import app.qingjian.inputmethod.BuildConfig
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.cloud.SecretStore
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors

/** 只从设置页进入。一次做一件事，页面重建时沿用同一份进度，不持有后台页面。 */
internal object AppUpdates {
    private const val DAY = 86400000L
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val listeners = mutableSetOf<() -> Unit>()
    private lateinit var files: UpdateFiles
    private lateinit var prefs: SharedPreferences
    private var job: UpdateClient? = null
    private var initialized = false
    val busy get() = job != null
    var release: UpdateRelease? = null
        private set
    var ready = false
        private set
    var progress: Int? = null
        private set
    var message = 0
        private set
    val configured get() = prefs.contains("access")
    private fun credential() = prefs.getString("access", null)?.let(SecretStore::open)

    fun authorize(raw: String) {
        if (busy) return
        val code = raw.trim().lowercase()
        if (!code.matches(Regex("[a-z0-9]{20}"))) {
            message = R.string.update_bad_code
            changed()
            return
        }
        check(code)
    }

    var automatic: Boolean
        get() = prefs.getBoolean("automatic", false)
        set(value) { prefs.edit().putBoolean("automatic", value).apply() }

    fun open(context: Context) {
        if (!UpdateRelease.enabled || initialized) return
        initialized = true
        files = UpdateFiles(context.applicationContext)
        prefs = context.getSharedPreferences("app_updates", Context.MODE_PRIVATE)
        // 仅缓存签过名的原文和签名，重启后重新验签。过期或已安装的包不复用。
        val age = System.currentTimeMillis() - prefs.getLong("saved", 0)
        if (age in 0..7 * DAY) {
            release = runCatching {
                val raw = Base64.decode(prefs.getString("index", "").orEmpty(), Base64.NO_WRAP)
                UpdateRelease.parse(raw.copyOfRange(64, raw.size), raw.copyOfRange(0, 64))
            }.getOrNull()?.takeIf { it.newerThan(BuildConfig.VERSION_CODE) }
        }
        files.cleanup(release)
        ready = release != null && files.apk.isFile
    }

    fun observe(listener: () -> Unit) { listeners.add(listener) }
    fun remove(listener: () -> Unit) { listeners.remove(listener) }
    private fun changed() = listeners.toList().forEach { it() }

    fun checkIfDue() {
        if (!UpdateRelease.enabled || !automatic || !configured || busy) return
        val elapsed = System.currentTimeMillis() - prefs.getLong("attempt", 0)
        if (elapsed !in 0 until DAY) check()
    }

    fun check(newCode: String? = null) {
        if (busy) return
        prefs.edit().putLong("attempt", System.currentTimeMillis()).apply()
        runJob(R.string.update_checking, newCode) { client ->
            val bytes = client.read(UpdateRelease.INDEX, UpdateRelease.MAX_INDEX)
            val signature = client.read(UpdateRelease.INDEX + ".sig", 64)
            val found = UpdateRelease.parse(bytes, signature).takeIf { it.newerThan(BuildConfig.VERSION_CODE) }
            val sealed = newCode?.let(SecretStore::seal)
            val cached = Base64.encodeToString(signature + bytes, Base64.NO_WRAP)
            return@runJob {
                if (release?.sha256 != found?.sha256) files.cleanup(null)
                sealed?.let { prefs.edit().putString("access", it).apply() }
                release = found
                prefs.edit().putString("index", cached).putLong("saved", System.currentTimeMillis()).apply()
                ready = found != null && files.apk.isFile
                message = if (found == null) R.string.update_current else 0
            }
        }
    }

    fun download() {
        val target = release ?: return
        if (busy || ready) return
        progress = 0
        runJob(R.string.update_downloading) { client ->
            files.download(target, client) { percent ->
                main.post {
                    if (client === job && !client.cancelled) {
                        progress = percent
                        if (percent == 100) message = R.string.update_verifying
                        changed()
                    }
                }
            }
            return@runJob {
                ready = true
                message = R.string.update_ready
            }
        }
    }

    fun cancel() {
        if (progress == null) return
        job?.cancelled = true
        message = R.string.update_cancelling
        changed()
    }

    fun verifyForInstall(onVerified: (File) -> Unit) {
        val target = release ?: return
        if (busy || !ready) return
        runJob(R.string.update_verifying) {
            try {
                files.verify(target)
            } catch (failure: Exception) {
                files.cleanup(null)
                throw failure
            }
            return@runJob {
                message = R.string.update_ready
                onVerified(files.apk)
            }
        }
    }

    private fun runJob(label: Int, code: String? = null, task: (UpdateClient) -> (() -> Unit)) {
        val client = UpdateClient(code ?: credential())
        job = client
        message = label
        changed()
        worker.execute {
            val result = runCatching { task(client) }
            main.post {
                job = null
                val checking = label == R.string.update_checking
                progress = null
                if (client.cancelled) {
                    files.cleanup(null)
                    ready = false
                    message = R.string.update_cancelled
                } else result.fold(
                    onSuccess = { apply -> apply() },
                    onFailure = { error ->
                        if (!files.apk.isFile) ready = false
                        message = when (error) {
                            is CancellationException -> R.string.update_cancelled
                            is UpdateClient.Unauthorized -> R.string.update_denied
                            is UpdateFiles.OutOfSpace -> R.string.download_error_storage
                            is FileNotFoundException -> if (checking) R.string.update_no_index else R.string.update_unavailable
                            is IOException -> R.string.update_network
                            else -> R.string.update_invalid
                        }
                    },
                )
                changed()
            }
        }
    }
}
