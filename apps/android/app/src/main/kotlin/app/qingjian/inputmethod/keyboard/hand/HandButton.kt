//! 单手键盘侧栏的图文按钮。窄侧栏按可用宽度收小文字，点击格覆盖整行。

package app.qingjian.inputmethod.keyboard.hand

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.view.View
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.keyboard.Haptics
import app.qingjian.inputmethod.panel.base.Ink
import app.qingjian.inputmethod.panel.base.PanelIcons.Icon
import app.qingjian.inputmethod.theme.Palette

@SuppressLint("ViewConstructor")
internal class HandButton(
    context: Context,
    private val palette: Palette,
    private val icon: Icon,
    label: Int,
    action: () -> Unit,
) : View(context) {
    private val ink = Ink(palette, resources.displayMetrics.density)
    private val rect = RectF()
    private var pointRight = false
    private var title = context.getString(label)

    init {
        contentDescription = title
        setOnClickListener {
            Haptics.tap(context)
            action()
        }
    }

    fun direction(right: Boolean) {
        pointRight = right
        title = context.getString(if (right) R.string.hand_switch_right else R.string.hand_switch_left)
        contentDescription = title
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f
        val y = height / 2f
        if (isPressed) {
            rect.set(ink.dp(3f), ink.dp(2f), width - ink.dp(3f), height - ink.dp(2f))
            ink.round(canvas, rect, 12f, palette.functionalKey)
        }
        val color = palette.gloss
        val cy = y - ink.dp(8f)
        if (icon == Icon.KEYBOARD) {
            val sign = if (pointRight) 1 else -1
            ink.icon(canvas, icon, x - sign * ink.dp(3f), cy, 21f, color)
            ink.icon(canvas, if (pointRight) Icon.CHEVRON else Icon.BACK, x + sign * ink.dp(10f), cy, 15f, color)
        } else {
            ink.icon(canvas, icon, x, cy, 23f, color)
        }
        val size = 10.5f * ((width - ink.dp(4f)) / ink.measure(title, 10.5f)).coerceIn(0f, 1f)
        ink.text(canvas, title, size, color, x, y + ink.dp(13f))
    }
}
