package app.qingjian.inputmethod.settings.page

import android.content.Intent
import app.qingjian.inputmethod.service.input.AppLanguage
import android.view.View
import android.text.InputType
import app.qingjian.inputmethod.keyboard.layout.KeyboardLayout
import app.qingjian.inputmethod.settings.widget.Sheet
import app.qingjian.inputmethod.settings.widget.Notice
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.keyboard.HapticStrength
import app.qingjian.inputmethod.keyboard.hand.HandMode
import app.qingjian.inputmethod.keyboard.landscape.LandscapeLayout
import app.qingjian.inputmethod.settings.BottomAction
import app.qingjian.inputmethod.settings.FloatingKeyboard
import app.qingjian.inputmethod.settings.Settings
import app.qingjian.inputmethod.theme.TextSize

/**
 * 键盘二级页：管键盘本身——尺寸（高度、全面屏适配与两个角）、按键（震动、键面字号、气泡、符号面板布局）、
 * 手势（滑行、上滑、空格挪光标、长按空格说话、换语言保留中文），另有悬浮键盘一页。改了马上写设置，开着的键盘跟着重建。
 */
class KeyboardSettingsActivity : PageActivity() {
    override val title = R.string.page_keyboard

    override fun content(): List<View> {
        val settings = Settings.load(this)
        return listOf(
            ui.group(
                getString(R.string.section_size),
                listOf(
                    ui.slider(
                        R.string.height_title, R.string.height_note,
                        Settings.HEIGHT_MIN, Settings.HEIGHT_MAX, settings.heightPercent, step = 1,
                        format = { "$it%" },
                    ) { prefs.edit().putInt(Settings.KEY_HEIGHT, it).apply() },
                    ui.segmentedRow(
                        R.string.landscape_layout,
                        listOf(getString(R.string.landscape_split), getString(R.string.landscape_full)),
                        if (prefs.getBoolean(LandscapeLayout.KEY_SPLIT, true)) 0 else 1,
                    ) { prefs.edit().putBoolean(LandscapeLayout.KEY_SPLIT, it == 0).apply() },
                    ui.segmentedRow(R.string.hand_mode, HandMode.entries.map { getString(it.label) }, settings.handMode.ordinal) {
                        prefs.edit().putString(Settings.KEY_HAND_MODE, HandMode.entries[it].name).apply()
                        rebuild()
                    },
                    ui.slider(
                        R.string.hand_width, R.string.hand_width_note,
                        HandMode.MIN, HandMode.MAX, settings.handWidth, step = 1, format = { "$it%" },
                    ) { prefs.edit().putInt(Settings.KEY_HAND_WIDTH, it).apply() },
                    ui.toggle(R.string.fullscreen_title, R.string.fullscreen_note, settings.fullscreenAdapt) {
                        prefs.edit().putBoolean(Settings.KEY_FULLSCREEN, it).apply()
                        rebuild()
                    },
                ) + bottomPickers(settings),
            ),
            ui.group(
                R.string.section_keys,
                hapticRow(settings),
                ui.segmentedRow(R.string.key_text_size_title, TextSize.entries.map { getString(it.label) }, settings.keyTextSize.ordinal) {
                    prefs.edit().putString(Settings.KEY_KEY_TEXT_SIZE, TextSize.entries[it].key).apply()
                    rebuild()
                },
                ui.toggle(R.string.popup_title, R.string.popup_note, settings.keyPopup) {
                    prefs.edit().putBoolean(Settings.KEY_POPUP, it).apply()
                },
                arrangementPicker(settings),
                ui.action(R.string.quick_marks, settings.quickMarks) {
                    Sheet.text(this, ui, getString(R.string.quick_marks), getString(R.string.quick_marks_note),
                        settings.quickMarks, KeyboardLayout.DEFAULT_MARKS, InputType.TYPE_CLASS_TEXT) { raw ->
                        val marks = KeyboardLayout.normalizeMarks(raw)
                        if (marks == null) {
                            Notice.show(this, ui, getString(R.string.quick_marks_invalid), Notice.Kind.FAIL)
                        } else {
                            prefs.edit().putString(Settings.KEY_QUICK_MARKS, marks).apply()
                            rebuild()
                        }
                    }
                },
            ),
            ui.group(
                R.string.section_gestures,
                ui.toggle(R.string.swipe_input_title, R.string.swipe_input_note, settings.swipeInput) {
                    prefs.edit().putBoolean(Settings.KEY_SWIPE_INPUT, it).apply()
                },
                ui.toggle(R.string.flick_symbols_title, R.string.flick_symbols_note, settings.flickSymbols) {
                    prefs.edit().putBoolean(Settings.KEY_FLICK_SYMBOLS, it).apply()
                },
                ui.toggle(R.string.long_press_upper_title, R.string.long_press_upper_note, settings.longPressUpper) {
                    prefs.edit().putBoolean(Settings.KEY_LONG_PRESS_UPPER, it).apply()
                },
                ui.toggle(R.string.drag_delete_title, R.string.drag_delete_note, settings.dragDelete) {
                    prefs.edit().putBoolean(Settings.KEY_DRAG_DELETE, it).apply()
                },
                ui.toggle(R.string.flick_clear_title, R.string.flick_clear_note, settings.flickClear) {
                    prefs.edit().putBoolean(Settings.KEY_FLICK_CLEAR, it).apply()
                },
                ui.toggle(R.string.hold_send_newline_title, R.string.hold_send_newline_note, settings.holdSendNewline) {
                    prefs.edit().putBoolean(Settings.KEY_HOLD_SEND_NEWLINE, it).apply()
                },
                ui.toggle(R.string.space_cursor_title, R.string.space_cursor_note, settings.spaceCursor) {
                    prefs.edit().putBoolean(Settings.KEY_SPACE_CURSOR, it).apply()
                },
                ui.toggle(R.string.voice_hold_space_title, R.string.voice_hold_space_note, settings.voiceHoldSpace) {
                    prefs.edit().putBoolean(Settings.KEY_VOICE_HOLD_SPACE, it).apply()
                },
                ui.toggle(R.string.app_language_title, R.string.app_language_note, prefs.getBoolean(Settings.KEY_APP_LANGUAGE, false)) {
                    AppLanguage.setEnabled(this, it)
                },
                ui.toggle(R.string.keep_chinese_title, R.string.keep_chinese_note, settings.keepChinese) {
                    prefs.edit().putBoolean(Settings.KEY_KEEP_CHINESE, it).apply()
                },
            ),
            ui.group(
                null,
                ui.link(R.string.page_floating_keyboard, getString(if (FloatingKeyboard.load(this).enabled) R.string.value_on else R.string.value_off), R.string.floating_link_note) {
                    startActivity(Intent(this, FloatingKeyboardActivity::class.java))
                },
            ),
        )
    }

    // 从悬浮键盘页回来，右边的开关状态跟着变
    override fun onRestart() {
        super.onRestart()
        rebuild()
    }

    /** 震动开关与强度合成一个分段：关 / 轻 / 标准 / 重；关掉时强度保留，再打开回到原来的。 */
    private fun hapticRow(settings: Settings): View {
        val options = listOf(getString(R.string.value_off)) + HapticStrength.entries.map { getString(it.label) }
        val selected = if (settings.haptic) settings.hapticStrength.ordinal + 1 else 0
        return ui.segmentedRow(R.string.haptic_title, options, selected) { index ->
            val editor = prefs.edit().putBoolean(Settings.KEY_HAPTIC, index > 0)
            if (index > 0) editor.putString(Settings.KEY_HAPTIC_STRENGTH, HapticStrength.entries[index - 1].key)
            editor.apply()
            rebuild()
        }
    }

    /** 全面屏底栏左右两个角放什么；关着全面屏适配就不显示。 */
    private fun bottomPickers(settings: Settings): List<View> {
        if (!settings.fullscreenAdapt) return emptyList()
        return listOf(
            bottomPicker(R.string.bottom_left, Settings.KEY_BOTTOM_LEFT, settings.bottomLeft, Settings.KEY_BOTTOM_RIGHT, settings.bottomRight),
            bottomPicker(R.string.bottom_right, Settings.KEY_BOTTOM_RIGHT, settings.bottomRight, Settings.KEY_BOTTOM_LEFT, settings.bottomLeft),
        )
    }

    private fun bottomPicker(title: Int, key: String, current: BottomAction, otherKey: String, other: BottomAction): View {
        val options = BottomAction.entries
        return ui.picker(title, getString(current.label), options.map { getString(it.label) }, options.indexOf(current)) { index ->
            val picked = options[index]
            val editor = prefs.edit().putString(key, picked.name)
            // 两边不能一样：选了另一边正放着的，就把这边原来的换过去
            if (picked == other && picked != BottomAction.NONE) editor.putString(otherKey, current.name)
            editor.apply()
            rebuild()
        }
    }

    /** 符号面板的侧栏位置，键盘功能面板里也能切。 */
    private fun arrangementPicker(settings: Settings): View {
        val names = listOf(R.string.arrangement_left_thumb, R.string.arrangement_right_thumb).map(::getString)
        val selected = settings.arrangement.ordinal
        return ui.picker(R.string.arrangement_title, names[selected], names, selected, R.string.arrangement_note) {
            prefs.edit().putString(Settings.KEY_ARRANGEMENT, Settings.Arrangement.entries[it].name).apply()
            rebuild()
        }
    }
}
