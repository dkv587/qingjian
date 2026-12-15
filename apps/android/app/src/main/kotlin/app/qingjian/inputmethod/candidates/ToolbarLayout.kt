//! 工具栏的圆按钮与点击格共用同一套位置。两侧固定，只有中间一排参与横滑。

package app.qingjian.inputmethod.candidates

import app.qingjian.inputmethod.keyboard.hand.HandMode
import kotlin.math.roundToInt

internal class ToolbarLayout(
    val width: Int,
    density: Float,
    edge: Float,
    private val count: Int,
    val mode: HandMode = HandMode.STANDARD,
    val controlsWidth: Int = 0,
) {
    // 两个固定钮中心之间放 n 个工具，需要 n + 1 段间距。横屏先扣除布局和悬浮按钮。
    private val space = (width - edge - controlsWidth).coerceAtLeast(0f)
    private val capacity = ((space / (38f * density)).toInt() - 1).coerceAtLeast(1)
    private val visible = minOf(count, capacity)
    private val slot = minOf(42f * density, space / (visible + 1))
    private val span = slot * visible
    private val inset = (edge + slot) / 2f
    val left = if (mode == HandMode.LEFT) inset + controlsWidth else width - inset - span
    val right = left + span
    val diameter = minOf(32f * density, (slot - 4f * density).coerceAtLeast(0f))
    val maxOffset = (count - capacity).coerceAtLeast(0) * slot

    fun snapped(offset: Float): Float {
        if (maxOffset == 0f) return 0f
        return (offset.coerceIn(0f, maxOffset) / slot).roundToInt() * slot
    }

    fun center(index: Int, offset: Float) = left + (index + 0.5f) * slot - offset

    fun indexAt(x: Float, offset: Float): Int? {
        if (x < left || x >= right || slot == 0f) return null
        return ((x - left + offset) / slot).toInt().takeIf { it in 0 until count }
    }
}
