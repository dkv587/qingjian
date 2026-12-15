//! 横屏时复用原候选条、工具栏和键盘。分栏和换边只重新排版，输入会话保持不变。

package app.qingjian.inputmethod.keyboard.landscape

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.candidates.CandidateBarView
import app.qingjian.inputmethod.keyboard.KeyboardView
import app.qingjian.inputmethod.panel.PanelActions
import app.qingjian.inputmethod.panel.base.PanelIcons.Icon
import app.qingjian.inputmethod.settings.Settings
import app.qingjian.inputmethod.theme.Palette

@SuppressLint("ViewConstructor")
internal class LandscapeFrame(
    private val toolbar: View,
    private val bar: CandidateBarView,
    private val keyboard: KeyboardView,
    palette: Palette,
    actions: PanelActions,
    textScale: Float,
) : ViewGroup(keyboard.context) {
    private val density = resources.displayMetrics.density
    private fun dp(n: Int) = (n * density).toInt()
    private val prefs = Settings.preferences(context)
    private var split = prefs.getBoolean(LandscapeLayout.KEY_SPLIT, true)
    private var keysLeft = prefs.getBoolean(LandscapeLayout.KEY_LEFT, false)
    private lateinit var layout: LandscapeLayout
    private var toolsVisible = true

    var eligible = false
        set(value) {
            if (value == field) return
            field = value
            requestLayout()
        }

    val words = LandscapeGrid(context, palette, actions, textScale, bar)
    private val swap = LandscapeButton(context, palette, Icon.SWAP, R.string.landscape_swap) {
        keysLeft = !keysLeft
        actions.setToggle(LandscapeLayout.KEY_LEFT, keysLeft)
        requestLayout()
    }
    private val mode = LandscapeButton(context, palette, Icon.COLUMNS, R.string.landscape_to_split) {
        split = !split
        actions.setToggle(LandscapeLayout.KEY_SPLIT, split)
        requestLayout()
    }
    private val floating = LandscapeButton(context, palette, Icon.FLOATING, R.string.page_floating_keyboard) {
        actions.toggleFloatingKeyboard(landscapeOnly = true)
    }

    init {
        clipChildren = false
        addView(toolbar)
        addView(words)
        addView(swap)
        addView(mode)
        addView(floating)
        addView(keyboard)
    }

    fun refreshToolbar() {
        val visible = bar.toolbarShown && !bar.toolsReplaced
        if (toolsVisible == visible) return
        toolsVisible = visible
        requestLayout()
    }

    private fun exact(px: Int) = MeasureSpec.makeMeasureSpec(px.coerceAtLeast(0), MeasureSpec.EXACTLY)
    private val inset get() = (layout.edge - dp(12)).coerceAtLeast(0)
    private val controls get() = (if (mode.visibility == VISIBLE) dp(42) else 0) +
        (if (floating.visibility == VISIBLE) dp(42) else 0)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val total = MeasureSpec.getSize(widthMeasureSpec)
        layout = LandscapeLayout(total, density, eligible, split, keysLeft)
        bar.divided = layout.divided
        toolsVisible = bar.toolbarShown && !bar.toolsReplaced
        val header = bar.barHeight.toInt()
        mode.visibility = if (layout.canSplit) VISIBLE else GONE
        floating.visibility = if (total >= dp(450)) VISIBLE else GONE
        if (layout.divided) mode.update(Icon.SINGLE, R.string.landscape_to_full)
        else mode.update(Icon.COLUMNS, R.string.landscape_to_split)
        mode.measure(exact(dp(42)), exact(header))
        floating.measure(exact(dp(42)), exact(header))
        // 空闲时接在常规工具前面。选词、剪贴板及自动填充出现时单独留位，不截掉提示或展开键。
        val reserved = if (toolsVisible) 0 else controls
        toolbar.measure(exact(total - 2 * inset - reserved), exact(header))
        keyboard.measure(exact(layout.pane), heightMeasureSpec)
        val h = keyboard.measuredHeight
        words.visibility = if (layout.divided) VISIBLE else GONE
        swap.visibility = words.visibility
        if (layout.divided) {
            words.measure(exact(layout.pane - dp(12)), exact(h - dp(13)))
            swap.measure(exact(dp(48)), exact(h))
        }
        setMeasuredDimension(total, h + header)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val y = toolbar.measuredHeight
        toolbar.layout(inset, 0, inset + toolbar.measuredWidth, y)
        var x = if (toolsVisible) inset + bar.toolsStart(controls).toInt() - controls else toolbar.right
        if (mode.visibility == VISIBLE) {
            mode.layout(x, 0, x + dp(42), y)
            x += dp(42)
        }
        if (floating.visibility == VISIBLE) floating.layout(x, 0, x + dp(42), y)
        keyboard.layout(layout.keysX, y, layout.keysX + layout.pane, height)
        if (!layout.divided) return
        val left = layout.wordsX + dp(6)
        val top = y + dp(2)
        words.layout(left, top, left + words.measuredWidth, top + words.measuredHeight)
        val center = width / 2
        swap.layout(center - dp(24), y, center + dp(24), height)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        keyboard.drawClearHint(canvas)
    }
}
