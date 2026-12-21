package app.qingjian.inputmethod.keyboard

import app.qingjian.inputmethod.keyboard.layout.KeyboardLayout
import org.junit.Assert.*
import org.junit.Test

class DeleteDragTest {
    private val drag = DeleteDrag().apply { start(1, 300f, 200f) }

    @Test fun slideBackCancelsAndCannotBecomeClearAll() {
        assertNull(drag.move(280f, 200f, 2f))
        assertEquals(3, drag.move(214f, 200f, 2f))
        assertEquals(1, drag.move(270f, 200f, 2f))
        assertEquals(0, drag.move(300f, 100f, 2f))
        assertTrue(drag.dragging)
        drag.reset()
        assertFalse(drag.dragging)
        assertNull(drag.move(200f, 200f, 2f))
    }

    @Test fun verticalGestureNeverBecomesRangeDelete() {
        assertNull(drag.move(290f, 170f, 2f))
        assertNull(drag.move(160f, 160f, 2f))
        assertFalse(drag.dragging)
    }

    @Test fun quickMarksPreserveOrderAndRejectDuplicatesAcrossWidths() {
        assertEquals(KeyboardLayout.DEFAULT_MARKS, KeyboardLayout.normalizeMarks(""))
        assertEquals("？。…🍋", KeyboardLayout.normalizeMarks("?.…🍋"))
        assertEquals(listOf("?", ".", "…", "🍋"), KeyboardLayout.sidePunctuation(false, "？。…🍋"))
        assertNull(KeyboardLayout.normalizeMarks("?？"))
        assertNull(KeyboardLayout.normalizeMarks("，a"))
        assertNull(KeyboardLayout.normalizeMarks("!@#$%^&*()_+-"))
    }
}
