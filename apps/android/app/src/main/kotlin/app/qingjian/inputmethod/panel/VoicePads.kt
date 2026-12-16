//! 两段弧的绘制和手势判定共用同一条圆心线。横屏时限制弧的落差，给下方的松手区域留白。

package app.qingjian.inputmethod.panel

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal class VoicePads(width: Float, height: Float) {
    val center = width / 2
    val top = height * 0.575f
    val thickness = minOf(height * 0.21f, width * 0.17f)
    val radius = maxOf(width * 1.35f, width * width / (1.55f * height))
    private val inner = asin((width * 0.04f + thickness / 2) / radius)
    private val outer = asin((width * 0.47f - thickness / 2) / radius)
    val start = Math.toDegrees(inner.toDouble()).toFloat()
    val end = Math.toDegrees(outer.toDouble()).toFloat()
    val angle = (start + end) / 2
    val labelOffset = radius * sin((inner + outer) / 2)
    val labelY = top + radius * (1 - cos((inner + outer) / 2))

    // 到最近弧点（含两端圆帽）的距离，中央留空；手指滑回空格处能可靠取消选中。
    fun contains(x: Float, y: Float): Boolean {
        val dx = abs(x - center)
        val dy = top + radius - y
        val theta = atan2(dx, dy).coerceIn(inner, outer)
        return hypot(dx - radius * sin(theta), dy - radius * cos(theta)) <= thickness * 0.56f
    }
}
