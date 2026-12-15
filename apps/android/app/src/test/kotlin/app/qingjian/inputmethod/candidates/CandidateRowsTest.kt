//! 展开面板的跨格、退格避让和筛选后的上屏下标。

package app.qingjian.inputmethod.candidates

import app.qingjian.inputmethod.candidates.grid.CandidateCell
import app.qingjian.inputmethod.candidates.grid.CandidateRows
import org.junit.Assert.assertEquals
import org.junit.Test

class CandidateRowsTest {
    @Test fun firstPageReservesBackspace() {
        val page = CandidateRows(List(24) { 20f }, 5, 5, 54f)
        assertEquals(CandidateCell(23, 4, 3, 1), page.cells.last())
        assertEquals(0, page.scrollRows)
        val more = CandidateRows(List(25) { 20f }, 5, 5, 54f)
        assertEquals(CandidateCell(24, 5, 0, 1), more.cells.last())
        assertEquals(1, more.scrollRows)
    }

    @Test fun wideWordCanScrollClearOfDeleteOnNarrowScreen() {
        val page = CandidateRows(listOf(12f, 60f, 40f, 90f, 500f), 4, 2, 40f)
        assertEquals(CandidateCell(3, 1, 0, 3), page.cells[3])
        assertEquals(CandidateCell(4, 2, 0, 4), page.cells.last())
        assertEquals(2, page.scrollRows)
    }

    @Test fun multipleStrokesKeepOriginalIndices() {
        val codes = listOf("pspzzpn", "", "nphzpn", "nphzpnnzn")
        fun matches(prefix: String) =
            CandidateRows(List(4) { 20f }, 5, 5, 54f, codes, prefix).cells.map { it.index }
        assertEquals(listOf(2, 3), matches("np"))
        assertEquals(listOf(3), matches("nphzpnn"))
        assertEquals(emptyList<Int>(), matches("h"))
        assertEquals(listOf(0, 1, 2, 3), matches(""))
    }
}
