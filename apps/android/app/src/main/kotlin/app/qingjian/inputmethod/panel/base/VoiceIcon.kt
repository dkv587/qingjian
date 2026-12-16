//! 空格与听写面板共用的七段声纹，尺寸按图标总宽度等比缩放。

package app.qingjian.inputmethod.panel.base

import android.graphics.Canvas
import android.graphics.Paint

internal object VoiceIcon {
    private val bars = floatArrayOf(4f, 11f, 20f, 13f, 5f, 9f, 3f)

    fun draw(canvas: Canvas, paint: Paint, cx: Float, cy: Float, width: Float, color: Int) {
        val unit = width / 23f
        val radius = unit
        paint.color = color
        for (i in bars.indices) {
            val x = cx + (i - 3) * 3.5f * unit
            val half = bars[i] * unit / 2
            canvas.drawRoundRect(x - radius, cy - half, x + radius, cy + half, radius, radius, paint)
        }
    }
}
