//! 发送键长按判定。抬手按事件时间再确认一次，避免主线程忙时误发消息。

package app.qingjian.inputmethod.keyboard

import android.view.inputmethod.EditorInfo

internal class SendHold {
    var pointer = -1
        private set
    private var started = 0L

    fun start(id: Int, time: Long) {
        pointer = id
        started = time
    }

    fun reset() {
        pointer = -1
    }

    fun longEnough(time: Long) = pointer >= 0 && time - started >= DELAY_MS

    companion object {
        const val DELAY_MS = 400L

        fun supports(imeOptions: Int) =
            imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION == 0 &&
                imeOptions and EditorInfo.IME_MASK_ACTION == EditorInfo.IME_ACTION_SEND
    }
}
