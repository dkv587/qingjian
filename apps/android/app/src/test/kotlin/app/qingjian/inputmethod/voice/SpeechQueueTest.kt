//! 区分正常结束与撤销，并覆盖音频满队列时的结束标记。

package app.qingjian.inputmethod.voice

import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechQueueTest {
    @Test fun twentyMsFramesReserveSpaceForEnd() {
        val queue = SpeechQueue()
        assertEquals(320, Microphone.CHUNK)
        repeat(250) { assertTrue(queue.offer(shortArrayOf(it.toShort()))) }
        assertFalse(queue.offer(shortArrayOf(250)))
        queue.finish()
        queue.finish()
        queue.offer(shortArrayOf(999))
        repeat(250) { assertEquals(it, queue.take()!!.single().toInt()) }
        assertNull(queue.take())
    }

    @Test fun cancellingDropsPendingFramesAndWakesDecoder() {
        val queued = SpeechQueue()
        queued.offer(shortArrayOf(1))
        queued.finish()
        queued.cancel()
        assertNull(queued.take())
        val empty = SpeechQueue()
        val read = FutureTask { empty.take() }
        Thread(read).start()
        empty.cancel()
        assertNull(read.get(1, TimeUnit.SECONDS))
    }

    @Test fun tokenBoundariesDoNotBreakEnglishWords() {
        assertEquals("明天开会 New York", OfflineRecognizer.joinTokens("明 天 开 会 New York"))
        assertEquals("青简", OfflineRecognizer.joinTokens("青  简"))
        assertEquals("offline speech", OfflineRecognizer.joinTokens("offline speech"))
    }

    @Test fun punctuatedTokensStayOutOfPreview() {
        val text = OfflineRecognizer.joinTokens("明 天 ， 上 午 见 ！")
        assertEquals("明天，上午见！", text)
        assertEquals("明天上午见", OfflineRecognizer.preview(text))
        assertEquals("Hello, New York!", OfflineRecognizer.joinTokens("Hello , New York !"))
    }

    @Test fun pauseHintsRequireAlignedChineseCharacters() {
        val times = floatArrayOf(0f, 0.2f, 1f, 2.3f)
        assertEquals("明天\t再\n见", OfflineRecognizer.withPauses("明天再见", times))
        assertEquals("明天见", OfflineRecognizer.withPauses("明天见", times))
        assertEquals("明天OK", OfflineRecognizer.withPauses("明天OK", times))
    }

    @Test fun defaultChatFormatting() {
        assertEquals(
            listOf(DictationOption.PUNCTUATION, DictationOption.NUMBERS, DictationOption.DATES),
            DictationOption.entries.filter { it.default },
        )
        assertEquals(4, SpeechPack.entries.map { it.sha256 }.distinct().size)
    }

    @Test fun levelWorksForSilentAndPartialFrames() {
        assertEquals(0f, Microphone.level(ShortArray(320)), 0f)
        assertEquals(1f, Microphone.level(shortArrayOf(Short.MIN_VALUE)), 0f)
        assertTrue(Microphone.level(shortArrayOf(500, -500)) in 0.1f..0.9f)
    }
}
