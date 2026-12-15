//! 九键和 26 键的版式分流、角标间隔与高度缩放回归。

package app.qingjian.inputmethod.keyboard.layout

import app.qingjian.inputmethod.core.store.ShuangpinKeycap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LetterKeyStyleTest {
    @Test fun specializedLayoutsKeepTheirLegends() {
        assertEquals(LetterKeyStyle.NINE, LetterKeyStyle.of(KeyboardLayout.nineKey("符号")))
        for (chinese in listOf(true, false)) {
            assertEquals(LetterKeyStyle.QWERTY, LetterKeyStyle.of(KeyboardLayout.qwerty(chinese)))
        }
        val caps = mapOf('z' to ShuangpinKeycap("", "ei"))
        assertNull(LetterKeyStyle.of(KeyboardLayout.shuangpin(caps, "xiaohe")))
        assertNull(LetterKeyStyle.of(KeyboardLayout.fourteenKey()))
        assertNull(LetterKeyStyle.of(KeyboardLayout.numbers()))
        assertTrue(KeyboardLayout.qwerty(chinese = false).last().first() is Key.Symbols)
    }

    @Test fun standardLettersAndHintsHaveSeparateCenters() {
        val nine = LetterKeyStyle.NINE
        val full = LetterKeyStyle.QWERTY
        assertEquals(24f, nine.mainCenter(1f, 1f, 48f), 0.01f)
        assertEquals(25.2f, full.mainCenter(1f, 1f, 45f), 0.01f)
        assertEquals(9.5f, full.hintSize(1f, 45f), 0.01f)
        assertTrue(nine.mainSize(1f, 1f, 48f, true) < nine.mainSize(1f, 1f, 48f, false))
    }

    @Test fun shortKeysReserveSpaceForHintsEvenAtLargestScale() {
        for (style in LetterKeyStyle.entries) {
            for (percent in listOf(70, 85, 100, 150)) {
                val h = 54f * percent / 100 - 4 - 2 * style.insetDp
                val hintBottom = style.hintCenter(h) + style.hintSize(1f, h) / 2
                for (scale in listOf(0.88f, 1f, 1.15f, 1.3f)) {
                    val cy = style.mainCenter(1f, scale, h)
                    val size = style.mainSize(1f, scale, h, false)
                    assertTrue(cy - 0.4f * size >= hintBottom + 1.49f)
                    assertTrue(cy + 0.6f * size < h)
                }
            }
        }
    }
}
