//! 16 kHz 单声道录音。正常松手由采集线程按序交完尾帧再通知结束，撤销立即丢弃。

package app.qingjian.inputmethod.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.Process
import kotlin.concurrent.thread
import kotlin.math.log10
import kotlin.math.sqrt

internal class Microphone {
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var recording = false
    @Volatile private var cancelled = false

    // 音频和结束在同一采集线程回调。只有界面和错误回主线程。
    fun start(
        listener: VoiceRecognizer.Listener,
        onFailure: () -> Unit,
        onChunk: (ShortArray) -> Unit,
        onEnd: () -> Unit,
        firstFrameSamples: Int = CHUNK,
    ) {
        require(firstFrameSamples in 1..CHUNK)
        recording = true
        thread(name = "qingjian-voice-record") {
            try {
                runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
                var first = true
                capture(firstFrameSamples) { chunk ->
                    if (cancelled) return@capture
                    val ready = first
                    first = false
                    onChunk(chunk)
                    val volume = level(chunk)
                    main.post {
                        if (recording) {
                            if (ready) listener.onReady()
                            listener.onLevel(volume)
                        }
                    }
                }
                if (!cancelled) onEnd()
            } catch (_: RuntimeException) {
                main.post { if (!cancelled) onFailure() }
            }
        }
    }

    fun finish() {
        recording = false
    }

    fun cancel() {
        cancelled = true
        recording = false
    }

    @SuppressLint("MissingPermission")
    private fun capture(firstFrameSamples: Int, accept: (ShortArray) -> Unit) {
        if (!recording) return
        val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING)
        check(minimum > 0)
        // 系统缓冲仍能容纳至少 100 ms，读取粒度与缓冲容量分开。
        val size = maxOf(minimum, SAMPLE_RATE / 10 * 2)
        val record = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, CHANNEL, ENCODING, size)
        try {
            if (!recording) return
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            // 首帧可以先返回，仍须收到实际音频才点亮就绪状态，后续恢复 20 ms 粒度。
            var frameSize = firstFrameSamples
            while (recording) {
                val buffer = ShortArray(frameSize)
                val read = record.read(buffer, 0, buffer.size)
                check(read >= 0)
                if (read > 0) {
                    frameSize = CHUNK
                    accept(if (read == buffer.size) buffer else buffer.copyOf(read))
                }
            }
        } finally {
            record.release()
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        private const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
        const val CHUNK = SAMPLE_RATE / 50

        // -55 到 -15 dB 映射为波形高度。
        fun level(samples: ShortArray): Float {
            var sum = 0.0
            for (sample in samples) sum += sample.toDouble() * sample
            if (sum == 0.0) return 0f
            val rms = sqrt(sum / samples.size) / Short.MAX_VALUE
            return ((20 * log10(rms) + 55) / 40).toFloat().coerceIn(0f, 1f)
        }
    }
}
