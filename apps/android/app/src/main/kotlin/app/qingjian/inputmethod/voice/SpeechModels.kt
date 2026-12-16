//! 识别器只在同一工作线程使用、释放。缓存不包含流或录音，空闲 20 秒后回收。

package app.qingjian.inputmethod.voice

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer as SentenceRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OnlineZipformer2CtcModelConfig
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal object SpeechModels {
    private val executor = ScheduledThreadPoolExecutor(1) { runnable ->
        Thread(runnable, "qingjian-offline-asr")
    }.apply { removeOnCancelPolicy = true }
    private var expiry: ScheduledFuture<*>? = null
    private var cached: SpeechPack? = null
    private var streaming: OnlineRecognizer? = null
    private var sentence: SentenceRecognizer? = null

    private fun release() {
        expiry?.cancel(false)
        expiry = null
        streaming?.release()
        streaming = null
        sentence?.release()
        sentence = null
        cached = null
    }

    fun clear() = executor.execute { release() }

    fun remove(context: Context, pack: SpeechPack, complete: (Boolean) -> Unit) {
        require(pack != SpeechPack.LIGHT)
        val app = context.applicationContext
        if (SpeechPack.selected(app) == pack) SpeechPack.LIGHT.select(app)
        executor.execute {
            if (pack == cached) release()
            complete(runCatching { pack.directory(app).deleteRecursively() }.getOrDefault(false))
        }
    }

    fun submit(block: () -> Unit) = executor.execute {
        expiry?.cancel(false)
        try {
            block()
        } finally {
            expiry = executor.schedule({ release() }, 20, TimeUnit.SECONDS)
        }
    }

    fun stream(context: Context, pack: SpeechPack): OnlineRecognizer {
        if (pack != cached) release()
        streaming?.let { return it }
        val light = pack == SpeechPack.LIGHT
        val model = if (light) {
            OnlineModelConfig(
                zipformer2Ctc = OnlineZipformer2CtcModelConfig("voice/model.int8.onnx"),
                tokens = "voice/tokens.txt", numThreads = 2,
            )
        } else {
            val folder = pack.directory(context)
            OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    "$folder/encoder.int8.onnx", "$folder/decoder.onnx", "$folder/joiner.int8.onnx",
                ),
                tokens = "$folder/tokens.txt", numThreads = 2,
            )
        }
        val config = OnlineRecognizerConfig(modelConfig = model, enableEndpoint = false)
        return OnlineRecognizer(if (light) context.assets else null, config).also {
            cached = pack
            streaming = it
        }
    }

    fun sentence(context: Context): SentenceRecognizer {
        if (cached != SpeechPack.SENSE) release()
        sentence?.let { return it }
        val folder = SpeechPack.SENSE.directory(context)
        val model = OfflineModelConfig(
            senseVoice = OfflineSenseVoiceModelConfig(
                model = "$folder/model.int8.onnx", language = "zh", useInverseTextNormalization = false,
            ),
            tokens = "$folder/tokens.txt", numThreads = 2,
        )
        return SentenceRecognizer(null, OfflineRecognizerConfig(modelConfig = model)).also {
            cached = SpeechPack.SENSE
            sentence = it
        }
    }
}
