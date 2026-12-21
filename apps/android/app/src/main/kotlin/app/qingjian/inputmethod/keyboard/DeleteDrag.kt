package app.qingjian.inputmethod.keyboard

import kotlin.math.abs

/** 在第一次连删前锁定横滑或上滑。回到起点会取消选区，不能再转为上划清空。 */
internal class DeleteDrag {
    var pointer = -1
        private set
    var dragging = false
        private set
    private var vertical = false
    private var x = 0f
    private var y = 0f

    fun start(id: Int, x: Float, y: Float) {
        pointer = id
        vertical = false
        this.x = x
        this.y = y
    }

    fun move(x: Float, y: Float, density: Float): Int? {
        val left = (this.x - x) / density
        val up = (this.y - y) / density
        if (!dragging) {
            if (up >= 10 && up >= left) vertical = true
            if (vertical || pointer < 0 || left < 14 || left < abs(up) * 1.25f) return null
            dragging = true
        }
        return ((left + 3) / 14).toInt().coerceIn(0, 64)
    }

    fun reset() {
        dragging = false
        pointer = -1
    }
}
