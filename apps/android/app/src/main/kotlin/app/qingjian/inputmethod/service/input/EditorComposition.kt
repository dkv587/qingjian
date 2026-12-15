package app.qingjian.inputmethod.service.input

import android.view.inputmethod.InputConnection
import app.qingjian.inputmethod.core.frame.Frame

/** 输入框里的组合文字。只记实际发给应用的内容，候选条上的拼音由 Composer 独立保留。 */
internal class EditorComposition {
    private val sent = ArrayDeque<String>()
    private var restarted = false

    val active: Boolean get() = sent.isNotEmpty()

    fun reset() {
        sent.clear()
        restarted = false
    }

    fun resume() {
        restarted = active
    }

    fun apply(connection: InputConnection, frame: Frame, stripOnlyPinyin: Boolean) {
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
                connection.setComposingText("", 1)
                connection.finishComposingText()
                reset()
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
