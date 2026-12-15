//! 麦克风入口、云端配置和设置页共用的选择规则。未知配置按关闭处理。

package app.qingjian.inputmethod.voice

internal enum class VoiceRoute {
    OFF, LOCAL, CLOUD, PAUSED;

    companion object {
        fun select(provider: String, privacy: Boolean): VoiceRoute = when (provider) {
            VoiceConfig.PROVIDER_LOCAL -> LOCAL
            VoiceConfig.PROVIDER_VOLCENGINE -> if (privacy) PAUSED else CLOUD
            else -> OFF
        }
    }
}
