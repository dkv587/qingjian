//! 录音计时和纠错提示的显示边界。

package app.qingjian.inputmethod.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceFeedbackTest {
    @Test fun durationStartsAtZeroAndKeepsCountingAcrossMinutes() {
        assertEquals("00:00", VoiceFeedback.duration(0))
        assertEquals("01:00", VoiceFeedback.duration(60))
        assertEquals("12:34", VoiceFeedback.duration(754))
    }

    @Test fun showsShortCorrectionWithoutRepeatingTheSentence() {
        assertEquals("清减 → 青简", VoiceFeedback.change("打开清减。", "打开青简。"))
        assertEquals("在说 → 再说", VoiceFeedback.change("在说", "再说"))
        assertEquals("天见 → 天再见", VoiceFeedback.change("明天见", "明天再见"))
        assertNull(VoiceFeedback.change("相同", "相同"))
        assertNull(VoiceFeedback.change("甲123乙", "丙123丁"))
        assertNull(VoiceFeedback.change("清减还有很长的一段话在说", "青简还有很长的一段话再说"))
    }
}
