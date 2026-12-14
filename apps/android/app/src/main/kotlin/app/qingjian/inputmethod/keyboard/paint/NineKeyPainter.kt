//! 拼音九键的键面和拼音列。按键位置与手势命中仍用 KeyboardMetrics 给出的同一组边界。

package app.qingjian.inputmethod.keyboard.paint

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import app.qingjian.inputmethod.keyboard.SideColumn
import app.qingjian.inputmethod.keyboard.layout.Key
import app.qingjian.inputmethod.keyboard.layout.KeySlot
import app.qingjian.inputmethod.theme.Palette

internal class NineKeyPainter(private val palette: Palette, private val dp: Float, private val scale: Float) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val letters = Paint(ink).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val divider = Paint().apply {
        color = palette.text
        alpha = 26
        strokeWidth = (0.5f * dp).coerceAtLeast(1f)
    }
    private val glyph = Rect()

    fun drawLabel(canvas: Canvas, slot: KeySlot, label: String, partner: String) {
        val key = slot.key
        val b = slot.bounds
        val x = b.centerX()
        val y = b.centerY()
        val width = b.width() - 6 * dp
        when {
            key is Key.Digit -> {
                // 按最长一组字母统一缩放。窄屏或低键盘时，给右上角的上滑数字留出高度。
                val cap = minOf(19f * dp * scale, b.height() * 0.49f)
                letters.textSize = cap
                val size = cap * (width / letters.measureText("WXYZ")).coerceIn(0f, 1f)
                val split = key.digit == '1'
                val main = if (split) minOf(size, 16 * dp * scale) else size
                draw(canvas, label, x, y + b.height() * 0.065f, main, palette.text, if (split) ink else letters)
                val hint = minOf(11f * dp, b.height() * 0.25f)
                draw(canvas, key.digit.toString(), b.right - 10 * dp, b.top + hint * 0.94f, hint, palette.gloss)
            }
            key is Key.Language && partner.isNotEmpty() -> {
                val unit = minOf(dp * scale, width / 36f, b.height() / 28f)
                draw(canvas, label, x - 9 * unit, y, 16 * unit, palette.text)
                ink.color = palette.gloss
                ink.strokeWidth = unit
                canvas.drawLine(x, y + 6 * unit, x + 4 * unit, y - 6 * unit, ink)
                draw(canvas, partner, x + 12 * unit, y + unit, 12 * unit, palette.gloss)
            }
            else -> {
                val size = when (key) {
                    is Key.Space -> 14f
                    is Key.Text -> 19f
                    else -> 15f
                }
                val color = when (key) {
                    is Key.Space -> palette.gloss
                    is Key.Enter -> palette.onBrand
                    else -> palette.text
                }
                fitted(canvas, label, x, y, size * scale * dp, width, color)
            }
        }
    }

    fun drawSide(canvas: Canvas, side: SideColumn) {
        val b = side.bounds
        val x = b.centerX()
        side.visibleItems { item, cy ->
            val line = cy + side.itemHeight / 2
            if (line < b.bottom - dp) {
                canvas.drawLine(b.left + 9 * dp, line, b.right - 9 * dp, line, divider)
            }
            val size = minOf(17 * dp * scale, side.itemHeight * 0.66f)
            if (item.length == 1 && !item.first().isLetterOrDigit()) {
                // 全角逗号、句号的字形只占字框一角，按实际墨迹居中。
                ink.textSize = size
                ink.color = palette.text
                ink.textAlign = Paint.Align.LEFT
                ink.getTextBounds(item, 0, item.length, glyph)
                canvas.drawText(item, x - glyph.exactCenterX(), cy - glyph.exactCenterY(), ink)
                ink.textAlign = Paint.Align.CENTER
            } else {
                fitted(canvas, item, x, cy, size, b.width() - 4 * dp, palette.text)
            }
        }
    }

    private fun fitted(canvas: Canvas, value: String, x: Float, y: Float, size: Float, width: Float, color: Int) {
        ink.textSize = size
        draw(canvas, value, x, y, size * (width / ink.measureText(value)).coerceIn(0f, 1f), color)
    }

    private fun draw(canvas: Canvas, value: String, x: Float, y: Float, size: Float, color: Int, paint: Paint = ink) {
        paint.textSize = size
        paint.color = color
        canvas.drawText(value, x, y - (paint.ascent() + paint.descent()) / 2, paint)
    }
}
