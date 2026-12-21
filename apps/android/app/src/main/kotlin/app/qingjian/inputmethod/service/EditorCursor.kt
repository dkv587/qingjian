package app.qingjian.inputmethod.service

import android.os.SystemClock
import android.view.KeyEvent
import android.view.inputmethod.InputConnection
import app.qingjian.inputmethod.panel.CursorMove

internal class EditorCursor {
    private var selectionAnchor = 0

    /**
     * 交给输入框当方向键处理：上下要按排版走（第一行再上是行首、最后一行再下是行尾），只有输入框自己算得出；
     * 选着时模拟按住 Shift 再按方向键，同接着实体键盘时的选字（文本框认的是按住的 Shift，不是按键事件上的标记），
     * 开头 / 结尾是 Ctrl + Home / End。
     * 走动的那头已经在最前（最后）时不再往前（往后）发：输入框不收的方向键系统拿去挪焦点，会跳到别的控件上、键盘也跟着收起。
     */
    fun move(connection: InputConnection, move: CursorMove, selecting: Boolean, selectionStart: Int, selectionEnd: Int) {
        if (!selecting || selectionStart == selectionEnd || selectionAnchor != selectionStart && selectionAnchor != selectionEnd) {
            selectionAnchor = selectionStart
        }
        val backward = move == CursorMove.LEFT || move == CursorMove.UP || move == CursorMove.START
        // 不选时有选区，方向键只是把它收起来，不会走到边上
        val collapsed = selectionStart == selectionEnd
        val atEdge = when {
            !selecting && !collapsed -> false
            backward -> (collapsed || selectionAnchor == selectionEnd) && connection.getTextBeforeCursor(1, 0).isNullOrEmpty()
            else -> (collapsed || selectionAnchor == selectionStart) && connection.getTextAfterCursor(1, 0).isNullOrEmpty()
        }
        if (atEdge) return
        val code = when (move) {
            CursorMove.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
            CursorMove.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
            CursorMove.UP -> KeyEvent.KEYCODE_DPAD_UP
            CursorMove.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
            CursorMove.START -> KeyEvent.KEYCODE_MOVE_HOME
            CursorMove.END -> KeyEvent.KEYCODE_MOVE_END
        }
        val shift = if (selecting) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
        val ctrl = if (move == CursorMove.START || move == CursorMove.END) KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON else 0
        val now = SystemClock.uptimeMillis()
        fun send(action: Int, key: Int, meta: Int) = connection.sendKeyEvent(KeyEvent(now, now, action, key, 0, meta))
        if (selecting) send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, shift)
        send(KeyEvent.ACTION_DOWN, code, shift or ctrl)
        send(KeyEvent.ACTION_UP, code, shift or ctrl)
        if (selecting) send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, 0)
    }
}
