//! 按住空格后，只有滑到弧形操作区才能撤回或执行回车动作。

package app.qingjian.inputmethod.panel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoicePadsTest {
    @Test fun targetsMatchLabelsAndLeaveNeutralSpace() {
        for ((w, h) in listOf(360f to 286f, 250f to 394f, 840f to 205f, 1440f to 1112f)) {
            val pads = VoicePads(w, h)
            for (sign in listOf(-1, 1)) {
                val x = pads.center + sign * pads.labelOffset
                assertTrue(pads.contains(x, pads.labelY))
                assertFalse(pads.contains(x, h * 0.9f))
                assertFalse(pads.contains(x, h * 0.25f))
            }
            for (i in 0..100) {
                assertFalse(pads.contains(pads.center, h * i / 100))
                assertFalse(pads.contains(w * i / 100, h * 0.87f))
            }
        }
    }

    @Test fun draggingBackFromSendDisarmsIt() {
        val pads = VoicePads(380f, 286f)
        assertTrue(pads.contains(268f, 181f))
        assertFalse(pads.contains(223f, 241f))
        assertTrue(pads.contains(122f, 186f))
        assertFalse(pads.contains(190f, 257f))
    }
}
