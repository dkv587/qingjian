//! 离线识别和试用框共用的设置。只在后台对最终文本做一次校对。

package app.qingjian.inputmethod.voice

import android.content.Context
import android.content.SharedPreferences
import app.qingjian.inputmethod.core.BundledData
import app.qingjian.inputmethod.core.Engine
import app.qingjian.inputmethod.core.Native
import app.qingjian.inputmethod.settings.PrivacyMode
import app.qingjian.inputmethod.settings.Settings
import org.json.JSONObject

internal object DictationCorrection {
    const val ENABLED = "dictation_correction"
    const val LEVEL = "dictation_correction_level"
    const val PERSONAL = "dictation_personal_words"
    const val WORDS = "dictation_correction_words"

    fun enabled(prefs: SharedPreferences) = prefs.getBoolean(ENABLED, false)

    fun level(prefs: SharedPreferences) = prefs.getInt(LEVEL, 2).coerceIn(1, 3)

    fun words(prefs: SharedPreferences) = prefs.getString(WORDS, null).orEmpty()

    fun personal(prefs: SharedPreferences) = prefs.getBoolean(PERSONAL, false)

    private fun allowed(context: Context): Boolean {
        val prefs = VoiceConfig.prefs(context)
        return enabled(prefs) && personal(prefs) && !PrivacyMode.active &&
            Settings.preferences(context).getBoolean(Settings.KEY_LEARNING, true)
    }

    // 仅在主线程取一次，识别线程只看到不可变字符串。
    fun snapshot(context: Context): (() -> String?)? {
        if (!allowed(context)) return null
        return runCatching { Engine.dictationWords(context.applicationContext) }.getOrNull()
    }

    fun apply(context: Context, text: String, snapshot: (() -> String?)?): String {
        val prefs = VoiceConfig.prefs(context)
        // 校对失败也要交回已经识别并整理好的文字。
        if (text.isBlank() || !enabled(prefs)) return text
        val result = try {
            val terms = if (snapshot == null || !allowed(context)) "" else runCatching {
                snapshot()?.let { JSONObject(it).optString("words") }
            }.getOrNull().orEmpty()
            Native.correctDictation(text, level(prefs), words(prefs), terms, BundledData.dir(context).path)
        } catch (_: LinkageError) {
            null
        } catch (_: RuntimeException) {
            null
        }
        return result?.takeIf { it.isNotBlank() } ?: text
    }
}
