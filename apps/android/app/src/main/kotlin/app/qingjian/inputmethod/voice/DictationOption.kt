//! 离线听写独立选项，供语音设置和识别结束时共用。

package app.qingjian.inputmethod.voice

import android.content.SharedPreferences
import app.qingjian.inputmethod.R

internal enum class DictationOption(val key: String, val title: Int, val note: Int, val default: Boolean) {
    PUNCTUATION("punctuation", R.string.voice_punctuation, R.string.voice_punctuation_note, true),
    NUMBERS("numbers", R.string.voice_numbers, R.string.voice_numbers_note, true),
    DATES("dates", R.string.voice_dates, R.string.voice_dates_note, true),
    DEDUPLICATE("deduplicate", R.string.voice_deduplicate, R.string.voice_deduplicate_note, false),
    PERIOD("period", R.string.voice_period, R.string.voice_period_note, false);

    fun read(prefs: SharedPreferences) = prefs.getBoolean(key, default)
}
