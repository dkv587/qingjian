//! 存储空间管理。扫描只读文件元数据，确认清理后重新统计。

package app.qingjian.inputmethod.settings.page

import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.settings.storage.StorageGroup
import app.qingjian.inputmethod.settings.storage.StorageUsage
import app.qingjian.inputmethod.settings.widget.Notice
import app.qingjian.inputmethod.settings.widget.Sheet
import app.qingjian.inputmethod.voice.SpeechPack
import app.qingjian.inputmethod.voice.SpeechTransfer
import java.io.File
import kotlin.concurrent.thread

class StorageActivity : PageActivity() {
    override val title = R.string.storage_title
    private var usage: StorageUsage? = null
    private var busy = false
    private var failed = false

    private val labels = linkedMapOf(
        StorageGroup.APP to (R.string.storage_app to 0xFF40885D.toInt()),
        StorageGroup.BUNDLED to (R.string.storage_bundled to 0xFF82BC93.toInt()),
        StorageGroup.VOICE to (R.string.storage_voice to 0xFF508CEC.toInt()),
        StorageGroup.DICTIONARIES to (R.string.storage_dicts to 0xFF56B9C5.toInt()),
        StorageGroup.CLIPBOARD to (R.string.storage_clipboard to 0xFFE6A747.toInt()),
        StorageGroup.PERSONAL to (R.string.storage_personal to 0xFF9974D8.toInt()),
        StorageGroup.UPDATES to (R.string.storage_updates to 0xFF5976B0.toInt()),
        StorageGroup.TEMPORARY to (R.string.storage_temporary to 0xFFDB796B.toInt()),
        StorageGroup.LOGS to (R.string.storage_logs to 0xFFAE8264.toInt()),
        StorageGroup.OTHER to (R.string.storage_other to 0xFF91999E.toInt()),
    )

    private val transferChanged: () -> Unit = {
        if (SpeechTransfer.active == null) refresh()
    }

    override fun onStart() {
        super.onStart()
        SpeechTransfer.observe(transferChanged)
    }

    override fun onStop() {
        SpeechTransfer.remove(transferChanged)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun size(bytes: Long): String = Formatter.formatShortFileSize(this, bytes)

    private fun refresh(clear: StorageGroup? = null, snapshot: StorageUsage? = null) {
        if (busy) return
        busy = true
        failed = false
        if (clear != null || usage == null) rebuild()
        val packages = listOf(File(applicationInfo.sourceDir)) + applicationInfo.splitSourceDirs.orEmpty().map(::File)
        val root = dataDir
        thread(name = "qingjian-storage") {
            var freed = 0L
            val result = runCatching {
                if (clear != null && snapshot != null) freed = snapshot.clear(clear)
                StorageUsage.scan(root, packages)
            }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                busy = false
                failed = result.isFailure
                usage = result.getOrNull()
                rebuild()
                if (clear != null && !failed) {
                    val complete = freed == snapshot?.reclaimable(clear)
                    val message = if (complete) R.string.storage_freed else R.string.storage_partial
                    Notice.show(this, ui, getString(message, size(freed)), if (complete) Notice.Kind.OK else Notice.Kind.PLAIN)
                }
            }
        }
    }

    override fun content(): List<View> {
        val current = usage ?: return if (failed) {
            listOf(ui.group(null, ui.button(R.string.storage_retry, R.string.storage_failed) { refresh() }))
        } else listOf(ui.intro(R.string.storage_scanning))
        val breakdown = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(12))
            addView(ui.text(getString(R.string.storage_used), 14f, ui.colors.secondary))
            addView(ui.text(size(current.total), 30f, ui.colors.text, bold = true))
            addView(distribution(current), LinearLayout.LayoutParams(MATCH_PARENT, ui.dp(10)).apply {
                setMargins(0, ui.dp(12), 0, ui.dp(10))
            })
            for ((group, label) in labels) {
                addView(detail(label.first, label.second, current[group]))
            }
        }
        val clean = listOf(StorageGroup.TEMPORARY, StorageGroup.LOGS).mapNotNull { group ->
            val amount = current.reclaimable(group)
            if (amount == 0L) return@mapNotNull null
            val cache = group == StorageGroup.TEMPORARY
            val action = getString(if (cache) R.string.storage_clear_cache else R.string.storage_clear_logs)
            val note = getString(if (cache) R.string.storage_cache_note else R.string.storage_logs_note)
            ui.pills(listOf(getString(R.string.storage_action, action, size(amount))), listOf(!busy)) {
                Sheet.confirm(this, ui, getString(R.string.storage_confirm, size(amount)), note, action) {
                    refresh(group, current)
                }
            }
        }
        val status = when {
            busy && clean.isNotEmpty() -> R.string.storage_working
            clean.isEmpty() -> R.string.storage_empty
            else -> R.string.storage_cleanup
        }
        val packs = SpeechPack.entries.filter { it != SpeechPack.LIGHT && it.installed(this) }.map { pack ->
            ui.link(pack.title, getString(R.string.voice_pack_delete), enabled = !busy && SpeechTransfer.active == null) {
                confirmPackRemoval(ui, pack)
            }
        }
        return listOfNotNull(
            ui.group(null, listOf(breakdown), if (current.incomplete) getString(R.string.storage_incomplete) else null),
            if (packs.isEmpty()) null else ui.group(getString(R.string.voice_pack_space), packs),
            ui.group(getString(status), clean.ifEmpty { listOf(ui.row(R.string.storage_safe, R.string.storage_policy)) },
                if (clean.isEmpty()) null else getString(R.string.storage_policy)),
            ui.intro(R.string.storage_note),
        )
    }

    private fun distribution(current: StorageUsage) = LinearLayout(this).apply {
        background = ui.rounded(ui.colors.fill, 5f)
        clipToOutline = true
        for ((group, label) in labels) {
            val bytes = current[group]
            if (bytes == 0L) continue
            addView(View(context).apply { setBackgroundColor(label.second) },
                LinearLayout.LayoutParams(0, MATCH_PARENT, bytes.toFloat() / current.total))
        }
    }

    private fun detail(label: Int, color: Int, bytes: Long) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = ui.dp(31)
        addView(View(context).apply { background = ui.rounded(color, 5f) }, ui.dp(9), ui.dp(9))
        addView(ui.text(getString(label), 15f, ui.colors.text).apply {
            setPadding(ui.dp(10), ui.dp(4), ui.dp(6), ui.dp(4))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(ui.text(size(bytes), 14f, ui.colors.secondary))
    }
}
