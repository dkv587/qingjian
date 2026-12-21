package app.qingjian.inputmethod.service.input

import android.view.inputmethod.InputConnection
import app.qingjian.inputmethod.core.frame.Frame

/** 输入框里的组合文字。只记实际发给应用的内容，候选条上的拼音由 Composer 独立保留。 */
internal class EditorComposition {
    private val sent = ArrayDeque<String>()
    private var restarted = false
    private var removedHeldWord = false
    private var pendingClearCheck = false

    val active: Boolean get() = sent.isNotEmpty()

    fun reset() {
        sent.clear()
        restarted = false
        pendingClearCheck = false
        removedHeldWord = false
    }

    fun expectRetraction() {
        removedHeldWord = true
    }

    fun resume() {
        restarted = active
    }

    /** 发送后有的应用只报告光标归零，有的直接重启输入连接。移到行首和空框起拼都要保留拼音。 */
    fun wasCleared(connection: InputConnection?, previousEnd: Int, start: Int, end: Int): Boolean {
        val check = !removedHeldWord && (previousEnd > 0 || pendingClearCheck)
        removedHeldWord = false
        pendingClearCheck = false
        if (!check || start != 0 || end != 0) return false

        // 连续重启时前一个连接可能已经失效。等下一次回调再确认，不能把 null 当作空串。
        pendingClearCheck = true
        val before = connection?.getTextBeforeCursor(1, 0) ?: return false
        val empty = before.isEmpty() && (connection.getTextAfterCursor(1, 0) ?: return false).isEmpty()
        pendingClearCheck = false
        return empty
    }

    fun apply(connection: InputConnection, frame: Frame, stripOnlyPinyin: Boolean) {
        pendingClearCheck = false
        val visible = if (stripOnlyPinyin) frame.heldText else frame.preedit
        // 未选词时连空串都不能写，否则会删除应用里已有的选区。
        if (frame.commit.isEmpty() && frame.replace == 0 && visible == sent.lastOrNull().orEmpty()) return

        connection.beginBatchEdit()
        try {
            if (restarted) {
                dropStalePreedit(connection)
                reset()
            }
            if (frame.replace > 0) connection.deleteSurroundingText(frame.replace, 0)
            if (frame.commit.isNotEmpty()) {
                connection.commitText(frame.commit, 1)
                reset()
            }
            if (visible.isNotEmpty()) {
                connection.setComposingText(visible, 1)
                sent.addLast(visible)
                if (sent.size > HISTORY_SIZE) sent.removeFirst()
            } else if (active) {
                // 退格撤回分次选好的字也会使光标归零，剩余拼音仍属于当前组句。
                reset()
                removedHeldWord = stripOnlyPinyin && frame.preedit.isNotEmpty()
                connection.setComposingText("", 1)
                connection.finishComposingText()
            }
        } finally {
            connection.endBatchEdit()
        }
    }

    /** 有的应用在修改后 restartInput，原组合文字成了普通文字。等新连接可用再认光标前的版本。 */
    private fun dropStalePreedit(connection: InputConnection) {
        val before = connection.getTextBeforeCursor(sent.maxOf { it.length }, 0)?.toString() ?: return
        val stale = sent.filter { before.endsWith(it) }.maxByOrNull { it.length } ?: return
        connection.deleteSurroundingText(stale.length, 0)
    }

    private companion object {
        /** 快打时应用可能还停在前几版。 */
        const val HISTORY_SIZE = 8
    }
}
