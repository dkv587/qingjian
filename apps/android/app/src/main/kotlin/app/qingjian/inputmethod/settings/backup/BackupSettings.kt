//! 键盘偏好与离线听写分开迁移，排除授权、账号、服务选择、资源包和设备状态。

package app.qingjian.inputmethod.settings.backup

import app.qingjian.inputmethod.settings.Settings
import app.qingjian.inputmethod.voice.DictationCorrection
import app.qingjian.inputmethod.voice.DictationOption

internal object BackupSettings {
    private val flags = with(Settings) {
        setOf(
            KEY_FULLSCREEN, KEY_HAPTIC, KEY_POPUP, KEY_TRADITIONAL, KEY_KEEP_CHINESE,
            KEY_VOICE_HOLD_SPACE, KEY_SWIPE_INPUT, KEY_FLICK_SYMBOLS, KEY_LONG_PRESS_UPPER,
            KEY_SPACE_CURSOR, KEY_HOLD_SEND_NEWLINE, KEY_DRAG_DELETE, KEY_FLICK_CLEAR, KEY_SHUANGPIN_RAW, KEY_SHUANGPIN_HINTS,
            KEY_WUBI_MIXED, KEY_WUBI_CLEAR_ON_EMPTY, KEY_FULL_WIDTH, KEY_PAIR_PUNCTUATION,
            KEY_ENGLISH_PAIR_PUNCTUATION, KEY_ENGLISH_IN_CHINESE, KEY_CHINESE_FIRST, KEY_ENGLISH_CANDIDATES,
            KEY_HOLD_SELECTIONS, KEY_SPELLING_CORRECTION, KEY_ZERO_INITIAL_ABBREVIATION, KEY_FOLLOW_UPS,
            KEY_HIGHLIGHT_FIRST_FOLLOW_UP, KEY_CANDIDATE_DIFF_HIGHLIGHT,
        )
    }
    private val numbers = with(Settings) {
        setOf(KEY_HAND_WIDTH, KEY_HEIGHT, KEY_ENGLISH_MAX_IN_CHINESE, KEY_ENGLISH_MIN_POSITION,
            KEY_EMOJI, KEY_KAOMOJI, KEY_SYMBOLS)
    }
    private val strings = with(Settings) {
        setOf(
            KEY_LAYOUT, KEY_HAND_MODE, KEY_BOTTOM_LEFT, KEY_BOTTOM_RIGHT, KEY_HAPTIC_STRENGTH,
            KEY_KEY_TEXT_SIZE, KEY_QUICK_MARKS, KEY_ARRANGEMENT, KEY_SHUANGPIN, KEY_LEARNING_LANGUAGE,
            KEY_TRADITIONAL_VARIANT, KEY_THEME, KEY_APPEARANCE, KEY_TEXT_SIZE, KEY_TOOLBAR,
        )
    }
    private val sets = setOf(Settings.KEY_FUZZY, Settings.KEY_DOMAINS)

    val keyboard = PreferenceFields(flags, numbers, strings, sets)
    val voice = PreferenceFields(
        DictationOption.entries.map { it.key }.toSet() + DictationCorrection.ENABLED,
        setOf(DictationCorrection.LEVEL),
        setOf(DictationCorrection.WORDS),
    )
}
