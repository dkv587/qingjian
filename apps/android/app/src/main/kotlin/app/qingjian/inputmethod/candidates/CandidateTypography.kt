//! 候选条、联想词和展开选字共用的汉字样式。

package app.qingjian.inputmethod.candidates

import android.graphics.Canvas
import android.graphics.Paint

private const val HEIGHT_SCALE = 0.94f
private const val STROKE_EM = 0.016f

/** 只调整含汉字的候选，保留英文补全、数字和表情的原始比例。 */
internal fun containsHan(text: String): Boolean {
    var offset = 0
    while (offset < text.length) {
        val code = text.codePointAt(offset)
        if (Character.isIdeographic(code)) return true
        offset += Character.charCount(code)
    }
    return false
}

/** 量宽和排版结束后绕行中心缩放正文，差异字与整词共用同一基线。 */
internal inline fun Canvas.withCandidateStyle(text: String, cy: Float, paint: Paint, draw: () -> Unit) {
    if (!containsHan(text)) return draw()
    val count = save()
    val style = paint.style
    val stroke = paint.strokeWidth
    try {
        scale(1f, HEIGHT_SCALE, 0f, cy)
        paint.style = Paint.Style.FILL_AND_STROKE
        paint.strokeWidth = paint.textSize * STROKE_EM
        draw()
    } finally {
        paint.style = style
        paint.strokeWidth = stroke
        restoreToCount(count)
    }
}
