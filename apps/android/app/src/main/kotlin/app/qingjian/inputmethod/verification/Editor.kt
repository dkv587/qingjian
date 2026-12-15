//! 验证码提示适用的编辑框，不把电话号码、密码与私密输入当作验证码。

package app.qingjian.inputmethod.verification

import android.text.InputType
import android.view.inputmethod.EditorInfo
import app.qingjian.inputmethod.core.store.PasteKind

fun acceptsVerificationCode(inputType: Int, imeOptions: Int): Boolean {
    if (imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0) return false
    val variation = inputType and InputType.TYPE_MASK_VARIATION
    return when (inputType and InputType.TYPE_MASK_CLASS) {
        InputType.TYPE_CLASS_NUMBER -> variation != InputType.TYPE_NUMBER_VARIATION_PASSWORD
        InputType.TYPE_CLASS_TEXT -> variation !in setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_URI,
        )
        else -> false
    }
}

/** 电话框只提示手机号，网址框只提示链接。普通粘贴不会在密码、隐私、邮箱和数字框里冒出。 */
fun acceptsPaste(inputType: Int, imeOptions: Int, kind: PasteKind): Boolean {
    if (kind == PasteKind.OTP) return acceptsVerificationCode(inputType, imeOptions)
    if (imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0) return false
    return when (inputType and InputType.TYPE_MASK_CLASS) {
        InputType.TYPE_CLASS_PHONE -> kind == PasteKind.PHONE
        InputType.TYPE_CLASS_TEXT -> when (inputType and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_URI -> kind == PasteKind.LINK
            else -> acceptsVerificationCode(inputType, imeOptions)
        }
        else -> false
    }
}
