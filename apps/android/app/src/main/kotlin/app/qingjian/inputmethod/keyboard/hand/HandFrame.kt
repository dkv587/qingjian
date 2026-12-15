//! 单手键盘与侧栏。整块内容按实际宽度排版，触摸坐标由父视图转换，系统导航区不参与缩放。

package app.qingjian.inputmethod.keyboard.hand

import android.annotation.SuppressLint
import android.view.View
import android.widget.FrameLayout
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.panel.base.PanelIcons.Icon
import app.qingjian.inputmethod.theme.Palette

@SuppressLint("ViewConstructor")
internal class HandFrame(
    private val board: View,
    palette: Palette,
    private val header: Int,
    private var mode: HandMode,
    private var percent: Int,
    select: (HandMode) -> Unit,
    adjust: () -> Unit,
) : FrameLayout(board.context) {
    /** 设置、工具等面板需要完整的窗口宽度，关闭时保持原来的单手设置。 */
    var fullPanel = false
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    private val density = resources.displayMetrics.density
    private val swap = HandButton(context, palette, Icon.KEYBOARD, R.string.hand_switch_left) {
        select(if (mode == HandMode.LEFT) HandMode.RIGHT else HandMode.LEFT)
    }
    private val controls = listOf(
        HandButton(context, palette, Icon.FULL_SIZE, R.string.hand_restore) { select(HandMode.STANDARD) },
        HandButton(context, palette, Icon.ADJUST, R.string.hand_adjust, adjust),
        swap,
    )

    init {
        clipChildren = false
        addView(board)
        controls.forEach { addView(it) }
        update(mode, percent)
    }

    fun update(next: HandMode, widthPercent: Int) {
        mode = next
        percent = widthPercent
        swap.direction(mode == HandMode.LEFT)
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val total = MeasureSpec.getSize(widthMeasureSpec)
        val w = if (fullPanel) total else mode.boardWidth(total, density, percent)
        board.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), heightMeasureSpec)
        val h = board.measuredHeight
        val buttonWidth = minOf(total - w, (96 * density).toInt())
        val buttonHeight = ((h - header) / controls.size).coerceAtLeast(0)
        controls.forEach {
            it.visibility = if (buttonWidth == 0) GONE else VISIBLE
            if (buttonWidth > 0) it.measure(
                MeasureSpec.makeMeasureSpec(buttonWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(buttonHeight, MeasureSpec.EXACTLY),
            )
        }
        setMeasuredDimension(total, h)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val spare = width - board.measuredWidth
        val x = if (mode == HandMode.RIGHT) spare else 0
        board.layout(x, 0, x + board.measuredWidth, height)
        if (spare == 0) return
        val bw = swap.measuredWidth
        val bx = if (mode == HandMode.RIGHT) spare - bw else board.measuredWidth
        controls.forEachIndexed { i, button ->
            val y = header + i * button.measuredHeight
            button.layout(bx, y, bx + bw, y + button.measuredHeight)
        }
    }
}
