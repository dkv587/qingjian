package app.qingjian.inputmethod.settings.page

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.view.View
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.core.AppLog
import app.qingjian.inputmethod.core.Engine
import app.qingjian.inputmethod.settings.PrivacyMode
import app.qingjian.inputmethod.settings.widget.Notice
import app.qingjian.inputmethod.settings.widget.Sheet
import app.qingjian.inputmethod.settings.backup.BackupArchive
import app.qingjian.inputmethod.settings.backup.BackupSettings
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

/**
 * 高级页（PC 设置程序的「高级」改成手机的样子）：不露文件路径，有「导出数据」「清空学习数据」与日志（打包、详细日志）。
 * 导出与打包日志都用系统的「存到哪里」（SAF `ACTION_CREATE_DOCUMENT`）存一个 zip，数据打包哪些文件由 Rust 侧定，
 * 日志见 [LogPack]；清空问两次。
 * PC 的配置文件编辑与输入日志开关不做。
 */
class AdvancedActivity : PageActivity() {
    override val title = R.string.page_advanced

    /** 正在写压缩包（后台线程），行上显示「导出中…」。 */
    private var exporting = false

    override fun content(): List<View> = listOf(
        ui.group(null, ui.button(R.string.storage_title, R.string.storage_summary) {
            startActivity(Intent(this, StorageActivity::class.java))
        }),
        ui.group(
            null,
            ui.button(R.string.personal_backup, R.string.personal_backup_note,
                busy = getString(R.string.personal_busy).takeIf { transferring }) {
                if (!transferring) pickTarget(BACKUP)
            },
            ui.button(R.string.personal_restore, R.string.personal_restore_note) {
                if (!transferring) startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip"), RESTORE)
            },
            ui.button(R.string.export_title, R.string.export_short_note, busy = getString(R.string.export_running).takeIf { exporting }) { pickTarget() },
            ui.button(R.string.clear_learning_title, R.string.clear_learning_note, danger = true) { chooseParts() },
        ),
        ui.group(
            R.string.logs_section,
            ui.toggle(
                R.string.logs_verbose_title,
                if (PrivacyMode.active) R.string.privacy_blocked else R.string.logs_verbose_note,
                AppLog.verbose(this), enabled = !PrivacyMode.active,
            ) {
                AppLog.setVerbose(this, it)
            },
            ui.button(R.string.logs_export_title, R.string.logs_export_short_note) { chooseLogTarget() },
        ),
    )

    private fun pickTarget(request: Int = CREATE_ZIP) {
        val name = when (request) {
            PACK_LOGS -> "qingjian-logs"
            BACKUP -> "qingjian-backup"
            else -> "qingjian-data"
        }
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/zip")
            .putExtra(Intent.EXTRA_TITLE, "$name-${LocalDate.now()}.zip")
        startActivityForResult(intent, request)
    }

    @Deprecated("Activity 的老接口，这页没有别的结果要收")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val target = data?.data
        if (resultCode != RESULT_OK || target == null) return
        if (requestCode == BACKUP || requestCode == RESTORE) {
            if (requestCode == RESTORE) {
                Sheet.confirm(this, ui, getString(R.string.personal_restore), getString(R.string.personal_warning),
                    getString(R.string.personal_replace)) { transfer(target, true) }
            } else transfer(target, false)
            return
        }
        if (requestCode == PACK_LOGS) {
            packLogs(target)
            return
        }
        if (requestCode != CREATE_ZIP) return
        Engine.flushAll()
        val files = Engine.learningFiles(this)
        exporting = true
        rebuild()
        thread(name = "qingjian-export") {
            val result = runCatching { writeZip(target, files) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                exporting = false
                rebuild()
                result.fold(
                    { Notice.show(this, ui, getString(R.string.export_done, it), Notice.Kind.OK) },
                    { Notice.show(this, ui, getString(R.string.export_failed), Notice.Kind.FAIL) },
                )
            }
        }
    }

    private var transferring = false

    private fun transfer(uri: Uri, restore: Boolean) {
        if (transferring) return
        transferring = true
        rebuild()
        if (!restore) Engine.flushAll()
        val user = Engine.userDir(this)
        val settings = prefs.all
        thread(name = "qingjian-backup") {
            var stage: File? = null
            val result = runCatching {
                if (restore) {
                    val dir = Files.createTempDirectory(cacheDir.toPath(), "restore-").toFile()
                    stage = dir
                    val values = requireNotNull(contentResolver.openInputStream(uri)).use { BackupArchive.read(it, dir) }
                    validateTables(dir)
                    values
                } else {
                    requireNotNull(contentResolver.openOutputStream(uri, "wt")).use { BackupArchive.write(it, user, settings) }
                    null
                }
            }
            runOnUiThread {
                val success = result.mapCatching { values ->
                    if (values != null && !isDestroyed && !isFinishing) {
                        val previous = prefs.all
                        Engine.restorePersonal {
                            BackupArchive.replace(user, requireNotNull(stage)) {
                                try {
                                    BackupSettings.apply(prefs, values)
                                } catch (failure: Exception) {
                                    BackupSettings.apply(prefs, previous)
                                    throw failure
                                }
                            }
                        }
                    }
                }.isSuccess
                stage?.let { thread(name = "qingjian-backup-clean") { it.deleteRecursively() } }
                if (isDestroyed || isFinishing) return@runOnUiThread
                transferring = false
                rebuild()
                val message = when {
                    !success && restore -> R.string.personal_invalid
                    !success -> R.string.export_failed
                    restore -> R.string.personal_restored
                    else -> R.string.personal_saved
                }
                Notice.show(this, ui, getString(message), if (success) Notice.Kind.OK else Notice.Kind.FAIL)
            }
        }
    }

    private fun validateTables(dir: File) {
        val phrases = File(dir, "phrases.json")
        if (phrases.exists()) {
            val entries = org.json.JSONArray(phrases.readText())
            repeat(entries.length()) {
                val phrase = entries.getJSONObject(it)
                require(phrase.get("text") is String && phrase.get("group") is String)
                require(!phrase.has("code") || phrase.get("code") is String)
            }
        }
        val priorities = File(dir, "candidate-priorities.json")
        if (priorities.exists()) {
            val entries = org.json.JSONObject(priorities.readText())
            entries.keys().forEach { key ->
                val words = entries.getJSONObject(key)
                words.keys().forEach { require(words.get(it) in listOf(-1, 1)) }
            }
        }
    }

    /** 发出去排第一：手机上存下来的文件多数人找不到，反馈又多在 QQ 群里。 */
    private fun chooseLogTarget() {
        Sheet.actions(this, ui, getString(R.string.logs_export_title), null, listOf(getString(R.string.logs_send), getString(R.string.logs_save))) {
            if (it == 0) shareLogs() else pickTarget(PACK_LOGS)
        }
    }

    private fun shareLogs() {
        thread(name = "qingjian-logs") {
            val file = runCatching { LogPack.forSharing(this, "qingjian-logs-${LocalDate.now()}.zip") }
                .onFailure { AppLog.error("log export failed: ${android.util.Log.getStackTraceString(it)}") }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                val zip = file.getOrNull()
                when {
                    file.isFailure -> Notice.show(this, ui, getString(R.string.export_failed), Notice.Kind.FAIL)
                    zip == null -> Notice.show(this, ui, getString(R.string.logs_export_empty))
                    else -> {
                        val uri = LogShareProvider.uriOf(zip)
                        val send = Intent(Intent.ACTION_SEND)
                            .setType(LogShareProvider.MIME)
                            .putExtra(Intent.EXTRA_STREAM, uri)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        send.clipData = ClipData.newRawUri(zip.name, uri)
                        startActivity(Intent.createChooser(send, getString(R.string.logs_send)))
                    }
                }
            }
        }
    }

    private fun packLogs(target: Uri) {
        thread(name = "qingjian-logs") {
            val result = runCatching { LogPack.save(this, target) }
                .onFailure { AppLog.error("log export failed: ${android.util.Log.getStackTraceString(it)}") }
            runOnUiThread {
                result.fold(
                    {
                        if (it == 0) Notice.show(this, ui, getString(R.string.logs_export_empty))
                        else Notice.show(this, ui, getString(R.string.logs_export_done, it), Notice.Kind.OK)
                    },
                    { Notice.show(this, ui, getString(R.string.export_failed), Notice.Kind.FAIL) },
                )
            }
        }
    }

    /** 文件平铺在压缩包根上；读不到的跳过。返回写进去几个。 */
    private fun writeZip(target: Uri, files: List<Pair<String, java.io.File>>): Int {
        val output = contentResolver.openOutputStream(target, "wt") ?: error("打不开导出位置")
        var written = 0
        ZipOutputStream(output).use { zip ->
            for ((name, file) in files) {
                val bytes = runCatching { file.readBytes() }.getOrNull() ?: continue
                zip.putNextEntry(ZipEntry(name).apply { time = file.lastModified() })
                zip.write(bytes)
                zip.closeEntry()
                written++
            }
        }
        return written
    }

    /** 第一次：勾清哪几样（缺省全勾）；第二次：确认不能恢复。 */
    private fun chooseParts() {
        Sheet.checks(
            this, ui, getString(R.string.clear_learning_title), null,
            listOf(getString(R.string.clear_habits), getString(R.string.clear_vocabulary)), booleanArrayOf(true, true),
            doneLabel = getString(R.string.clear_next), needOne = true,
        ) { confirm(it[0], it[1]) }
    }

    private fun confirm(habits: Boolean, vocabulary: Boolean) {
        val parts = listOfNotNull(
            getString(R.string.clear_habits_short).takeIf { habits },
            getString(R.string.clear_vocabulary_short).takeIf { vocabulary },
        ).joinToString("和")
        Sheet.confirm(this, ui, getString(R.string.clear_confirm, parts), null, getString(R.string.clear_do)) {
            val removed = Engine.clearLearning(this, habits, vocabulary)
            if (removed < 0) Notice.show(this, ui, getString(R.string.clear_failed), Notice.Kind.FAIL)
            else Notice.show(this, ui, getString(R.string.clear_done), Notice.Kind.OK)
        }
    }

    private companion object {
        const val CREATE_ZIP = 1
        const val PACK_LOGS = 2
        const val BACKUP = 3
        const val RESTORE = 4
    }
}
