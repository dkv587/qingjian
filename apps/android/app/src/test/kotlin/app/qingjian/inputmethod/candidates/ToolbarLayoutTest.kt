//! 核对工具栏的点击、留白和左右滑动范围。

package app.qingjian.inputmethod.candidates

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ToolbarLayoutTest {
    @Test fun sparseToolsStayBesideHideAndLeaveBlankSpaceInert() {
        val row = ToolbarLayout(360, 1f, 62f, 2)
        assertEquals(275f, row.center(1, 0f), 0.01f)
        assertNull(row.indexAt(150f, 0f))
        assertEquals(0, row.indexAt(row.center(0, 0f), 0f))
        assertEquals(0f, row.maxOffset, 0f)
        assertNull(ToolbarLayout(360, 1f, 62f, 0).indexAt(180f, 0f))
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
        assertEquals(0f, row.snapped(22f), 0.01f)
        assertEquals(47.2f, row.snapped(25f), 0.01f)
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
