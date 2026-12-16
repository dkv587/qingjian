//! 本地听写。录音与加载同时开始，麦克风直接向解码队列交帧，主线程只收界面事件。

package app.qingjian.inputmethod.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.core.Native
import app.qingjian.inputmethod.voice.Microphone.Companion.SAMPLE_RATE

internal class OfflineRecognizer(context: Context) : VoiceRecognizer {
    override val available = true
    override val needsMicrophone = true
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val microphone = Microphone()
    private val queue = SpeechQueue()
    private var listener: VoiceRecognizer.Listener? = null
    // 轻击提前结束时，取和屏幕预览对应的同一帧，保留模型标点和停顿信息。
    private var previewRaw = ""
    var beforeCorrection: String? = null
        private set

    override fun start(listener: VoiceRecognizer.Listener) {
        this.listener = listener
        microphone.start(
            listener,
            onFailure = { fail(R.string.voice_mic_failed) },
            onChunk = { samples ->
                if (!queue.offer(samples)) {
                    queue.cancel()
                    main.post { fail(R.string.voice_local_failed) }
                }
            },
            onEnd = queue::finish,
        )
        SpeechModels.submit {
            if (queue.cancelled) return@submit
            try {
                val pack = SpeechPack.selected(app)
                val raw = if (pack == SpeechPack.SENSE) sentence() else streaming(pack)
                val formatted = format(raw)
                if (queue.cancelled) return@submit
                val text = DictationCorrection.apply(app, formatted)
                if (queue.cancelled) return@submit
                main.post {
                    val current = this.listener ?: return@post
                    beforeCorrection = formatted.takeIf { it != text }
                    this.listener = null
                    if (text.isBlank()) current.onError(app.getString(R.string.voice_no_speech))
                    else current.onFinal(text)
                }
            } catch (_: Exception) {
                main.post { fail(R.string.voice_local_failed) }
            } catch (_: LinkageError) {
                main.post { fail(R.string.voice_local_failed) }
            }
        }
    }

    override fun finish() = microphone.finish()

    override fun cancel() {
        listener = null
        microphone.cancel()
        queue.cancel()
    }

    private fun fail(message: Int) {
        val current = listener ?: return
        cancel()
        current.onError(app.getString(message))
    }

    fun acceptPreview(): String {
        cancel()
        return format(previewRaw)
    }

    private fun format(raw: String): String {
        if (raw.isBlank()) return ""
        val prefs = VoiceConfig.prefs(app)
        return Native.formatDictation(
            raw, DictationOption.PUNCTUATION.read(prefs), DictationOption.NUMBERS.read(prefs),
            DictationOption.DATES.read(prefs), DictationOption.DEDUPLICATE.read(prefs), DictationOption.PERIOD.read(prefs),
        ) ?: raw.replace("\t", "").replace("\n", "")
    }

    private fun streaming(pack: SpeechPack): String {
        val recognizer = SpeechModels.stream(app, pack)
        if (queue.cancelled) return ""
        val stream = recognizer.createStream()
        try {
            val light = pack == SpeechPack.LIGHT
            if (light) stream.acceptWaveform(FloatArray(SAMPLE_RATE * 320 / 1000), SAMPLE_RATE)
            var last = ""
            while (!queue.cancelled) {
                val chunk = queue.take()
                if (queue.cancelled) break
                if (chunk == null) {
                    // 补足模型右侧上下文，无须继续采音或等待。
                    stream.acceptWaveform(FloatArray(if (light) SAMPLE_RATE else SAMPLE_RATE * 12 / 10), SAMPLE_RATE)
                    stream.inputFinished()
                } else {
                    stream.acceptWaveform(FloatArray(chunk.size) { chunk[it] / 32768f }, SAMPLE_RATE)
                }
                if (chunk != null && !recognizer.isReady(stream)) continue
                while (!queue.cancelled && recognizer.isReady(stream)) recognizer.decode(stream)
                val result = recognizer.getResult(stream)
                val raw = result.text.trim()
                val decoded = if (light) raw else joinTokens(raw)
                if (chunk == null) return withPauses(decoded, result.timestamps)
                if (decoded == last) continue
                last = decoded
                val text = if (pack == SpeechPack.XASR_PUNCT) preview(decoded) else decoded
                val snapshot = withPauses(decoded, result.timestamps)
                main.post {
                    val current = listener ?: return@post
                    previewRaw = snapshot
                    current.onPartial(text)
                }
            }
            return ""
        } finally {
            stream.release()
        }
    }

    // SenseVoice 按句处理。长录音优先在停顿处分段，单次推理最多 20 秒。
    private fun sentence(): String {
        val recognizer = SpeechModels.sentence(app)
        val samples = FloatArray(SAMPLE_RATE * 20)
        val output = StringBuilder()
        var size = 0
        fun flush(pause: Boolean = false) {
            if (size == 0 || queue.cancelled) return
            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(samples.copyOf(size), SAMPLE_RATE)
                recognizer.decode(stream)
                val result = recognizer.getResult(stream)
                output.append(withPauses(result.text.trim(), result.timestamps))
                if (pause && output.isNotEmpty()) output.append('\t')
                size = 0
            } finally {
                stream.release()
            }
        }
        var quiet = 0
        while (!queue.cancelled) {
            val chunk = queue.take() ?: break
            if (size + chunk.size > samples.size) flush()
            if (queue.cancelled) return ""
            for (sample in chunk) samples[size++] = sample / 32768f
            quiet = if (Microphone.level(chunk) < 0.12f) quiet + chunk.size else 0
            if (size >= SAMPLE_RATE * 12 && quiet >= SAMPLE_RATE / 3) flush(pause = true)
        }
        flush()
        return output.toString()
    }

    companion object {
        // X-ASR 的字元边界带空格，英文单词间的分隔保留。
        private val boundary = Regex("""(?<=\p{IsHan}) +(?=\p{IsHan})| +(?=[，。！？；：、,.!?:;])|(?<=[，。！？；：、]) +""")
        internal fun joinTokens(raw: String) = boundary.replace(raw, "")
        internal fun preview(decoded: String) = decoded.filterNot { it in "，。！？；：、,.!?:;" }

        // 英文子词和多字节拆分不一定逐字对应，无法对齐时只保留模型原文。
        internal fun withPauses(text: String, times: FloatArray): String {
            if (text.length != times.size || text.any {
                    Character.UnicodeScript.of(it.code) != Character.UnicodeScript.HAN &&
                        !it.isDigit() && it !in "，。！？；：、"
                }) return text
            return buildString {
                text.forEachIndexed { i, c ->
                    if (i > 0) {
                        val gap = times[i] - times[i - 1]
                        if (gap >= 1.15f) append('\n') else if (gap >= 0.65f) append('\t')
                    }
                    append(c)
                }
            }
        }
    }
}
