//! 中文字形调整覆盖扩展汉字，保留英文、数字和表情。

package app.qingjian.inputmethod.candidates

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateTypographyTest {
    @Test fun chineseAndMixedCandidates() {
        for (word in listOf("名字", "輸入法", "第1次", "AI助手", "𠀀")) {
            assertTrue(word, containsHan(word))
        }
    }

    @Test fun otherCandidatesKeepTheirOriginalStyle() {
        for (word in listOf("", "hello", "123", "。", "👨‍👩‍👧‍👦", "🇨🇳", "❤️", "1️⃣")) {
            assertFalse(word, containsHan(word))
        }
    }
}
