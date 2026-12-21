//! 将本次复制的快捷操作接到输入框，统一处理显示、点击和过期。

package app.qingjian.inputmethod.verification

import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.text.InputType
import app.qingjian.inputmethod.core.Native
import app.qingjian.inputmethod.core.store.PasteKind
import android.os.Looper
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.service.InputPanel

class Presenter(
    private val service: InputMethodService,
    private val panel: () -> InputPanel?,
    private val editingInternally: () -> Boolean,
    private val textFor: (Suggestion) -> String?,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val refreshLater = Runnable { refresh() }

    fun start() {
        Inbox.onChanged = ::refresh
    }

    fun stop() {
        Inbox.onChanged = null
        hide()
    }

    fun hide() {
        handler.removeCallbacks(refreshLater)
        panel()?.inlineSuggestions?.clearSuggestion()
    }

    fun onTyping() {
        val item = Inbox.current() ?: return
        if (!item.isCode && canOffer(item)) Inbox.consume(item)
    }

    private fun phoneField() = service.currentInputEditorInfo?.let {
        it.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_PHONE
    } == true

    private fun canOffer(item: Suggestion): Boolean {
        val info = service.currentInputEditorInfo ?: return false
        val kind = if (item.hint.kind == PasteKind.DELIVERY && phoneField()) PasteKind.PHONE else item.hint.kind
        return panel() != null && service.isInputViewShown && !editingInternally() &&
            acceptsPaste(info.inputType, info.imeOptions, kind)
    }

    fun refresh() {
        handler.removeCallbacks(refreshLater)
        val item = Inbox.current()
        if (item == null || !canOffer(item)) {
            hide()
            return
        }
        val host = panel()?.inlineSuggestions ?: return
        val action = {
            if (canOffer(item) && panel()?.bar?.acceptsSuggestions == true) {
                val text = textFor(item)
                if (text == null || service.currentInputConnection?.commitText(text, 1) == true) {
                    Inbox.consume(item)
                }
            }
        }
        if (item.hint.kind == PasteKind.DELIVERY) {
            host.showDelivery(phoneField(), paste = { index ->
                if (!canOffer(item) || panel()?.bar?.acceptsSuggestions != true ||
                    (phoneField() && index != 1)) return@showDelivery
                if (index == -1) {
                    action()
                } else {
                    val field = textFor(item)?.let { Native.deliveryField(it, index) }
                    if (field == null) Inbox.consume(item)
                    else service.currentInputConnection?.commitText(field, 1)
                }
            }, dismiss = { Inbox.consume(item) })
        } else if (item.isCode) {
            val label = if (item.masked) service.getString(R.string.verification_code_masked)
                else service.getString(R.string.otp_suggestion, item.hint.code)
            host.showOtp(label, action)
        } else {
            host.showPaste(item.hint.kind, action) { Inbox.consume(item) }
        }
        handler.postDelayed(refreshLater, (item.expiresAt - System.currentTimeMillis()).coerceAtLeast(1))
    }
}
