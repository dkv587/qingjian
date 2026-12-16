package app.qingjian.inputmethod.settings.page

import android.content.Intent
import android.graphics.Rect
import android.view.View
import android.widget.TextView
import app.qingjian.inputmethod.voice.DictationOption
import app.qingjian.inputmethod.voice.SpeechPack
import app.qingjian.inputmethod.voice.SpeechTransfer
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.core.Native
import app.qingjian.inputmethod.settings.PrivacyMode
import app.qingjian.inputmethod.settings.Settings
import app.qingjian.inputmethod.settings.widget.Notice
import app.qingjian.inputmethod.voice.VoiceConfig
import app.qingjian.inputmethod.voice.VoiceRoute
import kotlin.concurrent.thread
import org.json.JSONObject

/** 语音识别二级页：识别服务、计费方式、API Key（Keystore 加密存），测试连接与清除密钥。与键盘设置里的「云端大模型」分开存。 */
class VoiceSettingsActivity : PageActivity() {
    override val title = R.string.page_voice

    private var testing = false

    private var progress: TextView? = null
    private val changed: () -> Unit = {
        val text = progress
        if (text != null && SpeechTransfer.active != null) text.text = progressLabel() else rebuild()
    }

    private fun progressLabel() = when {
        SpeechTransfer.deleting -> getString(R.string.storage_working)
        SpeechTransfer.percent == 100 -> getString(R.string.voice_pack_unpack)
        else -> getString(R.string.voice_pack_progress, SpeechTransfer.percent)
    }

    override fun onStart() {
        super.onStart()
        SpeechTransfer.observe(changed)
        rebuild()
    }

    override fun onStop() {
        SpeechTransfer.remove(changed)
        super.onStop()
    }

    override fun content(): List<View> {
        progress = null
        val selected = VoiceConfig.provider(this)
        val route = VoiceConfig.route(this)
        val paused = route == VoiceRoute.PAUSED
        val providers = buildList {
            add(VoiceConfig.PROVIDER_NONE to getString(R.string.voice_provider_none))
            add(VoiceConfig.PROVIDER_LOCAL to getString(R.string.voice_provider_local))
            if (!PrivacyMode.active || paused) {
                add(VoiceConfig.PROVIDER_VOLCENGINE to getString(
                    if (paused) R.string.voice_cloud_paused_label else R.string.voice_provider_volcengine,
                ))
            }
        }
        val provider = providers.indexOfFirst { it.first == selected }.coerceAtLeast(0)
        val rows = mutableListOf<View>(
            ui.picker(R.string.voice_provider, providers[provider].second, providers.map { it.second }, provider, enabled = !testing) {
                val choice = providers[it].first
                if (!PrivacyMode.active || choice != VoiceConfig.PROVIDER_VOLCENGINE) {
                    VoiceConfig.set(this, VoiceConfig.KEY_PROVIDER, choice)
                }
                rebuild()
            },
        )
        val note = when (route) {
            VoiceRoute.LOCAL -> {
                val hold = Settings.voiceHoldSpace(prefs)
                rows += ui.toggle(
                    R.string.voice_hold_space_title,
                    if (hold) R.string.voice_hold_enabled else R.string.voice_hold_disabled,
                    hold,
                ) {
                    prefs.edit().putBoolean(Settings.KEY_VOICE_HOLD_SPACE, it).apply()
                    rebuild()
                }
                R.string.voice_local_note
            }
            VoiceRoute.PAUSED -> R.string.voice_cloud_paused
            VoiceRoute.CLOUD -> {
                rows += volcengineRows(VoiceConfig.load(this))
                R.string.voice_note
            }
            VoiceRoute.OFF -> R.string.voice_local_setup
        }
        val service = ui.group(null, rows, getString(note))
        if (route != VoiceRoute.LOCAL) return listOf(service)
        val selectedPack = SpeechPack.selected(this)
        val packs = listOf(SpeechPack.LIGHT, SpeechPack.XASR_PUNCT, SpeechPack.XASR, SpeechPack.SENSE)
        val voice = VoiceConfig.prefs(this)
        val processing = DictationOption.entries.map { option ->
            val enabled = option != DictationOption.PERIOD || DictationOption.PUNCTUATION.read(voice)
            ui.toggle(option.title, option.note, option.read(voice), enabled) {
                voice.edit().putBoolean(option.key, it).apply()
                if (option == DictationOption.PUNCTUATION) rebuild()
            }
        }
        return listOf(
            service,
            ui.group(getString(R.string.voice_process), processing, getString(R.string.voice_process_note)),
            correctionGroup(this, ui, ::rebuild),
            ui.group(
                getString(R.string.voice_packs),
                packs.map { packRow(it, it == selectedPack) },
                getString(R.string.voice_pack_source),
            ),
        )
    }

    private fun packRow(pack: SpeechPack, selected: Boolean): View {
        val active = SpeechTransfer.active
        val row = ui.row(pack.title, pack.note)
        if (active == pack) {
            row.addView(ui.text(progressLabel(), 14f, ui.colors.brand).also { progress = it })
            if (!SpeechTransfer.deleting) {
                // 从系统文件选择器回来可能连续重建页面，布局完成后让当前语音包和进度可见。
                row.post {
                    if (row.isAttachedToWindow && SpeechTransfer.active == pack) {
                        row.requestRectangleOnScreen(Rect(0, 0, row.width, row.height), true)
                    }
                }
                row.addView(ui.pills(listOf(getString(R.string.voice_pack_cancel))) { SpeechTransfer.cancel() })
            }
        } else if (pack.installed(this)) {
            val labels = listOfNotNull(
                getString(if (selected) R.string.voice_pack_using else R.string.voice_pack_use),
                getString(R.string.voice_pack_delete).takeIf { pack != SpeechPack.LIGHT },
            )
            val buttons = ui.pills(labels, labels.indices.map { active == null && (it != 0 || !selected) }) {
                if (it == 0) {
                    pack.select(this)
                    rebuild()
                } else confirmPackRemoval(ui, pack)
            }
            if (selected) (buttons.getChildAt(0) as TextView).apply {
                alpha = 1f
                setTextColor(ui.colors.onBrand)
                background = ui.rounded(ui.colors.brand, 18f)
                isClickable = false
            }
            row.addView(buttons)
        } else {
            if (SpeechTransfer.failure == pack) row.addView(ui.text(getString(R.string.voice_pack_failed), 13f, ui.colors.danger))
            val labels = listOf(getString(R.string.voice_pack_get), getString(R.string.voice_pack_import))
            row.addView(ui.pills(labels, labels.map { active == null }) {
                if (it == 0) SpeechTransfer.install(this, pack) else pickArchive(pack)
            })
        }
        // 行内复用按钮，外层已有左右留白。
        row.getChildAt(row.childCount - 1)?.let {
            if (it is android.widget.LinearLayout) it.setPadding(0, ui.dp(10), 0, 0)
        }
        return row
    }

    private fun pickArchive(pack: SpeechPack) {
        val open = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        Notice.show(this, ui, getString(R.string.voice_pack_import_hint, pack.archive))
        @Suppress("DEPRECATION")
        try {
            startActivityForResult(open, pack.ordinal)
        } catch (_: android.content.ActivityNotFoundException) {
            Notice.show(this, ui, getString(R.string.voice_pack_failed), Notice.Kind.FAIL)
        }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        val pack = SpeechPack.entries.getOrNull(requestCode) ?: return
        if (resultCode == RESULT_OK && pack != SpeechPack.LIGHT) SpeechTransfer.install(this, pack, uri)
    }

    private fun volcengineRows(config: VoiceConfig): List<View> {
        val resources = listOf(
            VoiceConfig.RESOURCE_HOURLY to getString(R.string.voice_resource_hourly),
            VoiceConfig.RESOURCE_CONCURRENT to getString(R.string.voice_resource_concurrent),
        )
        val resource = resources.indexOfFirst { it.first == config.resourceId }.coerceAtLeast(0)
        val rows = mutableListOf<View>(
            ui.picker(R.string.voice_resource, resources[resource].second, resources.map { it.second }, resource) {
                VoiceConfig.set(this, VoiceConfig.KEY_RESOURCE, resources[it].first)
                rebuild()
            },
            ui.input(R.string.voice_key, config.keyHint ?: getString(R.string.cloud_key_empty), "", secret = true) {
                if (it.isNotEmpty()) VoiceConfig.saveKey(this, it)
                rebuild()
            },
            pills(config),
        )
        return rows
    }

    /** 测试连接，填过密钥时多一个清除密钥。 */
    private fun pills(config: VoiceConfig): View {
        val labels = listOfNotNull(
            getString(if (testing) R.string.cloud_testing else R.string.cloud_test),
            getString(R.string.cloud_clear_key).takeIf { config.keyHint != null },
        )
        return ui.pills(labels, labels.indices.map { it != 0 || !testing }) {
            if (it == 0) {
                testConnection(config)
            } else {
                VoiceConfig.clearKey(this)
                Notice.show(this, ui, getString(R.string.key_cleared), Notice.Kind.OK)
                rebuild()
            }
        }
    }

    /** 测试连接要等网络（识别半秒静音），放后台线程；回来再重画这一页。 */
    private fun testConnection(config: VoiceConfig) {
        if (testing) return
        if (!config.ready) {
            Notice.show(this, ui, getString(R.string.voice_unavailable), Notice.Kind.FAIL)
            return
        }
        testing = true
        rebuild()
        val settings = config.toJson()
        thread(name = "qingjian-voice-test") {
            val outcome = runCatching { JSONObject(Native.voiceTest(settings) ?: "{}") }.getOrNull()
            val message = outcome?.optString("message")?.takeIf { it.isNotEmpty() } ?: getString(R.string.test_failed)
            val ok = outcome?.optBoolean("ok") == true
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                testing = false
                if (PrivacyMode.active) {
                    rebuild()
                    return@runOnUiThread
                }
                rebuild()
                Notice.show(this, ui, message, if (ok) Notice.Kind.OK else Notice.Kind.FAIL)
            }
        }
    }
}
