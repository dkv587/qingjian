//! 四列卡片、独立圆点和双向翻页的触摸边界。

package app.qingjian.inputmethod.panel.toolbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolboxLayoutTest {
    @Test fun cardsAndDotsDoNotOverlap() {
        for ((w, h) in listOf(360f to 278f, 240f to 185f, 810f to 214f, 1440f to 1136f)) {
            val dp = if (w == 1440f) 4f else 1f
            val grid = ToolboxLayout(w, h, 62f * dp, dp)
            for (i in 0..7) {
                assertEquals(i, grid.indexAt(grid.centerX(i), grid.centerY(i)))
                assertTrue(grid.centerX(i) - grid.size / 2 >= 0 && grid.centerX(i) + grid.size / 2 <= w)
                assertTrue(grid.centerY(i) - grid.size / 2 >= 62f * dp)
                assertTrue(grid.centerY(i) + grid.size / 2 < grid.dotsY)
            }
            assertNull(grid.indexAt(w / 2, grid.centerY(0)))
            assertNull(grid.indexAt(grid.centerX(0), 30f * dp))
            assertNull(grid.dotAt(0f, grid.dotsY))
            for (i in 0..2) {
                assertEquals(i, grid.dotAt(grid.dotX(i), grid.dotsY))
                assertNull(grid.indexAt(grid.dotX(i), grid.dotsY))
            }
        }
    }

    @Test fun releaseUsesDistanceOrFlingAndRespectsCancel() {
        val grid = ToolboxLayout(720f, 556f, 124f, 2f)
        assertEquals(0, grid.turn(-50f, -900f, false))
        assertEquals(1, grid.turn(-200f, 0f, false))
        assertEquals(-1, grid.turn(200f, 0f, false))
        assertEquals(-1, grid.turn(40f, 2200f, false))
        assertEquals(1, grid.turn(-40f, -2200f, false))
        assertEquals(0, grid.turn(-250f, -2300f, true))
        assertEquals(0, grid.turn(-250f, 2300f, false))
    }
}
