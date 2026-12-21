//! 换字只更新预览，未选、改位置或取消都不沿用旧下标。
package app.qingjian.inputmethod.candidates

import app.qingjian.inputmethod.candidates.grid.SentenceEdit
import app.qingjian.inputmethod.core.frame.RepairResults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SentenceEditTest {
    private val edit = SentenceEdit(RepairResults(emptyList(), "我去件", listOf(
        emptyList(), listOf("我取件", "我趣件"), listOf("我去见"),
    )))

    @Test fun previewAndCancel() {
        edit.focus(1)
        assertEquals(-1, edit.selected)
        edit.pick(1)
        assertEquals("我趣件", edit.preview)
        edit.pick(0)
        assertEquals("我取件", edit.preview)
        edit.cancel()
        assertFalse(edit.active)
        assertEquals(-1, edit.selected)
        assertEquals("我去件", edit.preview)
    }

    @Test fun movingToAnotherCharacterPreservesEarlierChanges() {
        edit.focus(1)
        edit.pick(0)
        edit.focus(0)
        edit.pick(0)
        assertEquals(-1, edit.selected)
        assertEquals("我取件", edit.preview)
        edit.focus(2)
        edit.pick(0)
        assertEquals("我取见", edit.preview)
        assertEquals(listOf(-1, 0, 0), edit.indices().toList())
        edit.focus(1)
        edit.pick(0)
        assertEquals("我去见", edit.preview)
        edit.cancel()
        assertFalse(edit.changed)
    }

    @Test fun positionsAreUnicodeCodePoints() {
        assertEquals("𠮷", edit.character("我𠮷件", 1))
        assertEquals("件", edit.character("我𠮷件", 2))
    }
}
