//! 横屏输入视图。窗口太窄时先保证键盘宽度，横屏手势和竖屏单手模式互不覆盖。

package app.qingjian.inputmethod.keyboard.landscape

import kotlin.math.roundToInt

internal class LandscapeLayout(
    val width: Int,
    density: Float,
    eligible: Boolean,
    split: Boolean,
    left: Boolean,
) {
    val canSplit = eligible && width >= 516 * density
    val divided = canSplit && split
    val edge = minOf((width * 0.05f).roundToInt(), (40 * density).roundToInt())
    private val gap = maxOf((width * 0.12f).roundToInt(), (48 * density).roundToInt())
    val pane = if (divided) (width - 2 * edge - gap) / 2 else width - 2 * edge
    val keysX = if (divided && !left) width - edge - pane else edge
    val wordsX = if (left) width - edge - pane else edge

    companion object {
        const val KEY_SPLIT = "landscape_split"
        const val KEY_LEFT = "landscape_keys_left"

        /** 留出候选条、系统导航区及应用自身的输入框。 */
        fun heightPercent(heightDp: Int) = ((heightDp - 214) * 100 / 216).coerceIn(57, 79)
    }
}
