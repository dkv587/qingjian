package app.qingjian.inputmethod.settings.page

import android.view.View
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.core.Native
import app.qingjian.inputmethod.settings.PrivacyMode
import app.qingjian.inputmethod.settings.widget.Notice
import app.qingjian.inputmethod.voice.VoiceConfig
import app.qingjian.inputmethod.voice.VoiceRoute
import kotlin.concurrent.thread
import org.json.JSONObject

/** 语音识别二级页：识别服务、计费方式、API Key（Keystore 加密存），测试连接与清除密钥。与键盘设置里的「云端大模型」分开存。 */
class VoiceSettingsActivity : PageActivity() {
    override val title = R.string.page_voice

    private var testing = false

    override fun content(): List<View> {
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
            VoiceRoute.LOCAL -> R.string.voice_local_note
            VoiceRoute.PAUSED -> R.string.voice_cloud_paused
            VoiceRoute.CLOUD -> {
                rows += volcengineRows(VoiceConfig.load(this))
                R.string.voice_note
            }
            VoiceRoute.OFF -> R.string.voice_local_setup
        }
        return listOf(ui.group(null, rows, getString(note)))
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
