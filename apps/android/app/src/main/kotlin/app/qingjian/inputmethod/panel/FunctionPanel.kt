//! 工具栏左端的「青」打开工具箱。三页分别放常用工具、键盘调整和快捷开关。

package app.qingjian.inputmethod.panel

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.view.MotionEvent
import android.view.animation.DecelerateInterpolator
import androidx.core.graphics.ColorUtils
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.keyboard.hand.HandMode
import app.qingjian.inputmethod.panel.base.PanelIcons.Icon
import app.qingjian.inputmethod.panel.base.PanelView
import app.qingjian.inputmethod.panel.toolbox.ToolboxLayout
import app.qingjian.inputmethod.settings.Settings
import app.qingjian.inputmethod.settings.page.AppearanceActivity
import app.qingjian.inputmethod.settings.page.DictionariesActivity
import app.qingjian.inputmethod.settings.page.KeyboardSettingsActivity
import app.qingjian.inputmethod.theme.Palette
import kotlin.math.abs

@SuppressLint("ViewConstructor")
class FunctionPanel(
    context: Context,
    palette: Palette,
    actions: PanelActions,
    headerHeight: Float,
    settings: Settings,
    private val toggleHand: () -> Unit,
) : PanelView(context, palette, actions, headerHeight) {
    private inner class Tool(
        val icon: Icon,
        title: Int,
        val active: Boolean = false,
        val run: PanelActions.() -> Unit,
    ) {
        val label = context.getString(title)
    }

    private fun toggle(icon: Icon, title: Int, key: String, on: Boolean) = Tool(icon, title, on) { setToggle(key, !on) }

    private var pages = tools(settings)

    fun updateSettings(settings: Settings) {
        pages = tools(settings)
        invalidate()
    }

    private fun tools(settings: Settings) = listOf(
        listOf(
            Tool(Icon.KEYBOARD, R.string.toolbox_layout) { openPanel(PanelKind.KEYBOARDS) },
            Tool(Icon.EMOJI, R.string.toolbox_emoji) { openPanel(PanelKind.EMOJI) },
            Tool(Icon.SYMBOLS, R.string.toolbox_symbols) { openPanel(PanelKind.SYMBOLS) },
            Tool(Icon.ADD_TOOL, R.string.toolbox_customize) { openPanel(PanelKind.TOOLBAR) },
            Tool(Icon.CLIPBOARD, R.string.toolbox_clipboard) { openPanel(PanelKind.CLIPBOARD) },
            Tool(Icon.PHRASES, R.string.toolbox_phrases) { openPanel(PanelKind.PHRASES) },
            Tool(Icon.TRANSLATE, R.string.toolbox_translate) { toggleTranslate() },
            Tool(Icon.CURSOR, R.string.toolbox_edit) { openPanel(PanelKind.EDIT) },
        ),
        listOfNotNull(
            if (actions.floatingKeyboard == true) null else Tool(Icon.RESIZE, R.string.toolbox_height) { startResize() },
            if (actions.floatingKeyboard == true) null else
                Tool(Icon.ONE_HAND, R.string.hand_mode, settings.handMode != HandMode.STANDARD) { toggleHand() },
            Tool(Icon.PALETTE, R.string.toolbox_skin) { openSettings(AppearanceActivity::class.java) },
            Tool(Icon.TUNE, R.string.toolbox_keyboard) { openSettings(KeyboardSettingsActivity::class.java) },
            Tool(Icon.GLOBE, R.string.toolbox_switch) { switchInputMethod() },
            Tool(Icon.BOOK, R.string.toolbox_dict) { openSettings(DictionariesActivity::class.java) },
            toggle(Icon.TRADITIONAL, R.string.toolbox_traditional, Settings.KEY_TRADITIONAL, settings.traditional),
            actions.floatingKeyboard?.let { Tool(Icon.FLOATING, R.string.page_floating_keyboard, it) { toggleFloatingKeyboard() } },
        ),
        listOf(
            toggle(Icon.VIBRATE, R.string.haptic_title, Settings.KEY_HAPTIC, settings.haptic),
            toggle(Icon.POPUP, R.string.popup_title, Settings.KEY_POPUP, settings.keyPopup),
            toggle(Icon.UP, R.string.flick_symbols_title, Settings.KEY_FLICK_SYMBOLS, settings.flickSymbols),
            toggle(Icon.SWIPE, R.string.swipe_input_title, Settings.KEY_SWIPE_INPUT, settings.swipeInput),
            Tool(Icon.LEFT, R.string.hand_symbol_side, settings.arrangement == Settings.Arrangement.LEFT_THUMB) {
                val side = if (settings.arrangement == Settings.Arrangement.LEFT_THUMB) {
                    Settings.Arrangement.RIGHT_THUMB
                } else Settings.Arrangement.LEFT_THUMB
                setChoice(Settings.KEY_ARRANGEMENT, side.name)
            },
            toggle(Icon.FULL_SIZE, R.string.fullscreen_title, Settings.KEY_FULLSCREEN, settings.fullscreenAdapt),
            toggle(Icon.LOCK, R.string.toolbox_chinese, Settings.KEY_KEEP_CHINESE, settings.keepChinese),
            toggle(Icon.CURSOR, R.string.toolbox_cursor, Settings.KEY_SPACE_CURSOR, settings.spaceCursor),
        ),
    )

    private val title = context.getString(R.string.toolbox_title)
    private val traditionalMark = context.getString(R.string.toolbox_traditional_mark)
    private val labels = GridLabels(pages.flatten().map { it.label }, 11f)
    // 浅色装饰主题的译文色偏淡。保留原色相，逐步靠近主文字色，确保小字在卡片上可读。
    private val labelColor = run {
        val background = ColorUtils.compositeColors(palette.surface, ColorUtils.setAlphaComponent(palette.board, 255))
        (0..4).firstNotNullOfOrNull { step ->
            val color = ColorUtils.blendARGB(palette.gloss, palette.text, step / 4f)
            color.takeIf { ColorUtils.calculateContrast(it, background) >= 4.5 }
        } ?: palette.text
    }
    private val tile = RectF()
    private lateinit var grid: ToolboxLayout
    private var page = 0
    private var offset = 0f
    private var dragStart = 0f
    private var pressedTile: Int? = null
    private val settle = ValueAnimator().apply {
        interpolator = DecelerateInterpolator()
        addUpdateListener {
            offset = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        settle.cancel()
        offset = 0f
        grid = ToolboxLayout(w.toFloat(), h.toFloat(), headerHeight, ink.density)
    }

    override fun onDetachedFromWindow() {
        settle.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val cy = headerHeight * 0.46f
        ink.icon(canvas, Icon.BACK, ink.dp(29f), cy, 22f, palette.text)
        ink.textStart(canvas, title, 16f, palette.text, ink.dp(46f), cy, width - ink.dp(BACK_WIDTH_DP))
        ink.icon(canvas, Icon.GEAR, width - ink.dp(32f), cy, 23f, palette.text)
        drawPage(canvas, page, offset)
        if (offset < 0) drawPage(canvas, neighbour(1), offset + width)
        if (offset > 0) drawPage(canvas, neighbour(-1), offset - width)
        for (i in pages.indices) {
            ink.fill.color = palette.text
            if (i != page) ink.fill.alpha = 70
            canvas.drawCircle(grid.dotX(i), grid.dotsY, ink.dp(3f), ink.fill)
        }
    }

    private fun drawPage(canvas: Canvas, index: Int, dx: Float) {
        val side = grid.size
        val unit = side / ink.dp(62f)
        val font = labels.size(side)
        for ((i, tool) in pages[index].withIndex()) {
            val x = grid.centerX(i) + dx
            val y = grid.centerY(i)
            if (x + side / 2 <= 0 || x - side / 2 >= width) continue
            tile.set(x - side / 2, y - side / 2, x + side / 2, y + side / 2)
            val down = index == page && i == pressedTile
            ink.round(canvas, tile, 16f * unit, if (down) palette.accent else palette.surface)
            val iconY = y - side * 0.145f
            ink.icon(canvas, tool.icon, x, iconY, 25f * unit, palette.text, lineWidth = 1.5f)
            if (tool.icon == Icon.TRADITIONAL) ink.text(canvas, traditionalMark, 13f * unit, palette.text, x, iconY)
            ink.text(canvas, tool.label, font, labelColor, x, y + side * 0.245f)
            if (tool.active) {
                val cx = tile.right - side * 0.165f
                val cy = tile.top + side * 0.165f
                ink.fill.color = palette.brand
                canvas.drawCircle(cx, cy, side * 0.103f, ink.fill)
                ink.icon(canvas, Icon.CHECK, cx, cy, 11f * unit, palette.onBrand)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val pressed = when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (settle.isRunning) null else grid.indexAt(event.x, event.y)
            MotionEvent.ACTION_MOVE -> pressedTile?.takeIf { it == grid.indexAt(event.x, event.y) }
            else -> null
        }
        if (pressedTile != pressed) {
            pressedTile = pressed
            invalidate()
        }
        return super.onTouchEvent(event)
    }

    override fun onTap(x: Float, y: Float) {
        if (isRightIcon(x, y)) return actions.openSettings()
        if (y < headerHeight || settle.isRunning) return
        val dot = grid.dotAt(x, y)
        if (dot != null) {
            if (dot != page) move(if (dot == neighbour(1)) 1 else -1)
            return
        }
        val index = grid.indexAt(x, y) ?: return
        pages[page].getOrNull(index)?.run?.invoke(actions)
    }

    private fun neighbour(direction: Int) = (page + direction + pages.size) % pages.size

    override fun swipeable(x: Float, y: Float): Boolean {
        if (y < headerHeight) return false
        settle.cancel()
        dragStart = offset
        return true
    }

    override fun onSwipe(dx: Float) {
        pressedTile = null
        offset = (dragStart + dx).coerceIn(-width.toFloat(), width.toFloat())
    }

    override fun onSwipeEnd(flungLeft: Boolean, cancelled: Boolean) {
        move(grid.turn(offset, swipeVelocityX, cancelled))
    }

    /** 切换逻辑页时补回一页宽，保持松手瞬间的位置，再平滑对齐。 */
    private fun move(direction: Int) {
        page = neighbour(direction)
        offset += direction * width
        if (offset == 0f) return
        settle.setFloatValues(offset, 0f)
        settle.duration = (90 + 130 * abs(offset) / width).toLong()
        settle.start()
    }
}
