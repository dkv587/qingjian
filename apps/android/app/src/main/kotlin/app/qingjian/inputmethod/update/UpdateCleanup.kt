package app.qingjian.inputmethod.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 系统完成本应用覆盖安装后删除旧包，不检查更新，不碰词库与用户设置。 */
class UpdateCleanup : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) UpdateFiles(context).cleanup(null)
    }
}
