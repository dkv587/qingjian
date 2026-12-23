//! 区分正常结束与撤销，并覆盖音频满队列时的结束标记。

package app.qingjian.inputmethod.voice

import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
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

    @Test fun firstFrameDoesNotWaitForABatchAndShortTailIsNotPadded() {
        val queue = SpeechQueue()
        queue.offer(shortArrayOf(Short.MIN_VALUE, 0, 16384))
        val read = FutureTask { queue.takeWaveform() }
        Thread(read).apply { isDaemon = true }.start()
        assertArrayEquals(floatArrayOf(-1f, 0f, 0.5f), read.get(1, TimeUnit.SECONDS), 0f)
        queue.offer(shortArrayOf(1, 2))
        queue.offer(shortArrayOf(3))
        queue.finish()
        assertArrayEquals(FloatArray(3) { (it + 1) / 32768f }, queue.takeWaveform(), 0f)
        assertNull(queue.takeWaveform())
    }

    @Test fun streamingBatchesPreserveAllSamplesAndReuseTheBuffer() {
        val queue = SpeechQueue()
        repeat(250) { index ->
            assertTrue(queue.offer(ShortArray(Microphone.CHUNK) { (index * Microphone.CHUNK + it).toShort() }))
        }
        queue.finish()
        var offset = 0
        var count = 0
        var previous: FloatArray? = null
        while (true) {
            val batch = queue.takeWaveform() ?: break
            if (previous?.size == batch.size) assertTrue(batch === previous)
            previous = batch
            for (sample in batch) assertEquals((offset++).toShort() / 32768f, sample, 0f)
            count++
        }
        assertEquals(250 * Microphone.CHUNK, offset)
        assertEquals(63, count)
    }

    @Test fun sentenceUsesExactLengthWithoutRetainingThePreviousSegment() {
        val samples = SpeechSamples()
        samples.add(ShortArray(80) { 16384 })
        repeat(999) { samples.add(ShortArray(Microphone.CHUNK)) }
        samples.add(ShortArray(240) { -16384 })
        val segment = samples.drain()
        assertEquals(20 * Microphone.SAMPLE_RATE, segment.size)
        assertEquals(0.5f, segment.first(), 0f)
        assertEquals(-0.5f, segment.last(), 0f)
        assertEquals(0, samples.size)
        samples.add(shortArrayOf(8192))
        assertArrayEquals(floatArrayOf(0.25f), samples.drain(), 0f)
    }

    @Test fun cancellationDiscardsBacklogAndWakesStreamingDecoder() {
        val queue = SpeechQueue()
        repeat(10) { queue.offer(shortArrayOf(7)) }
        queue.takeWaveform()
        queue.cancel()
        assertNull(queue.takeWaveform())
        val empty = SpeechQueue()
        val read = FutureTask { empty.takeWaveform() }
        Thread(read).apply { isDaemon = true }.start()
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

    @Test fun tokenBoundariesKeepSupplementaryCharactersAndSpacing() {
        assertEquals("𠀀简，OK", OfflineRecognizer.joinTokens("𠀀  简 ， OK"))
        assertEquals(" A  B 中文 ", OfflineRecognizer.joinTokens(" A  B 中 文 "))
        assertEquals("  ", OfflineRecognizer.joinTokens("  "))
    }

    @Test fun levelWorksForSilentAndPartialFrames() {
        assertEquals(0f, Microphone.level(ShortArray(320)), 0f)
        assertEquals(1f, Microphone.level(shortArrayOf(Short.MIN_VALUE)), 0f)
        assertTrue(Microphone.level(shortArrayOf(500, -500)) in 0.1f..0.9f)
    }
}
