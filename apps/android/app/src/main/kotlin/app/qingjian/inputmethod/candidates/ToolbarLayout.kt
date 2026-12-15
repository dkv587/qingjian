//! 工具栏的圆按钮与点击格共用同一套位置。两侧固定，只有中间一排参与横滑。

package app.qingjian.inputmethod.candidates

import kotlin.math.roundToInt

internal class ToolbarLayout(
    val width: Int,
    density: Float,
    edge: Float,
    private val count: Int,
) {
    val left = edge
    val right = width - edge
    private val space = (right - left).coerceAtLeast(0f)
    // 小窗里减少同屏数量，避免把圆钮和触摸范围一起挤小。
    private val capacity = (space / (38f * density)).toInt().coerceIn(1, 5)
    private val slot = if (count < capacity) minOf(46f * density, space / count.coerceAtLeast(1)) else space / capacity
    private val start = if (count < capacity) right - slot * count else left
    val diameter = minOf(32f * density, (slot - 4f * density).coerceAtLeast(0f))
    val maxOffset = (count - capacity).coerceAtLeast(0) * slot

    fun snapped(offset: Float): Float {
        if (maxOffset == 0f) return 0f
        return (offset.coerceIn(0f, maxOffset) / slot).roundToInt() * slot
    }

    fun center(index: Int, offset: Float) = start + (index + 0.5f) * slot - offset

    fun indexAt(x: Float, offset: Float): Int? {
        if (x < start || x >= right || slot == 0f) return null
        return ((x - start + offset) / slot).toInt().takeIf { it in 0 until count }
    }
}
