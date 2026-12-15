//! 语音输入共用的 16 kHz 单声道录音。音频与波形回调都在主线程，停录后丢弃晚到的片段。

package app.qingjian.inputmethod.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import kotlin.concurrent.thread
import kotlin.math.log10
import kotlin.math.sqrt

internal class Microphone {
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    var recording = false
        private set

    fun start(listener: VoiceRecognizer.Listener, onFailure: () -> Unit, onChunk: (ShortArray) -> Unit) {
        recording = true
        thread(name = "qingjian-voice-record") {
            try {
                capture { chunk ->
                    val levels = levels(chunk)
                    main.post {
                        if (!recording) return@post
                        onChunk(chunk)
                        if (recording) levels.forEach(listener::onLevel)
                    }
                }
            } catch (_: RuntimeException) {
                main.post { if (recording) onFailure() }
            }
        }
    }

    fun stop() {
        recording = false
    }

    // VoiceInput 在开始前统一检查麦克风权限。
    @SuppressLint("MissingPermission")
    private fun capture(accept: (ShortArray) -> Unit) {
        val size = maxOf(AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING), CHUNK * 2)
        val record = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, CHANNEL, ENCODING, size)
        try {
            if (!recording) return
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            val buffer = ShortArray(CHUNK)
            while (recording) {
                val read = record.read(buffer, 0, buffer.size)
                check(read >= 0)
                if (read > 0) accept(buffer.copyOf(read))
            }
        } finally {
            record.release()
        }
    }

    /**
     * 这一截每 [SLICE] 个采样一个响度（0 到 1），波形一截动几格。按分贝算：语音识别音源不带自动增益，正常说话的均方根只有满幅的百分之几，
     * 线性放大要么说话时几乎不动、要么大声就顶满；[QUIET_DB] 到 [LOUD_DB] 之间线性铺开。
     */
    private fun levels(samples: ShortArray): List<Float> = (samples.indices step SLICE).map { start ->
        val end = minOf(start + SLICE, samples.size)
        var sum = 0.0
        for (i in start until end) sum += samples[i].toDouble() * samples[i]
        val rms = sqrt(sum / (end - start)) / Short.MAX_VALUE
        val db = if (rms > 0) 20 * log10(rms) else QUIET_DB
        ((db - QUIET_DB) / (LOUD_DB - QUIET_DB)).toFloat().coerceIn(0f, 1f)
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        const val ENCODING = AudioFormat.ENCODING_PCM_16BIT

        /** 一截 100 ms。 */
        const val CHUNK = SAMPLE_RATE / 10
        /** 20 ms 一个响度。 */
        const val SLICE = SAMPLE_RATE / 50

        /** 低于它算没声（环境底噪大约在这一带），高于 [LOUD_DB] 顶满。 */
        const val QUIET_DB = -55.0
        const val LOUD_DB = -15.0
    }
}
