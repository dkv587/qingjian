//! 离线识别和试用框共用的设置。只在后台对最终文本做一次校对。

package app.qingjian.inputmethod.voice

import android.content.Context
import android.content.SharedPreferences
import app.qingjian.inputmethod.core.BundledData
import app.qingjian.inputmethod.core.Native

internal object DictationCorrection {
    const val ENABLED = "dictation_correction"
    const val LEVEL = "dictation_correction_level"
    const val WORDS = "dictation_correction_words"

    fun enabled(prefs: SharedPreferences) = prefs.getBoolean(ENABLED, false)

    fun level(prefs: SharedPreferences) = prefs.getInt(LEVEL, 2).coerceIn(1, 3)

    fun words(prefs: SharedPreferences) = prefs.getString(WORDS, null).orEmpty()

    fun apply(context: Context, text: String): String {
        val prefs = VoiceConfig.prefs(context)
        // 校对失败也要交回已经识别并整理好的文字。
        if (text.isBlank() || !enabled(prefs)) return text
        val result = try {
            Native.correctDictation(text, level(prefs), words(prefs), BundledData.dir(context).path)
        } catch (_: LinkageError) {
            null
        } catch (_: RuntimeException) {
            null
        }
        return result?.takeIf { it.isNotBlank() } ?: text
    }
}
