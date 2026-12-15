//! 离线、隐私和既有云端设置的组合。选择结果不受网络状态或密钥影响。

package app.qingjian.inputmethod.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceRouteTest {
    @Test fun localStaysLocal() {
        for (privacy in listOf(true, false)) {
            assertEquals(VoiceRoute.LOCAL, VoiceRoute.select("local", privacy))
        }
    }

    @Test fun privacyPausesCloud() {
        assertEquals(VoiceRoute.PAUSED, VoiceRoute.select("volcengine", true))
        assertEquals(VoiceRoute.CLOUD, VoiceRoute.select("volcengine", false))
    }

    @Test fun invalidSettingsNeverStartRecording() {
        for (provider in listOf("", "none", "unknown")) {
            for (privacy in listOf(true, false)) {
                assertEquals(VoiceRoute.OFF, VoiceRoute.select(provider, privacy))
            }
        }
    }
}
