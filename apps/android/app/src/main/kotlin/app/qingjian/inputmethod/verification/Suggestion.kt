//! 一次复制只提供一个操作，验证码由单独开关控制。

package app.qingjian.inputmethod.verification

import app.qingjian.inputmethod.core.store.PasteHint
import app.qingjian.inputmethod.core.store.PasteKind

data class Suggestion(val timestamp: Long, val hint: PasteHint, val masked: Boolean) {
    val expiresAt: Long get() = timestamp + 120_000L
    val isCode: Boolean get() = hint.kind == PasteKind.OTP

    fun enabled(codes: Boolean, smart: Boolean): Boolean =
        if (isCode) codes else smart && !masked
}
