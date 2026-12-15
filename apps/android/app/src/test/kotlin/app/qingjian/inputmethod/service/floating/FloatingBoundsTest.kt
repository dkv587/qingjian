package app.qingjian.inputmethod.service.floating

import app.qingjian.inputmethod.settings.FloatingKeyboard
import app.qingjian.inputmethod.settings.FloatingKeyboard.Placement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingBoundsTest {
    private val area = FloatingBounds(1300f, 2100f, 3f, 0.85f)
    private val start = Placement(0.5f, 0.6f, 300f)

    @Test fun moveUsesScreenPixelsAndClampsAtEdges() {
        val moved = area.drag(start, -70f, 115f, 0)
        assertEquals(area.left(start) - 70, area.left(moved), 0.01f)
        assertEquals(area.top(start) + 115, area.top(moved), 0.01f)
        assertEquals(Placement(0f, 1f, 300f), area.drag(start, -5000f, 5000f, 0))
    }

    @Test fun bothCornersKeepTheOppositeEdgeInPlace() {
        for (sign in listOf(-1, 1)) {
            val resized = area.drag(start, sign * 90f, 76.5f, sign)
            assertEquals(330f, resized.widthDp, 0.01f)
            assertEquals(area.top(start), area.top(resized), 0.01f)
            val anchor = area.left(start) - if (sign < 0) 90f else 0f
            assertEquals(anchor, area.left(resized), 0.01f)
        }
    }

    @Test fun smallWindowsLimitSizeWithoutChangingSavedWidthOnMove() {
        val small = FloatingBounds(500f, 340f, 3f, 0.85f)
        val moved = small.drag(start, 200f, 900f, 0)
        assertEquals(400f, small.pixels(moved), 0.01f)
        assertEquals(300f, moved.widthDp, 0.01f)
        assertEquals(0f, small.top(moved), 0.01f)
        assertEquals(100f, small.left(moved), 0.01f)
        assertEquals(236f, area.drag(start, -9999f, 0f, 1).widthDp, 0.01f)
    }

    @Test fun orientationAndAppAreIndependentOfTheMainSwitch() {
        val config = FloatingKeyboard(true, 0, FloatingKeyboard.Size.MEDIUM, false, setOf("new", "old"), setOf("old"))
        assertTrue(config.applies("old", true))
        assertFalse(config.applies("old", false))
        for (landscape in listOf(true, false)) {
            assertTrue(config.applies("new", landscape))
            assertFalse(config.applies("other", landscape))
            assertFalse(config.copy(enabled = false).applies("new", landscape))
        }
    }
}
