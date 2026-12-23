//! 本地听写。录音与加载同时开始，麦克风直接向解码队列交帧，主线程只收界面事件。

package app.qingjian.inputmethod.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.core.Native
import app.qingjian.inputmethod.voice.Microphone.Companion.SAMPLE_RATE
import java.util.concurrent.FutureTask

internal class OfflineRecognizer(context: Context, private val allowCorrection: Boolean) : VoiceRecognizer {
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
            firstFrameSamples = SAMPLE_RATE / 200,
        )
        // 学习器只能在主线程取快照。让录音界面和模型先启动，直到最终校对才需要它。
        val personal = if (allowCorrection) FutureTask {
            if (queue.cancelled) null else DictationCorrection.snapshot(app)
        }.also { main.post(it) } else null
        SpeechModels.submit {
            if (queue.cancelled) return@submit
            try {
                val pack = SpeechPack.selected(app)
                val raw = if (pack == SpeechPack.SENSE) sentence() else streaming(pack)
                if (queue.cancelled) return@submit
                val formatted = format(raw)
                val text = if (personal != null && formatted.isNotBlank() && !queue.cancelled) {
                    val snapshot = runCatching { personal.get() }.getOrNull()
                    if (queue.cancelled) return@submit
                    DictationCorrection.apply(app, formatted, snapshot)
                } else formatted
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
                val chunk = queue.takeWaveform()
                if (queue.cancelled) break
                if (chunk == null) {
                    // 补足模型右侧上下文，无须继续采音或等待。
                    stream.acceptWaveform(FloatArray(if (light) SAMPLE_RATE else SAMPLE_RATE * 12 / 10), SAMPLE_RATE)
                    stream.inputFinished()
                } else {
                    stream.acceptWaveform(chunk, SAMPLE_RATE)
                }
                var decodedFrame = false
                while (!queue.cancelled && recognizer.isReady(stream)) {
                    recognizer.decode(stream)
                    decodedFrame = true
                }
                if (queue.cancelled) return ""
                if (!decodedFrame && chunk != null) continue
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
        if (queue.cancelled) return ""
        val limit = SAMPLE_RATE * 20
        val samples = SpeechSamples()
        val output = StringBuilder()
        fun flush(pause: Boolean = false) {
            if (samples.size == 0 || queue.cancelled) return
            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(samples.drain(), SAMPLE_RATE)
                recognizer.decode(stream)
                if (queue.cancelled) return
                val result = recognizer.getResult(stream)
                output.append(withPauses(result.text.trim(), result.timestamps))
                if (pause && output.isNotEmpty()) output.append('\t')
            } finally {
                stream.release()
            }
        }
        var quiet = 0
        while (!queue.cancelled) {
            val chunk = queue.take() ?: break
            if (samples.size + chunk.size > limit) {
                flush()
                quiet = 0
            }
            if (queue.cancelled) return ""
            samples.add(chunk)
            // 只在接近分段点时检查静音，短句无须在解码线程重复计算整段音量。
            if (samples.size < SAMPLE_RATE * 12 - SAMPLE_RATE / 3) continue
            quiet = if (Microphone.level(chunk) < 0.12f) quiet + chunk.size else 0
            if (samples.size >= SAMPLE_RATE * 12 && quiet >= SAMPLE_RATE / 3) {
                flush(pause = true)
                quiet = 0
            }
        }
        flush()
        return output.toString()
    }

    companion object {
        // X-ASR 的字元边界带空格，英文单词间的分隔保留。
        // 部分 Android 的正则引擎不接受汉字脚本别名。直接按码点看空格两侧，兼容扩展汉字。
        internal fun joinTokens(raw: String): String {
            if (' ' !in raw) return raw
            return buildString(raw.length) {
                var i = 0
                while (i < raw.length) {
                    if (raw[i] != ' ') {
                        append(raw[i++])
                        continue
                    }
                    val start = i
                    while (i < raw.length && raw[i] == ' ') i++
                    if (i < raw.length && raw[i] in "，。！？；：、,.!?:;") continue
                    if (start > 0 && raw[start - 1] in "，。！？；：、") continue
                    if (start > 0 && i < raw.length &&
                        Character.UnicodeScript.of(raw.codePointBefore(start)) == Character.UnicodeScript.HAN &&
                        Character.UnicodeScript.of(raw.codePointAt(i)) == Character.UnicodeScript.HAN
                    ) continue
                    append(raw, start, i)
                }
            }
        }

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
