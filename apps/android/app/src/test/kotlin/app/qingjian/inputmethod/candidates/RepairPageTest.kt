//! 九键纠错翻页只改变可见行，不改变结果顺序或选词下标。

package app.qingjian.inputmethod.candidates

import app.qingjian.inputmethod.candidates.grid.RepairPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RepairPageTest {
    private val words = listOf("甲", "乙", "丙", "丁", "戊", "己")

    @Test fun shortListsNeverPage() {
        for (size in 0..3) {
            val page = RepairPage(words.take(size))
            assertFalse(page.hasMore)
            assertSame(page, page.turn())
            assertNull(page.index(size))
        }
    }

    @Test fun lastPageDoesNotSelectEmptyRows() {
        for (size in 4..6) {
            val first = RepairPage(words.take(size))
            assertTrue(first.hasMore)
            assertEquals(words.take(3), first.rows)
            val last = first.turn()
            assertTrue(last.second)
            assertEquals(words.subList(3, size), last.rows)
            for (i in last.rows.indices) assertEquals(i + 3, last.index(i))
            assertNull(last.index(-1))
            assertNull(last.index(size - 3))
            val back = last.turn()
            assertFalse(back.second)
            assertEquals(first.rows, back.rows)
            assertEquals(0, back.index(0))
        }
    }
}
