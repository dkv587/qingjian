//! 本地听写的纠错设置和试用。只保存用户明确确认的短词替换。

package app.qingjian.inputmethod.settings.page

import android.app.Activity
import android.text.InputType
import android.view.View
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.core.BundledData
import app.qingjian.inputmethod.core.Native
import app.qingjian.inputmethod.settings.widget.Notice
import app.qingjian.inputmethod.settings.widget.SettingsWidgets
import app.qingjian.inputmethod.settings.widget.Sheet
import app.qingjian.inputmethod.voice.DictationCorrection
import app.qingjian.inputmethod.voice.VoiceConfig
import kotlin.concurrent.thread

internal fun correctionGroup(activity: Activity, ui: SettingsWidgets, rebuild: () -> Unit): View = with(activity) {
    val prefs = VoiceConfig.prefs(this)
    val enabled = DictationCorrection.enabled(prefs)
    val levels = listOf(R.string.voice_gentle, R.string.voice_standard, R.string.voice_strong).map { getString(it) }
    val selected = DictationCorrection.level(prefs) - 1
    val words = DictationCorrection.words(prefs)
    fun editWords(current: String) {
        Sheet.text(
            this, ui, getString(R.string.voice_terms), getString(R.string.voice_terms_help), current,
            getString(R.string.voice_terms_hint), InputType.TYPE_CLASS_TEXT, privateInput = true,
        ) { value ->
            if (Native.validDictationVocabulary(value)) {
                prefs.edit().putString(DictationCorrection.WORDS, value).apply()
                rebuild()
            } else {
                editWords(value)
                Notice.show(this, ui, getString(R.string.voice_terms_invalid), Notice.Kind.FAIL)
            }
        }
    }
    fun remember(heard: String, suggested: String) {
        Sheet.text(
            this, ui, getString(R.string.voice_remember), getString(R.string.voice_remember_help, heard),
            suggested.takeUnless { it == heard }.orEmpty(), getString(R.string.voice_expected),
            InputType.TYPE_CLASS_TEXT, action = getString(R.string.voice_confirm_pair), privateInput = true,
        ) { intended ->
            val next = Native.confirmDictationPair(DictationCorrection.words(prefs), heard, intended)
            if (next == null) {
                Notice.show(this, ui, getString(R.string.voice_pair_invalid), Notice.Kind.FAIL)
            } else {
                prefs.edit().putString(DictationCorrection.WORDS, next).apply()
                rebuild()
                Notice.show(this, ui, getString(R.string.voice_pair_saved, heard, intended), Notice.Kind.OK)
            }
        }
    }
    ui.group(getString(R.string.voice_proofread), listOf(
        ui.toggle(R.string.voice_correction, R.string.voice_correction_note, enabled) {
            prefs.edit().putBoolean(DictationCorrection.ENABLED, it).apply()
            rebuild()
        },
        ui.picker(R.string.voice_strength, levels[selected], levels, selected, R.string.voice_strength_note, enabled) {
            prefs.edit().putInt(DictationCorrection.LEVEL, it + 1).apply()
            rebuild()
        },
        ui.toggle(R.string.voice_personal, R.string.voice_personal_note, DictationCorrection.personal(prefs), enabled) {
            prefs.edit().putBoolean(DictationCorrection.PERSONAL, it).apply()
        },
        ui.link(R.string.voice_terms, null, R.string.voice_terms_note, enabled) { editWords(words) },
        ui.link(R.string.voice_try, null, R.string.voice_try_note, enabled) {
            val personal = DictationCorrection.snapshot(applicationContext)
            Sheet.text(
                this, ui, getString(R.string.voice_try), null, getString(R.string.voice_example), null,
                InputType.TYPE_CLASS_TEXT, action = getString(R.string.voice_check), privateInput = true,
            ) { sample ->
                if (sample.isBlank()) return@text
                thread(name = "qingjian-proofread") {
                    val result = runCatching {
                        BundledData.ensure(applicationContext)
                        DictationCorrection.apply(applicationContext, sample, personal)
                    }.getOrNull()
                    runOnUiThread {
                        if (isFinishing || isDestroyed || !hasWindowFocus()) return@runOnUiThread
                        if (result == null) {
                            Notice.show(this, ui, getString(R.string.voice_check_failed), Notice.Kind.FAIL)
                        } else {
                            val title = if (result == sample) R.string.voice_unchanged else R.string.voice_result
                            val comparison = getString(R.string.voice_comparison, sample, result)
                            if (Native.eligibleDictationWord(sample)) {
                                Sheet.actions(
                                    this, ui, getString(title), comparison, listOf(getString(R.string.voice_remember)),
                                ) { remember(sample, result) }
                            } else {
                                Sheet.message(this, ui, getString(title), comparison)
                            }
                        }
                    }
                }
            }
        },
    ), getString(R.string.voice_proofread_footer))
}
