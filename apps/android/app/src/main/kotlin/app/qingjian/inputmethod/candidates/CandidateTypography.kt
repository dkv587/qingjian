//! 候选条、联想词和展开选字共用的汉字样式。

package app.qingjian.inputmethod.candidates

import android.graphics.Paint

private const val STROKE_EM = 0.016f

/** 只给含汉字的候选加描边。 */
internal fun containsHan(text: String): Boolean {
    var offset = 0
    while (offset < text.length) {
        val code = text.codePointAt(offset)
        if (Character.isIdeographic(code)) return true
        offset += Character.charCount(code)
    }
    return false
}

/** 保留系统字体的原始字高，只在绘制候选正文时轻微加粗。 */
internal inline fun Paint.withCandidateStyle(text: String, draw: () -> Unit) {
    if (!containsHan(text)) return draw()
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
