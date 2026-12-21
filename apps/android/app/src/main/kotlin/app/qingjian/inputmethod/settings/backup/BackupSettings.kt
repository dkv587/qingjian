package app.qingjian.inputmethod.settings.backup

import android.content.SharedPreferences
import app.qingjian.inputmethod.settings.Settings
import java.io.DataInputStream
import java.io.DataOutputStream

/** 仅迁移键盘偏好，不迁移联网、学习授权、剪贴板、联系人、鉴权或设备状态。 */
internal object BackupSettings {
    private val flags = with(Settings) {
        setOf(
            KEY_FULLSCREEN, KEY_HAPTIC, KEY_POPUP, KEY_TRADITIONAL, KEY_KEEP_CHINESE,
            KEY_VOICE_HOLD_SPACE, KEY_SWIPE_INPUT, KEY_FLICK_SYMBOLS, KEY_LONG_PRESS_UPPER,
            KEY_SPACE_CURSOR, KEY_DRAG_DELETE, KEY_FLICK_CLEAR, KEY_SHUANGPIN_RAW, KEY_SHUANGPIN_HINTS,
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
    private val keys = flags + numbers + strings + sets

    fun write(out: DataOutputStream, values: Map<String, *>) {
        val saved = values.filterKeys { it in keys }
        out.writeInt(saved.size)
        saved.forEach { (k, value) ->
            out.writeUTF(k)
            when (k) {
                in flags -> out.writeBoolean(value as Boolean)
                in numbers -> out.writeInt(value as Int)
                in strings -> out.writeUTF(value as String)
                in sets -> {
                    val items = value as Set<*>
                    require(items.size <= 256)
                    out.writeInt(items.size)
                    items.forEach { out.writeUTF(it as String) }
                }
            }
        }
    }

    fun read(input: DataInputStream): Map<String, Any> = buildMap {
        repeat(input.readInt().also { require(it in 0..BackupSettings.keys.size) }) {
            val key = input.readUTF()
            require(!containsKey(key))
            val value: Any = when (key) {
                in flags -> input.readUnsignedByte().also { require(it <= 1) } == 1
                in numbers -> input.readInt().also { require(it in 0..10000) }
                in strings -> input.readUTF().also { require(it.length <= 4096) }
                in sets -> List(input.readInt().also { require(it in 0..256) }) {
                    input.readUTF().also { require(it.length <= 512) }
                }.toSet()
                else -> error("未知设置")
            }
            put(key, value)
        }
    }

    fun apply(prefs: SharedPreferences, values: Map<String, *>) {
        val editor = prefs.edit()
        for (key in keys) {
            when (val value = values[key]) {
                null -> editor.remove(key)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is String -> editor.putString(key, value)
                is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
            }
        }
        check(editor.commit())
    }
}
