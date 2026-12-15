//! 同一份剪贴板的过期、替换、关闭和点击去重。

package app.qingjian.inputmethod.verification

import app.qingjian.inputmethod.core.store.PasteHint
import app.qingjian.inputmethod.core.store.PasteKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxTest {
    private val now = 1_800_000_000_000L

    private fun code(time: Long) = Suggestion(time, PasteHint(PasteKind.OTP, "123456"), true)
    private fun text(time: Long) = Suggestion(time, PasteHint(PasteKind.TEXT), false)

    @After fun clear() {
        Inbox.onChanged = null
        Inbox.clear()
    }

    @Test fun consumedClipboardDoesNotReappearOnRefocus() {
        val item = code(now - 10)
        Inbox.offer(item, now)
        Inbox.consume(item)
        Inbox.offer(item.copy(), now)
        assertNull(Inbox.current(now))
        Inbox.offer(code(now - 9), now)
        assertEquals(now - 9, Inbox.current(now)?.timestamp)
    }

    @Test fun expiredEntriesNeverShowAndReReadingDoesNotExtendExpiry() {
        Inbox.offer(code(now - 120_000), now)
        assertNull(Inbox.current(now))
        val original = text(now - 119_000)
        Inbox.offer(original, now)
        Inbox.offer(original.copy(), now + 999)
        assertSame(original, Inbox.current(now + 999))
        assertNull(Inbox.current(now + 1000))
    }

    @Test fun newCopyReplacesPreviousSuggestionAndOldClickCannotConsumeIt() {
        val previous = text(now - 8)
        Inbox.offer(previous, now)
        Inbox.offer(code(now - 7), now)
        Inbox.consume(previous)
        assertEquals("123456", Inbox.current(now)?.hint?.code)
        assertEquals(true, Inbox.current(now)?.masked)
        Inbox.clear()
        assertNull(Inbox.current(now))
    }

    @Test fun replacingWithExpiredOrInvalidCopyClearsPreviousSuggestion() {
        for (replacement in listOf(code(now - 120_000), text(0), text(now + 100), null)) {
            Inbox.offer(text(now - 6), now)
            Inbox.offer(replacement, now)
            assertNull(Inbox.current(now))
        }
    }

    @Test fun dismissedCopyStaysDismissedWhenReReadOrReclassified() {
        val item = text(now - 5)
        Inbox.offer(item, now)
        Inbox.consume(item)
        Inbox.clear()
        Inbox.offer(item.copy(), now)
        assertNull(Inbox.current(now))
        Inbox.offer(code(item.timestamp), now)
        assertNull(Inbox.current(now))
        Inbox.offer(text(now - 4), now)
        assertEquals(now - 4, Inbox.current(now)?.timestamp)
    }

    @Test fun otpAndSmartAreIndependentAndSensitiveTextIsNeverOffered() {
        assertTrue(code(now).enabled(codes = true, smart = false))
        assertFalse(code(now).enabled(codes = false, smart = true))
        assertTrue(text(now).enabled(codes = false, smart = true))
        assertFalse(text(now).enabled(codes = true, smart = false))
        assertFalse(text(now).copy(masked = true).enabled(codes = true, smart = true))
    }
}
