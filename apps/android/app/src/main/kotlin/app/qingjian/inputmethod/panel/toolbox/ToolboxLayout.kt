//! 工具箱卡片、分页圆点和点击范围共用的尺寸。横屏时限制列间距，低键盘优先保证两行都能点到。

package app.qingjian.inputmethod.panel.toolbox

import kotlin.math.abs
import kotlin.math.roundToInt

internal class ToolboxLayout(
    private val width: Float,
    height: Float,
    private val header: Float,
    private val dp: Float,
) {
    private val footer = minOf(40f * dp, (height - header) * 0.21f)
    private val row = minOf(96f * dp, (height - header - footer) / 2)
    private val column = minOf(108f * dp, width / 4.25f)
    private val middle = (height + header - footer) / 2
    val size = minOf(62f * dp, column - 8f * dp, row - 5f * dp).coerceAtLeast(0f)
    val dotsY = height - footer * 0.55f

    fun centerX(index: Int) = width / 2 + (index % 4 - 1.5f) * column
    fun centerY(index: Int) = middle + (index / 4 - 0.5f) * row
    fun dotX(index: Int) = width / 2 + (index - 1) * 13f * dp

    fun dotAt(x: Float, y: Float): Int? {
        if (abs(y - dotsY) > footer * 0.45f) return null
        return ((x - dotX(0)) / (13f * dp)).roundToInt().takeIf { it in 0..2 }
    }

    fun indexAt(x: Float, y: Float): Int? {
        if (y < header) return null
        val hit = size / 2 + 2f * dp
        return (0..7).firstOrNull { abs(x - centerX(it)) <= hit && abs(y - centerY(it)) <= hit }
    }

    /** 轻扫或拖过一段距离时翻一页，反向甩回时留在当前页。 */
    fun turn(dx: Float, velocity: Float, cancelled: Boolean): Int = when {
        cancelled -> 0
        abs(velocity) >= 1000f * dp && dx * velocity < 0 -> 0
        abs(velocity) >= 1000f * dp -> if (velocity < 0) 1 else -1
        abs(dx) < minOf(width * 0.18f, 72f * dp) -> 0
        dx < 0 -> 1
        else -> -1
    }
}
