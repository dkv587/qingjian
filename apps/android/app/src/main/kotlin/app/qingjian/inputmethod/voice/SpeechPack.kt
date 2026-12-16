//! 固定上游版本。安装目录按内容摘要隔离，解包只写指定的权重和词表。

package app.qingjian.inputmethod.voice

import android.content.Context
import app.qingjian.inputmethod.R
import java.io.File

internal enum class SpeechPack(
    val title: Int,
    val note: Int,
    val archive: String = "",
    val bytes: Long = 0,
    val sha256: String = "",
    val files: Set<String> = emptySet(),
) {
    LIGHT(R.string.voice_light, R.string.voice_light_note),
    XASR(
        R.string.voice_xasr, R.string.voice_xasr_note,
        "sherpa-onnx-x-asr-160ms-streaming-zipformer-transducer-zh-en-int8-2026-06-05",
        134370008, "bdf2c0f2474d34bf479871b0f298c74a6f6bf15f24a492dc5401aa3041811915",
        setOf("tokens.txt", "encoder.int8.onnx", "decoder.onnx", "joiner.int8.onnx"),
    ),
    SENSE(
        R.string.voice_sense, R.string.voice_sense_note,
        "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17",
        163002883, "7d1efa2138a65b0b488df37f8b89e3d91a60676e416f515b952358d83dfd347e",
        setOf("tokens.txt", "model.int8.onnx"),
    ),
    XASR_PUNCT(
        R.string.voice_xasr_punct, R.string.voice_xasr_punct_note,
        "sherpa-onnx-x-asr-160ms-streaming-zipformer-transducer-zh-en-punct-int8-2026-06-05",
        133898007, "8a6fca056e1a342546edd78be4d50274e2c01898e7b8ae8fc336f6410319c399",
        setOf("tokens.txt", "encoder.int8.onnx", "decoder.onnx", "joiner.int8.onnx"),
    );

    val url get() = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$archive.tar.bz2"

    fun directory(context: Context): File {
        require(this != LIGHT)
        return File(context.noBackupFilesDir, "speech/$sha256")
    }

    fun installed(context: Context): Boolean =
        this == LIGHT || directory(context).let { folder -> files.all { File(folder, it).length() > 0 } }

    fun select(context: Context) {
        check(installed(context))
        VoiceConfig.set(context, KEY, name)
        SpeechModels.clear()
    }

    companion object {
        private const val KEY = "local_pack"
        fun selected(context: Context): SpeechPack {
            val name = VoiceConfig.prefs(context).getString(KEY, null)
            return entries.firstOrNull { it.name == name && it.installed(context) } ?: LIGHT
        }
    }
}
