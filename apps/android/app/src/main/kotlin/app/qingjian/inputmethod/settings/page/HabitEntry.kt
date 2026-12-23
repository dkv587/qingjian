//! 设置页的单条记录，保留完整标识，避免误删同字不同码的偏好。
package app.qingjian.inputmethod.settings.page

import app.qingjian.inputmethod.R
import org.json.JSONObject

internal class HabitEntry(val data: JSONObject, val count: Int) {
    val word = data.getString("word")
    val code = data.optString("code")
    val compactCode = code.replace(" ", "")
    val category = when (data.getString("kind")) {
        "word", "code" -> R.string.habit_word
        "english" -> R.string.habit_english
        "typo" -> R.string.habit_typo
        "pin" -> R.string.habit_pin
        "lower" -> R.string.habit_lower
        "blocked" -> R.string.habit_blocked
        else -> R.string.habit_chosen
    }
    val scheme = when (data.optString("scope").substringBefore(':')) {
        "Nine" -> R.string.habit_nine
        "Fourteen" -> R.string.habit_fourteen
        "pinyin" -> R.string.habit_full
        "shuangpin" -> R.string.habit_double
        "code" -> R.string.habit_shape
        "zhuyin" -> R.string.habit_zhuyin
        else -> null
    }

    val action = when (category) {
        R.string.habit_pin -> R.string.habit_unpin
        R.string.habit_lower -> R.string.habit_reset
        R.string.habit_blocked -> R.string.habit_unblock
        else -> R.string.habit_remove
    }

    fun removal(): JSONObject = JSONObject().put("item", data).apply {
        if (data.has("scope")) {
            put("op", "change")
            put("from", data.getInt("value"))
            put("to", 0)
        } else put("op", "delete")
    }
}
