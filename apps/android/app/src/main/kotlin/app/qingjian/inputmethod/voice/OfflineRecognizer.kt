//! 普通话流式听写。每次只在工作线程持有一个识别器，结束时释放模型和音频队列。

package app.qingjian.inputmethod.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.qingjian.inputmethod.R
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.util.concurrent.ArrayBlockingQueue
import kotlin.concurrent.thread

internal class OfflineRecognizer(private val context: Context) : VoiceRecognizer {
    override val available = true
    override val needsMicrophone = true

    private val main = Handler(Looper.getMainLooper())
    private val microphone = Microphone()
    private var listener: VoiceRecognizer.Listener? = null

    // 加载模型时同时采音。积压超过五秒就提示重试，避免拖慢主线程或悄悄丢字。
    private val chunks = ArrayBlockingQueue<ShortArray>(50)

    @Volatile
    private var cancelled = false

    override fun start(listener: VoiceRecognizer.Listener) {
        this.listener = listener
        microphone.start(listener, { fail(R.string.voice_mic_failed) }, ::enqueue)
        thread(name = "qingjian-offline-asr") {
            try {
                val text = recognize()
                main.post {
                    val current = this.listener ?: return@post
                    this.listener = null
                    if (text.isBlank()) current.onError(context.getString(R.string.voice_no_speech))
                    else current.onFinal(text)
                }
            } catch (_: Exception) {
                main.post { fail(R.string.voice_local_failed) }
            } catch (_: LinkageError) {
                main.post { fail(R.string.voice_local_failed) }
            }
        }
    }

    private fun enqueue(samples: ShortArray) {
        if (!chunks.offer(samples)) fail(R.string.voice_local_failed)
    }

    override fun finish() {
        if (!microphone.recording) return
        microphone.stop()
        enqueue(ShortArray(0))
    }

    override fun cancel() {
        listener = null
        microphone.stop()
        cancelled = true
        chunks.clear()
        chunks.offer(ShortArray(0))
    }

    private fun fail(message: Int) {
        val current = listener ?: return
        cancel()
        current.onError(context.getString(message))
    }

    private fun recognize(): String {
        if (cancelled) return ""
        val model = OnlineModelConfig(
            transducer = OnlineTransducerModelConfig("voice/encoder", "voice/decoder", "voice/joiner"),
            tokens = "voice/tokens.txt",
            modelType = "zipformer",
            numThreads = 2,
        )
        val config = OnlineRecognizerConfig(modelConfig = model, enableEndpoint = false)
        val recognizer = OnlineRecognizer(context.assets, config)
        try {
            val stream = recognizer.createStream()
            try {
                var last = ""
                while (!cancelled) {
                    val chunk = chunks.take()
                    if (cancelled) break
                    val done = chunk.isEmpty()
                    if (done) {
                        // 流式模型需要右侧上下文。松手后补静音，保留句尾的字。
                        stream.acceptWaveform(FloatArray(Microphone.SAMPLE_RATE / 2), Microphone.SAMPLE_RATE)
                        stream.inputFinished()
                    } else {
                        val samples = FloatArray(chunk.size) { chunk[it] / 32768f }
                        stream.acceptWaveform(samples, Microphone.SAMPLE_RATE)
                    }
                    while (!cancelled && recognizer.isReady(stream)) recognizer.decode(stream)
                    val text = recognizer.getResult(stream).text.trim()
                    if (done) return text
                    if (text != last) {
                        last = text
                        main.post { listener?.onPartial(text) }
                    }
                }
                return ""
            } finally {
                stream.release()
            }
        } finally {
            recognizer.release()
        }
    }
}
