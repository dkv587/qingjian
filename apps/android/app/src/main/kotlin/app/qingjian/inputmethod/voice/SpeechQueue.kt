//! 五秒音频积压上限，额外预留结束标记的位置。取消唤醒正在等音频的解码线程。

package app.qingjian.inputmethod.voice

import java.util.concurrent.ArrayBlockingQueue

internal class SpeechQueue {
    private val frames = ArrayBlockingQueue<ShortArray>(5 * Microphone.SAMPLE_RATE / Microphone.CHUNK + 1)
    private val end = ShortArray(0)
    @Volatile var cancelled = false
        private set
    private var finished = false

    @Synchronized fun offer(samples: ShortArray): Boolean {
        if (finished) return true
        require(samples.isNotEmpty())
        return frames.remainingCapacity() > 1 && frames.offer(samples)
    }

    @Synchronized fun finish() {
        if (finished) return
        finished = true
        frames.add(end)
    }

    @Synchronized fun cancel() {
        cancelled = true
        finished = true
        frames.clear()
        frames.add(end)
    }

    fun take(): ShortArray? = frames.take().takeUnless { cancelled || it === end }
}
