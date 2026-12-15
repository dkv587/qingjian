package app.qingjian.inputmethod.service.floating

import app.qingjian.inputmethod.settings.FloatingKeyboard.Placement

/** 输入法窗口里可拖动的区域。所有位移用屏幕像素计算，保存时才换回相对位置和 dp。 */
internal class FloatingBounds(
    private val width: Float,
    private val height: Float,
    private val density: Float,
    private val ratio: Float,
) {
    private val maxWidth = minOf(width, height / ratio, 480f * density).coerceAtLeast(1f)
    private val minWidth = minOf(236f * density, maxWidth)

    fun pixels(p: Placement) = (p.widthDp * density).coerceIn(minWidth, maxWidth)
    fun left(p: Placement) = (width - pixels(p)).coerceAtLeast(0f) * p.x
    fun top(p: Placement) = (height - pixels(p) * ratio).coerceAtLeast(0f) * p.y

    private fun fraction(offset: Float, room: Float, fallback: Float) =
        if (room < 1f) fallback else (offset / room).coerceIn(0f, 1f)

    /** 从底角拖动时固定对侧的顶角，到边界后允许整窗平移。 */
    fun drag(from: Placement, dx: Float, dy: Float, corner: Int): Placement {
        val initial = pixels(from)
        val change = if (corner == 0) 0f else (corner * dx + ratio * dy) / (1f + ratio * ratio)
        val next = (initial + change).coerceIn(minWidth, maxWidth)
        val x = left(from) + when {
            corner == 0 -> dx
            corner < 0 -> initial - next
            else -> 0f
        }
        val y = top(from) + if (corner == 0) dy else 0f
        return Placement(
            fraction(x, width - next, from.x),
            fraction(y, height - next * ratio, from.y),
            if (corner == 0) from.widthDp else next / density,
        )
    }
}
