//! 上屏联想和通讯录详情显示关闭按钮，组句与独立补全保留展开入口。

package app.qingjian.inputmethod.candidates

import app.qingjian.inputmethod.core.frame.Candidate
import org.junit.Assert.assertEquals
import org.junit.Test

class StripActionTest {
    private val word = Candidate("神龙", emptyList())
    private val next = Candidate("摆尾", emptyList(), followUp = true)

    @Test fun followUpsCanBeDismissedAfterEachSelection() {
        assertEquals(StripAction.DISMISS, listOf(next).stripAction(false, false))
        assertEquals(StripAction.DISMISS, listOf(next, next.copy(text = "见首")).stripAction(false, false))
    }

    @Test fun contactDetailsCanBeDismissedWithoutChangingNameSelection() {
        val name = word.copy(contact = true)
        val phone = word.copy(text = "10086", contactDetail = true)
        val email = word.copy(text = "test@example.com", contactDetail = true)
        assertEquals(StripAction.EXPAND, listOf(name).stripAction(true, false))
        assertEquals(StripAction.DISMISS, listOf(phone, email, next).stripAction(false, false))
        assertEquals(StripAction.DISMISS, listOf(email).stripAction(false, false))
        assertEquals(StripAction.NONE, listOf(phone).stripAction(false, true))
        assertEquals(StripAction.EXPAND, listOf(phone.copy(contactDetail = false)).stripAction(false, false))
    }

    @Test fun compositionAndOtherCompletionsStillExpand() {
        assertEquals(StripAction.EXPAND, listOf(word).stripAction(true, false))
        assertEquals(StripAction.EXPAND, listOf(next).stripAction(true, false))
        assertEquals(StripAction.EXPAND, listOf(word.copy(text = "hello")).stripAction(false, false))
        assertEquals(StripAction.EXPAND, listOf(word.copy(text = "gmail.com"), next).stripAction(false, false))
    }

    @Test fun toolbarUndoAndSideSuggestionsHaveNoStripAction() {
        assertEquals(StripAction.NONE, emptyList<Candidate>().stripAction(false, false))
        assertEquals(StripAction.NONE, listOf(word.copy(undo = true)).stripAction(false, false))
        assertEquals(StripAction.NONE, listOf(next).stripAction(false, true))
    }
}
