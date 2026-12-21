//! 收件信息分项只显示字段名称，窄屏可左右滑动。正文在点选后才读取。
package app.qingjian.inputmethod.service

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.theme.Palette

internal class DeliveryChip(
    context: Context,
    palette: Palette,
    phoneOnly: Boolean,
    paste: (Int) -> Unit,
    dismiss: () -> Unit,
) : LinearLayout(context) {
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    init {
        orientation = HORIZONTAL
        layoutDirection = LAYOUT_DIRECTION_LTR
        background = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            setColor(palette.surface)
        }
        clipToOutline = true
        fun button(label: Int, close: Boolean = false, action: () -> Unit) {
            addView(TextView(context).apply {
                text = if (close) "×" else context.getString(label)
                contentDescription = context.getString(label)
                gravity = Gravity.CENTER
                textSize = if (close) 20f else 14f
                setTextColor(if (close) palette.gloss else palette.text)
                minWidth = dp(42)
                setPadding(dp(8), 0, dp(8), 0)
                setSingleLine()
                isFocusable = false
                setOnClickListener { action() }
            }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        }
        if (phoneOnly) {
            button(R.string.smart_paste_phone) { paste(1) }
        } else {
            button(R.string.delivery_name) { paste(0) }
            button(R.string.delivery_phone) { paste(1) }
            button(R.string.delivery_address) { paste(2) }
            button(R.string.delivery_all) { paste(-1) }
        }
        button(R.string.smart_paste_dismiss, true, dismiss)
    }
}
