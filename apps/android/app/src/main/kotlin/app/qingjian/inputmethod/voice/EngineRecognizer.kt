package app.qingjian.inputmethod.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.core.Engine

/** 云端识别。引擎句柄只在主线程使用。 */
class EngineRecognizer(private val context: Context, private val engine: Engine) : VoiceRecognizer {
    private val main = Handler(Looper.getMainLooper())
    private val microphone = Microphone()
    private var listener: VoiceRecognizer.Listener? = null

    override val available: Boolean get() = engine.voiceAvailable
    override val needsMicrophone = true

    override fun start(listener: VoiceRecognizer.Listener) {
        this.listener = listener
        engine.voiceStart(Microphone.SAMPLE_RATE)
        microphone.start(
            listener,
            onFailure = { fail(context.getString(R.string.voice_mic_failed)) },
            onChunk = { samples -> main.post { if (this.listener != null) engine.voiceFeed(samples) } },
            onEnd = { main.post { if (this.listener != null) engine.voiceFinish() } },
        )
        main.postDelayed(poll, POLL_MS)
    }

    override fun finish() {
        microphone.finish()
    }

    override fun cancel() {
        engine.voiceCancel()
        stop()
    }

    private val poll: Runnable = Runnable {
        val listener = listener ?: return@Runnable
        engine.pollVoice()?.let { (kind, text) ->
            when (kind) {
                "partial" -> listener.onPartial(text)
                "final" -> {
                    stop()
                    listener.onFinal(text)
                }
                else -> {
                    stop()
                    listener.onError(text)
                }
            }
        }
        if (this.listener != null) main.postDelayed(poll, POLL_MS)
    }

    private fun fail(message: String) {
        val listener = listener ?: return
        engine.voiceCancel()
        stop()
        listener.onError(message)
    }

    /** 收尾：录音线程跟着停（出错、服务端先结束时也得停，不然麦克风一直开着）。 */
    private fun stop() {
        microphone.cancel()
        main.removeCallbacks(poll)
        listener = null
    }

    private companion object {
        const val POLL_MS = 100L
    }
}
