//! 候选条与横屏分栏只为文字候选描边，表情和空白保留系统绘制效果。

package app.qingjian.inputmethod.candidates

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateTypographyTest {
    @Test fun chineseAndMixedCandidates() {
        for (word in listOf("名字", "輸入法", "第1次", "AI助手", "𠀀")) {
            assertTrue(word, hasCandidateText(word))
        }
    }

    @Test fun completionsNumbersAndOtherScripts() {
        for (word in listOf("hello", "WiFi", "café", "123", "12:30", "3.14", "。", "±", "かな", "한글", "🙂OK", "A1️⃣")) {
            assertTrue(word, hasCandidateText(word))
        }
    }

    @Test fun blankAndEmojiOnlyCandidatesKeepTheirOriginalStyle() {
        for (word in listOf("", "　 ", "👨‍👩‍👧‍👦", "🇨🇳", "❤️", "1️⃣", "1⃣", "#️⃣", "👍🏽", "⌚", "⏰", "🙂 ❤️")) {
            assertFalse(word, hasCandidateText(word))
        }
    }
}
