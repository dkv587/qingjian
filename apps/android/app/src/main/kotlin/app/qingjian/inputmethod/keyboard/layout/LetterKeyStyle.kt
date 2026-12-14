//! 普通字母键的排版。只描述键面内的尺寸，不参与触摸区域计算。

package app.qingjian.inputmethod.keyboard.layout

internal enum class LetterKeyStyle(val insetDp: Float, private val sizeDp: Float, private val centerY: Float) {
    NINE(1f, 18f, 0.5f),
    QWERTY(2.5f, 18.5f, 0.56f);

    // 角标不跟键面字号放大。低键盘时按可用高度限制两行，分词的汉字比等字号的字母高。
    fun hintCenter(height: Float) = height * 0.195f

    fun hintSize(dp: Float, height: Float) = minOf(9.5f * dp, height * 0.235f)

    fun mainSize(dp: Float, scale: Float, height: Float, split: Boolean) =
        if (split) minOf(14.5f * dp * scale, height * 0.43f)
        else minOf(sizeDp * dp * scale, height * 0.54f)

    // 键盘较矮时整行一起往下让，分词和字母保持对齐。
    fun mainCenter(dp: Float, scale: Float, height: Float): Float {
        val clearance = hintCenter(height) + hintSize(dp, height) * 0.5f + 1.5f * dp
        return maxOf(height * centerY, clearance + mainSize(dp, scale, height, false) * 0.4f)
    }

    companion object {
        fun of(rows: List<List<Key>>): LetterKeyStyle? {
            when (rows.firstOrNull()?.firstOrNull()) {
                is Key.Digit -> return NINE
                is Key.Letter -> Unit
                else -> return null
            }
            // 双拼的声韵母和上滑 Shift 占用三行，整页沿用双拼的排版。
            val shuangpin = rows.any { row ->
                row.any { it is Key.Letter && (it.flickShift || it.initial.isNotEmpty() || it.finals.isNotEmpty()) }
            }
            return if (shuangpin) null else QWERTY
        }
    }
}
