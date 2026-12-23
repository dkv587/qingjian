//! 只有支持发送动作的输入框才允许长按换行。

package app.qingjian.inputmethod.keyboard

import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SendHoldTest {
    @Test
    fun respectsEditorActionAndFlags() {
        assertTrue(SendHold.supports(EditorInfo.IME_ACTION_SEND))
        assertTrue(SendHold.supports(EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI))
        assertFalse(SendHold.supports(EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_ENTER_ACTION))
        for (action in listOf(
            EditorInfo.IME_ACTION_UNSPECIFIED, EditorInfo.IME_ACTION_NONE, EditorInfo.IME_ACTION_GO,
            EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_PREVIOUS,
            EditorInfo.IME_ACTION_DONE
        )) assertFalse(SendHold.supports(action))
    }

    @Test
    fun eventTimesDecideEvenIfTheTimerHasNotRun() {
        val hold = SendHold()
        hold.start(0, 3000L)
        assertFalse(hold.longEnough(3399L))
        assertTrue(hold.longEnough(3400L))
        assertTrue(hold.longEnough(4200L))
    }

    @Test
    fun aCancelledGestureCannotAffectTheNextTap() {
        val hold = SendHold()
        hold.start(1, 100L)
        hold.reset()
        assertFalse(hold.longEnough(900L))
        hold.start(1, 1000L)
        assertFalse(hold.longEnough(1100L))
    }
}
