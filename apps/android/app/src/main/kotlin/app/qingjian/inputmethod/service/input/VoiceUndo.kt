//! 听写纠错的单次撤销。只在同一个输入框、原光标位置且刚才的文字仍在时可用。

package app.qingjian.inputmethod.service.input

import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import app.qingjian.inputmethod.voice.VoiceFeedback

internal class VoiceUndo private constructor(
    private val connection: InputConnection,
    private val end: Int,
    private val corrected: String,
    private val original: String,
) {
    val change: String? get() = VoiceFeedback.change(original, corrected)

    fun restore(current: InputConnection?): Boolean {
        if (current !== connection || position(connection, corrected) != end) return false
        connection.beginBatchEdit()
        try {
            if (!connection.setSelection(end - corrected.length, end)) return false
            if (connection.getSelectedText(0)?.toString() != corrected) {
                connection.setSelection(end, end)
                return false
            }
            if (connection.commitText(original, 1)) return true
            connection.setSelection(end, end)
            return false
        } finally {
            connection.endBatchEdit()
        }
    }

    companion object {
        fun capture(connection: InputConnection, corrected: String, original: String): VoiceUndo? {
            if (corrected.isEmpty() || corrected == original) return null
            val end = position(connection, corrected) ?: return null
            return VoiceUndo(connection, end, corrected, original)
        }

        private fun position(connection: InputConnection, corrected: String): Int? {
            val snapshot = connection.getExtractedText(ExtractedTextRequest().apply {
                hintMaxChars = corrected.length + 32
            }, 0) ?: return null
            if (snapshot.selectionStart != snapshot.selectionEnd) return null
            val end = snapshot.selectionEnd
            val text = snapshot.text ?: return null
            if (end !in corrected.length..text.length) return null
            if (text.subSequence(end - corrected.length, end).toString() != corrected) return null
            return snapshot.startOffset + end
        }
    }
}
