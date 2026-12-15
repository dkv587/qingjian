//! 九键和普通全键盘的键面。字母共用基线，数字、标点按字形居中。

package app.qingjian.inputmethod.keyboard.paint

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import app.qingjian.inputmethod.keyboard.SideColumn
import app.qingjian.inputmethod.keyboard.layout.Key
import app.qingjian.inputmethod.keyboard.layout.LetterKeyStyle
import app.qingjian.inputmethod.theme.Palette

internal class LetterKeyPainter(private val palette: Palette, private val dp: Float, private val scale: Float) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val divider = Paint().apply {
        color = palette.text
        alpha = 26
        strokeWidth = (0.5f * dp).coerceAtLeast(1f)
    }
    private val glyph = Rect()

    fun drawLabel(canvas: Canvas, b: RectF, style: LetterKeyStyle, key: Key, label: String, partner: String) {
        val x = b.centerX()
        val y = b.centerY()
        val width = b.width() - 6 * dp
        val h = b.height()
        when {
            key is Key.Space && key.flick != null -> {
                val unit = minOf(dp, h / 28f)
                ink.color = palette.text
                for (i in -3..3) {
                    val half = when (kotlin.math.abs(i)) {
                        0 -> 9f
                        1 -> 5.5f
                        2 -> 4f
                        else -> 1.8f
                    } * unit
                    val cx = x + i * 3.4f * unit
                    canvas.drawRoundRect(cx - unit, y - half, cx + unit, y + half, unit, unit, ink)
                }
                centered(canvas, "0", b.right - 9.5f * dp, b.top + style.hintCenter(h), style.hintSize(dp, h), palette.gloss, 164)
            }
            key is Key.Digit ->
                drawLetter(canvas, b, style, label, key.digit.toString(), key.digit == '1' && label == key.letters)
            key is Key.Letter ->
                drawLetter(canvas, b, style, label, key.hint, false)
            key is Key.Language && partner.isNotEmpty() -> {
                // 左上是当前语言，右下是轻触后切换的语言。
                val unit = minOf(dp * scale, width / 23f, h / 26f)
                centered(canvas, label, x - 5 * unit, y - 5 * unit, 13 * unit, palette.text)
                centered(canvas, partner, x + 6 * unit, y + 6 * unit, 10.5f * unit, palette.gloss)
            }
            key is Key.Text && label.length == 1 && label[0] in "，。,." ->
                centered(canvas, label, x, y, minOf(20 * scale * dp, h * 0.7f), palette.text)
            else -> {
                val size = when (key) {
                    is Key.Space -> 13f
                    is Key.Text -> 18f
                    else -> 15f
                }
                val color = when (key) {
                    is Key.Space -> palette.gloss
                    is Key.Enter -> palette.onBrand
                    else -> palette.text
                }
                draw(canvas, label, x, y, fit(label, minOf(size * scale * dp, h * 0.52f), width), color)
            }
        }
    }

    private fun drawLetter(canvas: Canvas, b: RectF, style: LetterKeyStyle, label: String, hint: String, split: Boolean) {
        val h = b.height()
        val nine = style == LetterKeyStyle.NINE
        // 按最宽的一组统一缩放，避免 WXYZ 比 ABC 小一档。
        val widest = when {
            split -> label
            nine -> "WXYZ"
            else -> "W"
        }
        val size = fit(widest, style.mainSize(dp, scale, h, split), b.width() - 6 * dp)
        draw(canvas, label, b.centerX(), b.top + style.mainCenter(dp, scale, h), size, palette.text)
        if (hint.isEmpty()) return
        val x = if (nine) b.right - 9.5f * dp else b.centerX()
        val alpha = if (palette.dark) 205 else 164
        centered(canvas, hint, x, b.top + style.hintCenter(h), style.hintSize(dp, h), palette.gloss, alpha)
    }

    fun drawSide(canvas: Canvas, side: SideColumn) {
        val b = side.bounds
        val x = b.centerX()
        side.visibleItems { item, cy ->
            val line = cy + side.itemHeight / 2
            if (line < b.bottom - dp) {
                canvas.drawLine(b.left + 6 * dp, line, b.right - 6 * dp, line, divider)
            }
            if (item.length == 1 && !item.first().isLetterOrDigit()) {
                centered(canvas, item, x, cy, minOf(16 * dp * scale, side.itemHeight * 0.66f), palette.text)
            } else {
                val size = minOf(14 * dp * scale, side.itemHeight * 0.66f)
                draw(canvas, item, x, cy, fit(item, size, b.width() - 4 * dp), palette.text)
            }
        }
    }

    private fun fit(value: String, size: Float, width: Float): Float {
        ink.textSize = size
        return size * (width / ink.measureText(value)).coerceIn(0f, 1f)
    }

    private fun draw(canvas: Canvas, value: String, x: Float, y: Float, size: Float, color: Int) {
        ink.textSize = size
        ink.color = color
        canvas.drawText(value, x, y - (ink.ascent() + ink.descent()) / 2, ink)
    }

    /** 引号、下划线和全角标点只占字框的一部分，按实际墨迹对齐。 */
    private fun centered(canvas: Canvas, value: String, x: Float, y: Float, size: Float, color: Int, alpha: Int = 255) {
        ink.textSize = size
        ink.color = color
        ink.alpha = ink.alpha * alpha / 255
        ink.textAlign = Paint.Align.LEFT
        ink.getTextBounds(value, 0, value.length, glyph)
        canvas.drawText(value, x - glyph.exactCenterX(), y - glyph.exactCenterY(), ink)
        ink.textAlign = Paint.Align.CENTER
    }
}
