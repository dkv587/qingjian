//! 混排间距和差异标记共享原字符串的 UTF-16 位置。

package app.qingjian.inputmethod.candidates

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class MixedLabelTest {
    @Test fun addsOnlyMissingBoundaries() {
        assertEquals("请用\u200AChatGPT\u200A写代码", candidateLabel("请用ChatGPT写代码"))
        assertEquals("第\u200A12\u200A版", candidateLabel("第12版"))
        assertEquals("𠀀\u200AA12", candidateLabel("𠀀A12"))
        for (raw in listOf("Wi-Fi 6", "微信 ID", "中文", "Email@example.com", "123.45", "第1️⃣个", "👨‍👩‍👧‍👦")) {
            assertSame(raw, candidateLabel(raw))
        }
    }

    @Test fun highlightsStayOnTheOriginalCharacter() {
        val raw = "中\u200A英ID号𠀀A"
        val label = candidateLabel(raw)
        for (i in raw.indices) {
            val start = labelOffset(raw, label, i)
            val end = labelOffset(raw, label, i + 1)
            assertEquals(raw[i], label.substring(start, end).last())
        }
        assertEquals(label.length, labelOffset(raw, label, raw.length))
    }
}
