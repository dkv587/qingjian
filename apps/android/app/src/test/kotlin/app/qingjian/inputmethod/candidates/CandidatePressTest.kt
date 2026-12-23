//! 选词保护覆盖按下、滑动、展开和拼音变化。

package app.qingjian.inputmethod.candidates

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidatePressTest {
    @Test
    fun selectionKeepsItsOriginalIndexUntilTheNextFrame() {
        val press = CandidatePress()
        assertTrue(press.allowPrediction(panelOpen = false))
        press.begin(2, protect = true)
        assertEquals(2, press.index)
        assertFalse(press.stale)
        assertFalse(press.allowPrediction(panelOpen = false))
        press.nextFrame()
        assertTrue(press.stale)
        assertEquals(-1, press.index)
        assertTrue(press.allowPrediction(panelOpen = false))
        press.begin(0, protect = true)
        assertFalse(press.stale)
        assertEquals(0, press.index)
    }

    @Test
    fun touchingEmptySpaceWhileScrollingKeepsTheListStable() {
        val press = CandidatePress()
        press.begin(-1, protect = true)
        assertFalse(press.allowPrediction(panelOpen = false))
        press.begin(-1, protect = false)
        assertFalse(press.allowPrediction(panelOpen = false))
        press.nextFrame()
        press.begin(-1, protect = false)
        assertTrue(press.allowPrediction(panelOpen = false))
    }

    @Test
    fun expandedPanelBlocksPredictionWithoutWaitingForATouch() {
        val press = CandidatePress()
        assertFalse(press.allowPrediction(panelOpen = true))
        press.nextFrame()
        assertFalse(press.allowPrediction(panelOpen = true))
        assertTrue(press.allowPrediction(panelOpen = false))
    }
}
