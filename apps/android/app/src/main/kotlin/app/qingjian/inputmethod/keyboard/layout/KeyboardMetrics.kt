package app.qingjian.inputmethod.keyboard.layout

import android.graphics.RectF

/** 键盘的尺寸与排版：行高跟着用户设的高度百分比走，其余按屏幕密度定死。 */
class KeyboardMetrics(
    val density: Float,
    heightPercent: Int,
    /** 键的圆角（点），来自主题；主题没写是 null。 */
    keyRadius: Float? = null,
    mist: Boolean = false,
) {
    var rowHeight = rowHeightFor(heightPercent)
        private set

    val gapX = 2.5f * density
    val gapY = 4f * density
    // 首排上方由工具栏留白，原有高度留在末排与系统导航区之间。
    private val bottomPadding = 4f * density
    val radius = (keyRadius ?: 7f) * density
    val shadowOffset = 1f * density
    private val edge = (if (mist) 4.5f else 2f) * density

    /** 100% 时键盘区的高度，拖动调高度时的位移按它换算成百分比。 */
    val baseHeight: Float get() = ROW_HEIGHT_DP * density * ROWS

    val height: Int get() = (bottomPadding + rowHeight * ROWS + gapY).toInt()

    fun setHeightPercent(percent: Int) {
        rowHeight = rowHeightFor(percent)
    }

    /**
     * 每行的键按 weight 分行宽；不满一行的居中，九宫格的前几行从拼音列右边排起。
     * 行多的（注音大千五行）不加高键盘，几行平分同样的高度。
     */
    fun layout(rows: List<List<Key>>, side: Boolean, width: Int): List<KeySlot> {
        if (width == 0) return emptyList()
        val unit = unit(width)
        val tall = (rows.lastOrNull()?.lastOrNull() as? Key.Enter)?.tall == true
        // 双行确认键和左侧拼音列与符号面板等宽，三列字母平分中间区域。
        val rail = if (tall) symbolRail(width, density) + 2 * gapX else KeyboardLayout.SIDE_WIDTH * unit
        val center = width - 2 * (edge + rail)
        val rowHeight = rowHeight * ROWS / maxOf(ROWS, rows.size)
        return rows.flatMapIndexed { row, keys ->
            val total = keys.sumOf { it.weight.toDouble() }.toFloat()
            var x = when {
                side && row < KeyboardLayout.SIDE_ROWS -> edge + rail
                else -> edge + unit * (KeyboardLayout.UNITS_PER_ROW - total) / 2
            }
            val top = row * rowHeight + gapY / 2
            keys.map { key ->
                val keyWidth = if (!tall) key.weight * unit else when (key) {
                    is Key.Digit -> center / 3
                    is Key.NumberPage, is Key.Language -> center * 0.23f
                    is Key.Space -> center * 0.54f
                    else -> rail
                }
                // 双行确认键只建一个触摸区域，覆盖原来 0 和回车两格。
                val keyTop = if (key is Key.Enter && key.tall) top - rowHeight else top
                KeySlot(key, RectF(x + gapX, keyTop, x + keyWidth - gapX, top + rowHeight - gapY))
                    .also { x += keyWidth }
            }
        }
    }

    fun sideBounds(firstKey: KeySlot) = RectF(
        edge + gapX, gapY / 2,
        firstKey.bounds.left - 2 * gapX,
        KeyboardLayout.SIDE_ROWS * rowHeight - gapY / 2,
    )

    private fun unit(width: Int) = (width - edge * 2) / KeyboardLayout.UNITS_PER_ROW

    private fun rowHeightFor(percent: Int) = ROW_HEIGHT_DP * density * percent / 100f

    companion object {
        fun symbolRail(width: Int, density: Float) = (width * 0.15f).coerceIn(48f * density, 76f * density)

        private const val ROWS = 4
        private const val ROW_HEIGHT_DP = 54f
    }
}
