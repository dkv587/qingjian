//! 只记普通输入框里主动选过的中英文。关闭时清空应用映射，保留原全局语言。
package app.qingjian.inputmethod.service.input

import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import app.qingjian.inputmethod.settings.Settings

internal class AppLanguage(private val context: Context) {
    private val prefs get() = Settings.preferences(context)
    private val enabled get() = prefs.getBoolean(Settings.KEY_APP_LANGUAGE, false)

    private var applied = false
    private val global get() = Language.of(prefs.getString(Settings.KEY_LANGUAGE, null), Language.CHINESE)
    private val partner get() = Language.of(prefs.getString(Settings.KEY_PARTNER, null), Language.ENGLISH)

    fun initial(composer: Composer) = composer.restoreLanguages(global, partner)

    private fun key(info: EditorInfo?): String? {
        if (info == null || info.wantsDirectInput() || info.wantsPrivacy() || info.wantsPlainPunctuation() ||
            info.inputType and InputType.TYPE_MASK_VARIATION == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS) return null
        return info.packageName?.takeIf { it.isNotBlank() }?.let { PREFIX + it }
    }

    fun restore(composer: Composer, info: EditorInfo) {
        if (!enabled) {
            if (applied) composer.activateLanguages(global, partner)
            applied = false
            return
        }
        val id = key(info) ?: return
        applied = true
        val language = Language.of(prefs.getString(id, null), global)
        val other = if (prefs.contains(id)) {
            if (language == Language.CHINESE) Language.ENGLISH else Language.CHINESE
        } else partner
        composer.activateLanguages(language, other)
    }

    fun remember(composer: Composer, info: EditorInfo?) {
        val edit = prefs.edit()
        if (enabled) {
            val id = key(info) ?: return
            if (composer.language == Language.JAPANESE || composer.partner == Language.JAPANESE) return
            edit.putString(id, composer.language.name)
        } else {
            edit.putString(Settings.KEY_LANGUAGE, composer.language.name)
                .putString(Settings.KEY_PARTNER, composer.partner.name)
        }
        edit.apply()
    }

    companion object {
        private const val PREFIX = "app_language:"
        fun setEnabled(context: Context, value: Boolean) {
            val prefs = Settings.preferences(context)
            val editor = prefs.edit().putBoolean(Settings.KEY_APP_LANGUAGE, value)
            if (!value) prefs.all.keys.filter { it.startsWith(PREFIX) }.forEach { editor.remove(it) }
            editor.apply()
        }
        fun isMapping(key: String?) = key?.startsWith(PREFIX) == true
    }
}
