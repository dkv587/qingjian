//! 联想高亮不影响同一候选条上的其他类型。

package app.qingjian.inputmethod.candidates

import app.qingjian.inputmethod.core.frame.Candidate
import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultHighlightTest {
    private val word = Candidate("一起", emptyList())
    private val followUp = word.copy(followUp = true)

    @Test fun onlyFollowUpsRespectTheSwitch() {
        val suggestions = listOf(followUp, followUp.copy(text = "去"))
        assertEquals(-1, suggestions.defaultHighlight(false))
        assertEquals(0, suggestions.defaultHighlight(true))
        assertEquals(-1, listOf(followUp).defaultHighlight(false))
    }

    @Test fun normalCandidatesAndMixedCompletionsKeepTheirHighlight() {
        for (enabled in listOf(false, true)) {
            assertEquals(-1, emptyList<Candidate>().defaultHighlight(enabled))
            assertEquals(0, listOf(word).defaultHighlight(enabled))
            assertEquals(0, listOf(word.copy(text = "gmail.com"), followUp).defaultHighlight(enabled))
        }
    }
}
