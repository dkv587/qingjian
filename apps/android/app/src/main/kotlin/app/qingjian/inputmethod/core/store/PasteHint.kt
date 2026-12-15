//! Core 返回的剪贴板类别。只有验证码需要带回提取的数字。

package app.qingjian.inputmethod.core.store

import app.qingjian.inputmethod.core.Native
import org.json.JSONObject

data class PasteHint(
    val kind: PasteKind,
    val code: String? = null,
    val contextual: Boolean = false,
) {
    companion object {
        fun detect(text: String): PasteHint? = runCatching {
            val json = Native.detectPaste(text) ?: return null
            val result = JSONObject(json)
            val kind = PasteKind.valueOf(result.getString("kind"))
            if (kind == PasteKind.OTP) PasteHint(kind, result.getString("code"), result.getBoolean("contextual"))
            else PasteHint(kind)
        }.getOrNull()
    }
}
