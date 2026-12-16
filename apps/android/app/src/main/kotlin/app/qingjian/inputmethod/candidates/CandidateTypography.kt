//! 候选条与横屏分栏共用的候选正文样式。

package app.qingjian.inputmethod.candidates

import android.graphics.Paint

private const val STROKE_EM = 0.016f

/** 跳过纯表情及其组合符。键帽里的数字不算正文，混排词里的文字仍按候选样式画。 */
internal fun hasCandidateText(text: String): Boolean {
    var offset = 0
    while (offset < text.length) {
        val code = text.codePointAt(offset)
        offset += Character.charCount(code)
        if (Character.isSpaceChar(code) || Character.isWhitespace(code)) continue
        if (text.getOrNull(offset) == '\uFE0F' || text.getOrNull(offset) == '\u20E3') continue
        // 与 Android 候选条为彩色图案预留字宽的范围一致，另跳过连接符、键帽与旗帜标签。
        when (code) {
            in 0x1F000..0x1FAFF, in 0x2300..0x23FF, in 0x2600..0x27BF, in 0x2B00..0x2BFF,
            0xFE0F, 0x200D, 0x20E3, in 0xE0020..0xE007F -> continue
            else -> return true
        }
    }
    return false
}

/** 保留系统字体的原始字高，只在绘制候选正文时轻微加粗。 */
internal inline fun Paint.withCandidateStyle(text: String, draw: () -> Unit) {
    if (!hasCandidateText(text)) return draw()
    val oldStyle = style
    val oldStroke = strokeWidth
    try {
        style = Paint.Style.FILL_AND_STROKE
        strokeWidth = textSize * STROKE_EM
        draw()
    } finally {
        style = oldStyle
        strokeWidth = oldStroke
    }
}
