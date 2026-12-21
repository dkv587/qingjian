//! 粘贴与关闭分开命中，标签只显示动作，不预览剪贴板正文。

package app.qingjian.inputmethod.service

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.core.store.PasteKind
import app.qingjian.inputmethod.panel.base.PanelIcons
import app.qingjian.inputmethod.theme.Palette

internal class PasteChip(
    context: Context,
    private val palette: Palette,
    kind: PasteKind,
    paste: () -> Unit,
    dismiss: () -> Unit,
) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).toInt()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = context.getString(when (kind) {
        PasteKind.LINK -> R.string.smart_paste_link
        PasteKind.PHONE -> R.string.smart_paste_phone
        PasteKind.TRACKING -> R.string.smart_paste_tracking
        PasteKind.TEXT -> R.string.smart_paste_text
        PasteKind.DELIVERY, PasteKind.OTP -> error("Verification codes have a separate action")
    })
    private val compact = when (kind) {
        PasteKind.PHONE -> context.getString(R.string.smart_paste_phone_short)
        PasteKind.TRACKING -> context.getString(R.string.smart_paste_tracking_short)
        else -> label
    }
    private var showIcon = true
    private val action = TextView(context).apply {
        text = label
        contentDescription = label
        textSize = 14f
        setTextColor(palette.text)
        gravity = Gravity.CENTER
        setSingleLine()
        ellipsize = TextUtils.TruncateAt.END
        background = ripple()
        setOnClickListener { paste() }
        isFocusable = false
    }

    private fun ripple() = RippleDrawable(ColorStateList.valueOf(palette.accent), null, null)

    init {
        orientation = HORIZONTAL
        layoutDirection = LAYOUT_DIRECTION_LTR
        background = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            setColor(palette.surface)
        }
        clipToOutline = true
        addView(action, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(View(context).apply {
            contentDescription = context.getString(R.string.smart_paste_dismiss)
            background = ripple()
            setOnClickListener { dismiss() }
            isFocusable = false
        }, LayoutParams(dp(42), LayoutParams.MATCH_PARENT))
    }

    /** 按单手键盘的实际可用宽度依次省去图标、缩短标签。关闭按钮始终保留 42dp。 */
    fun fit(available: Int) {
        val fullWidth = dp(94) + action.paint.measureText(label).toInt() + 1
        val width = minOf(fullWidth, available)
        showIcon = width == fullWidth
        val room = width - dp(54)
        val shown = when {
            showIcon || action.paint.measureText(label) < room -> label
            action.paint.measureText(compact) < room -> compact
            else -> context.getString(R.string.smart_paste_short)
        }
        if (action.text != shown) action.text = shown
        action.setPadding(dp(if (showIcon) 38 else 6), 0, dp(if (showIcon) 14 else 6), 0)
        layoutParams.width = width
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val cy = height / 2f
        val split = action.right.toFloat()
        if (showIcon) {
            ink.color = palette.brand
            PanelIcons.draw(canvas, PanelIcons.Icon.CLIPBOARD, dp(21).toFloat(), cy, dp(20).toFloat(), ink)
        }
        ink.color = palette.gloss
        ink.alpha = 70
        ink.strokeWidth = density
        canvas.drawLine(split, cy - dp(9), split, cy + dp(9), ink)
        ink.color = palette.gloss
        val x = split + dp(20)
        val r = 4.5f * density
        ink.strokeWidth = 1.7f * density
        ink.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(x - r, cy - r, x + r, cy + r, ink)
        canvas.drawLine(x - r, cy + r, x + r, cy - r, ink)
    }
}
