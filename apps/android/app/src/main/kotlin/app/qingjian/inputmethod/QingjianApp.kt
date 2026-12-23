package app.qingjian.inputmethod

import android.app.Application
import android.widget.Toast
import app.qingjian.inputmethod.voice.SpeechTransfer
import app.qingjian.inputmethod.core.AppLog
import app.qingjian.inputmethod.core.Engine
import app.qingjian.inputmethod.settings.backup.RestoreJournal
import app.qingjian.inputmethod.settings.backup.RestoreCache
import app.qingjian.inputmethod.settings.PrivacyMode
import kotlin.concurrent.thread

/** 应用进程的入口：输入法、设置页、翻译都在这一个进程里，日志在这里先装上。 */
class QingjianApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // 上次恢复可能在写入两组偏好之间退出。先完成回滚再允许引擎读写。
        try {
            RestoreJournal.recoverOnStartup(this) { Engine.userDir(this) }
        } catch (_: Exception) {
            Toast.makeText(this, R.string.restore_interrupted, Toast.LENGTH_LONG).show()
        }
        PrivacyMode.init(this)
        AppLog.init(this)
        SpeechTransfer.cleanInterrupted(this)
        thread(name = "qingjian-restore-clean") { RestoreCache.cleanInterrupted(cacheDir) }
    }
}
