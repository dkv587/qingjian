//! 横屏分栏的可用宽度、镜像换边及候选下标。

package app.qingjian.inputmethod.keyboard.landscape

import app.qingjian.inputmethod.candidates.grid.CandidateRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LandscapeLayoutTest {
    @Test fun swappingOnlyMirrorsThePanes() {
        for (px in listOf(516, 625, 747, 792, 1100)) {
            val right = LandscapeLayout(px, 1f, eligible = true, split = true, left = false)
            val left = LandscapeLayout(px, 1f, eligible = true, split = true, left = true)
            assertTrue(right.divided)
            assertEquals(right.keysX, left.wordsX)
            assertEquals(right.wordsX, left.keysX)
            assertEquals(right.pane, left.pane)
            assertTrue(right.keysX - right.wordsX - right.pane >= 48)
            assertEquals(px - right.edge, right.keysX + right.pane)
        }
    }

    @Test fun narrowAndDirectEditorsHaveNoSplitButton() {
        for (layout in listOf(
            LandscapeLayout(1031, 2f, true, true, true),
            LandscapeLayout(3168, 4f, false, true, false),
        )) {
            assertFalse(layout.canSplit)
            assertFalse(layout.divided)
            assertEquals(layout.width, layout.pane + layout.edge * 2)
        }
    }

    @Test fun fullWidthKeepsTheSwitchAndIgnoresTheSavedSide() {
        val full = LandscapeLayout(747, 1f, true, false, false)
        assertTrue(full.canSplit)
        assertFalse(full.divided)
        assertEquals(full.edge, full.keysX)
        assertEquals(full.width, full.pane + full.edge * 2)
    }

    @Test fun heightIsBoundedIndependentlyOfPortrait() {
        assertEquals(57, LandscapeLayout.heightPercent(280))
        assertEquals(67, LandscapeLayout.heightPercent(360))
        assertEquals(79, LandscapeLayout.heightPercent(768))
    }

    @Test fun fourRowsOfCommonWordsUseTheLastCell() {
        val grid = CandidateRows(List(24) { 40f }, 6, 4, 40f, reserveBackspace = false)
        assertEquals(0, grid.scrollRows)
        assertEquals(3, grid.cells.last().row)
        assertEquals(5, grid.cells.last().column)
    }

    @Test fun longWordsWrapAndKeepTheirEngineIndex() {
        val grid = CandidateRows(listOf(99f, 81f, 230f, 41f, 37f, 115f), 4, 4, 40f, reserveBackspace = false)
        assertEquals(1, grid.scrollRows)
        assertEquals(4, grid.cells[2].span)
        assertEquals((0..5).toList(), grid.cells.map { it.index })
    }
}
