package app.qingjian.inputmethod.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import app.qingjian.inputmethod.panel.base.PanelIcons
import app.qingjian.inputmethod.settings.BottomAction
import app.qingjian.inputmethod.theme.Palette

/** 全面屏快捷键只占操作条本身，系统导航区由外层 InputPanel 留出。 */
@SuppressLint("ViewConstructor")
class BottomActionsView(
    context: Context,
    palette: Palette,
    private val left: BottomAction,
    private val right: BottomAction,
    private val onAction: (BottomAction) -> Unit,
) : View(context) {
    private val density = resources.displayMetrics.density
    private val stripHeight = 40f * density
    private val slotWidth = 72f * density
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.gloss }

    init {
        setBackgroundColor(palette.board)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), stripHeight.toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val cy = height / 2f
        left.icon?.let { PanelIcons.draw(canvas, it, slotWidth / 2, cy, 24 * density, stroke) }
        right.icon?.let { PanelIcons.draw(canvas, it, width - slotWidth / 2, cy, 24 * density, stroke) }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP && event.y >= 0 && event.y < height) {
            when {
                event.x < slotWidth -> onAction(left)
                event.x > width - slotWidth -> onAction(right)
            }
        }
        return true
    }
}
