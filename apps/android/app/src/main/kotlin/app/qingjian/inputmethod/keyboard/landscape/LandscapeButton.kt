//! 横屏布局、悬浮和换边按钮，圆钮与原工具栏取相同的尺寸和颜色。

package app.qingjian.inputmethod.keyboard.landscape

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.View
import app.qingjian.inputmethod.panel.base.Ink
import app.qingjian.inputmethod.panel.base.PanelIcons.Icon
import app.qingjian.inputmethod.theme.Palette

@SuppressLint("ViewConstructor")
internal class LandscapeButton(
    context: Context,
    private val palette: Palette,
    private var icon: Icon,
    label: Int,
    action: () -> Unit,
) : View(context) {
    private val ink = Ink(palette, resources.displayMetrics.density)

    init {
        contentDescription = context.getString(label)
        setOnClickListener { action() }
    }

    fun update(next: Icon, label: Int) {
        if (next == icon) return
        icon = next
        contentDescription = context.getString(label)
        invalidate()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f + ink.dp(1.5f)
        if (icon == Icon.SWAP) {
            ink.icon(canvas, icon, cx, cy, 26f, if (isPressed) palette.brand else palette.gloss)
            return
        }
        ink.fill.color = palette.keyShadow
        ink.fill.alpha /= 2
        canvas.drawCircle(cx, cy + ink.dp(0.6f), ink.dp(16f), ink.fill)
        ink.fill.color = if (isPressed) palette.functionalKey else palette.surface
        canvas.drawCircle(cx, cy, ink.dp(16f), ink.fill)
        ink.icon(canvas, icon, cx, cy, 20f, palette.text)
    }
}
