//! 核对工具栏的点击、留白和左右滑动范围。

package app.qingjian.inputmethod.candidates

import app.qingjian.inputmethod.keyboard.hand.HandMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ToolbarLayoutTest {
    @Test fun sparseToolsStayBesideHideAndLeaveBlankSpaceInert() {
        val row = ToolbarLayout(360, 1f, 62f, 2)
        assertEquals(287f, row.center(1, 0f), 0.01f)
        assertEquals(42f, row.center(1, 0f) - row.center(0, 0f), 0.01f)
        assertNull(row.indexAt(150f, 0f))
        assertEquals(0, row.indexAt(row.center(0, 0f), 0f))
        assertEquals(0f, row.maxOffset, 0f)
        assertNull(ToolbarLayout(360, 1f, 62f, 0).indexAt(180f, 0f))
    }

    @Test fun standardAndRightStayBesideHideEvenWhenScrolling() {
        for (width in listOf(360, 720)) {
            for (mode in listOf(HandMode.STANDARD, HandMode.RIGHT)) {
                val row = ToolbarLayout(width, 1f, 62f, 8, mode)
                assertEquals(32f, row.diameter, 0f)
                assertEquals(42f, row.center(1, 0f) - row.center(0, 0f), 0.01f)
                assertEquals(width - 31f - 42f, row.center(4, 0f), 0.01f)
                assertEquals(width - 31f - 42f, row.center(7, row.maxOffset), 0.01f)
                assertNull(row.indexAt(row.center(5, 0f), 0f))
                assertNull(row.indexAt(row.center(2, row.maxOffset), row.maxOffset))
            }
        }
    }

    @Test fun switchingHandsMirrorsPlacementButKeepsToolOrder() {
        for (width in listOf(252, 281, 360, 720)) {
            for (count in listOf(1, 2, 5, 8)) {
                val left = ToolbarLayout(width, 1f, 62f, count, HandMode.LEFT)
                val right = ToolbarLayout(width, 1f, 62f, count, HandMode.RIGHT)
                assertEquals(width - right.right, left.left, 0.01f)
                assertEquals(width - right.left, left.right, 0.01f)
                assertEquals(0, left.indexAt(left.left, 0f))
                assertEquals(count - 1, right.indexAt(right.right - 1f, right.maxOffset))
                assertNull(left.indexAt(31f, 0f))
                assertNull(right.indexAt(width - 31f, 0f))
                assertNull(left.indexAt(left.right + 1f, 0f))
                assertNull(right.indexAt(right.left - 1f, 0f))
            }
        }
    }

    @Test fun toolCentersAndTouchTargetsAgreeAfterScrolling() {
        for (width in listOf(240, 320, 360, 720)) {
            val row = ToolbarLayout(width, 1f, 62f, 8)
            for (offset in listOf(0f, row.maxOffset / 2, row.maxOffset)) {
                assertNull(row.indexAt(row.left - 1f, offset))
                assertNull(row.indexAt(row.right, offset))
                for (i in 0..7) {
                    val x = row.center(i, offset)
                    if (x >= row.left && x < row.right) assertEquals(i, row.indexAt(x, offset))
                }
            }
            assertEquals(7, row.indexAt(row.right - 1, row.maxOffset))
        }
    }

    @Test fun partialSwipesSettleOnWholeButtons() {
        val row = ToolbarLayout(360, 1f, 62f, 8)
        assertEquals(0f, row.snapped(20f), 0.01f)
        assertEquals(42f, row.snapped(22f), 0.01f)
        assertEquals(row.maxOffset, row.snapped(400f), 0.01f)
        assertEquals(0f, ToolbarLayout(0, 1f, 62f, 8).snapped(1f), 0f)
    }

    @Test fun narrowWindowsCanScrollWithoutShrinkingButtons() {
        val regular = ToolbarLayout(1440, 4f, 248f, 5)
        assertEquals(0f, regular.maxOffset, 0f)
        val narrow = ToolbarLayout(960, 4f, 248f, 5)
        assertEquals(128f, narrow.diameter, 0f)
        assertEquals(2, narrow.indexAt(narrow.right - 1, 0f))
        assertEquals(4, narrow.indexAt(narrow.right - 1, narrow.maxOffset))
    }
}
