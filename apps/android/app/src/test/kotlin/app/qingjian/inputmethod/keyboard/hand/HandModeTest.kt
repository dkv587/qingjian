//! 单手模式的窗口宽度和历史设置兼容性。

package app.qingjian.inputmethod.keyboard.hand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HandModeTest {
    @Test fun standardKeepsFullWidthIncludingLegacyPreferences() {
        assertEquals(HandMode.STANDARD, HandMode.of(null))
        assertEquals(HandMode.STANDARD, HandMode.of("LEFT_THUMB"))
        assertEquals(1440, HandMode.STANDARD.boardWidth(1440, 4f, 70))
        for (mode in HandMode.entries) assertEquals(mode, HandMode.of(mode.name))
    }

    @Test fun bothSidesUseTheSameWidthAndProtectNarrowWindows() {
        for (mode in listOf(HandMode.LEFT, HandMode.RIGHT)) {
            assertEquals(1123, mode.boardWidth(1440, 4f, HandMode.DEFAULT))
            assertEquals(252, mode.boardWidth(320, 1f, 70))
            assertEquals(276, mode.boardWidth(320, 1f, 88))
            assertEquals(280, mode.boardWidth(280, 1f, 78))
            assertEquals(0, mode.boardWidth(0, 1f, 78))
        }
    }

    @Test fun widthIsMonotoneAndClamped() {
        for (mode in listOf(HandMode.LEFT, HandMode.RIGHT)) {
            val widths = (0..120).map { mode.boardWidth(1600, 4f, it) }
            assertTrue(widths.zipWithNext().all { (a, b) -> a <= b })
            assertEquals(1120, widths.first())
            assertEquals(1408, widths.last())
        }
    }
}
