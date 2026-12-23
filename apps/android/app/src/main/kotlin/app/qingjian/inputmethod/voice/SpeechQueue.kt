//! 五秒音频积压上限，额外预留结束标记的位置。取消唤醒正在等音频的解码线程。

package app.qingjian.inputmethod.voice

import java.util.concurrent.ArrayBlockingQueue

internal class SpeechQueue {
    private val frames = ArrayBlockingQueue<ShortArray>(5 * Microphone.SAMPLE_RATE / Microphone.CHUNK + 1)
    private val end = ShortArray(0)
    // 以下缓冲仅流式解码线程使用，同一会话内复用。
    private val batch = SpeechSamples()
    private var waveform = FloatArray(0)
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

    // 只等第一帧。模型刚装好时至多合并已到的 80 ms，正常跟得上时每帧直接送识别器。
    // 结束标记留给下一次 take，取消清队列时也不会误把唤醒标记当成录音。
    fun takeWaveform(): FloatArray? {
        val first = take() ?: return null
        batch.add(first)
        synchronized(this) {
            for (i in 1 until MAX_BATCH) {
                if (frames.peek() === end) break
                batch.add(frames.poll() ?: break)
            }
        }
        waveform = batch.drain(waveform)
        return waveform.takeUnless { cancelled }
    }

    private companion object {
        const val MAX_BATCH = 4
    }
}
