package app.qingjian.inputmethod.update

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.Formatter
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.settings.widget.SettingsWidgets

/** 「关于」里的独立版更新卡片。进度单独刷新，下载时不反复重建页面。 */
internal class UpdatePanel(private val activity: Activity, private val ui: SettingsWidgets) {
    val view = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private var meter: ProgressBar? = null
    private var percent: TextView? = null
    private var waitingForPermission = false
    private var resumed = false
    private val refresh: () -> Unit = { render() }

    fun resume() {
        resumed = true
        AppUpdates.observe(refresh)
        render()
        if (waitingForPermission && allowed()) install()
        waitingForPermission = false
    }

    fun pause() {
        resumed = false
        AppUpdates.remove(refresh)
    }

    private fun render() {
        val progress = AppUpdates.progress
        if (progress != null && meter != null && AppUpdates.message == R.string.update_downloading) {
            meter?.progress = progress
            percent?.text = activity.getString(R.string.update_progress, progress)
            return
        }
        view.removeAllViews()
        meter = null
        val rows = mutableListOf<View>()
        val release = AppUpdates.release
        val status = AppUpdates.message.takeIf { it != 0 }?.let(activity::getString)
        if (release != null) {
            rows += ui.row(
                activity.getString(R.string.update_summary, release.version, Formatter.formatFileSize(activity, release.bytes)),
                release.notes,
            )
        }
        if (progress != null) {
            val line = LinearLayout(activity).apply {
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
            }
            meter = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
                this.progress = progress
                progressTintList = android.content.res.ColorStateList.valueOf(ui.colors.brand)
                line.addView(this, LinearLayout.LayoutParams(0, ui.dp(8), 1f))
            }
            percent = ui.text(activity.getString(R.string.update_progress, progress), 14f, ui.colors.secondary).apply {
                setPadding(ui.dp(12), 0, 0, 0)
                line.addView(this)
            }
            rows += line
            rows += ui.action(R.string.download_cancel, status) { AppUpdates.cancel() }
        } else if (AppUpdates.busy) {
            rows += ui.row(status.orEmpty(), null)
        } else {
            if (status != null && AppUpdates.message != R.string.update_current) rows += ui.row(status, null)
            rows += ui.input(
                R.string.update_code,
                activity.getString(if (AppUpdates.configured) R.string.update_set else R.string.update_enter),
                "", true, AppUpdates::authorize,
            )
            if (release != null) {
                if (AppUpdates.ready) {
                    if (allowed()) {
                        rows += ui.action(R.string.update_install, null) { install() }
                    } else {
                        rows += ui.button(R.string.update_allow, R.string.update_explain) {
                            waitingForPermission = true
                            launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + activity.packageName)))
                        }
                    }
                } else {
                    rows += ui.action(R.string.update_download, null) { AppUpdates.download() }
                }
            }
            if (AppUpdates.configured) rows += ui.action(R.string.update_check, status.takeIf { AppUpdates.message == R.string.update_current }) {
                AppUpdates.check()
            }
            if (release != null || (status != null && AppUpdates.message != R.string.update_current)) {
                rows += ui.link(R.string.update_browser, null) {
                    launch(Intent(Intent.ACTION_VIEW, Uri.parse(UpdateRelease.RELEASES)))
                }
            }
        }
        if (AppUpdates.configured) rows += ui.toggle(R.string.update_automatic, R.string.update_automatic_note, AppUpdates.automatic) {
            AppUpdates.automatic = it
            if (it) AppUpdates.checkIfDue()
        }
        view.addView(ui.group(null, rows, activity.getString(R.string.update_source)))
    }

    private fun allowed() = activity.packageManager.canRequestPackageInstalls()

    private fun install() {
        AppUpdates.verifyForInstall { file ->
            if (resumed && !activity.isFinishing && allowed()) {
                val uri = FileProvider.getUriForFile(activity, activity.packageName + ".updates", file)
                launch(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
            }
        }
    }

    private fun launch(intent: Intent) {
        try {
            activity.startActivity(intent)
        } catch (_: RuntimeException) {
            waitingForPermission = false
            Toast.makeText(activity, R.string.update_failed, Toast.LENGTH_LONG).show()
        }
    }
}
