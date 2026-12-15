//! 单手模式只改变 Android 输入视图的可用宽度，不改变键盘方案或符号分类的位置。

package app.qingjian.inputmethod.keyboard.hand

import app.qingjian.inputmethod.R
import kotlin.math.roundToInt

enum class HandMode(val label: Int) {
    STANDARD(R.string.hand_standard),
    LEFT(R.string.hand_left),
    RIGHT(R.string.hand_right);

    /** 窄窗口优先保证全键盘的可用宽度和侧栏的触摸宽度。 */
    fun boardWidth(total: Int, density: Float, percent: Int): Int {
        if (this == STANDARD) return total
        val min = (252 * density).roundToInt()
        val max = total - (44 * density).roundToInt()
        if (max < min) return total
        return (total * percent.coerceIn(MIN, MAX) / 100f).roundToInt().coerceIn(min, max)
    }

    companion object {
        const val MIN = 70
        const val MAX = 88
        const val DEFAULT = 78

        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: STANDARD
    }
}
