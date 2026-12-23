package app.qingjian.inputmethod.candidates

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.keyboard.hand.HandMode
import app.qingjian.inputmethod.panel.base.PanelIcons
import app.qingjian.inputmethod.panel.base.PanelIcons.Icon
import app.qingjian.inputmethod.settings.ToolbarTool
import app.qingjian.inputmethod.theme.Palette

/** 空闲时在键盘底色上画独立圆钮，两端固定，中间按用户的定制顺序排列。 */
class Toolbar(
    context: Context,
    private val palette: Palette,
    private val density: Float,
    private val barHeight: Float,
    private val tools: List<ToolbarTool>,
) {
    private val logo = context.getDrawable(R.drawable.ic_brand)
    var handMode = HandMode.STANDARD
    var controlsWidth = 0
    val edgeWidth = 62f * density
    private val logoSlot = edgeWidth
    private val hideSlot = edgeWidth
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG)
    private val logoClip = Path()
    private var layout = ToolbarLayout(0, density, edgeWidth, tools.size)
    private val card = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cardRect = RectF()
    private val noticeText = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val undoLabel = context.getString(R.string.undo_clear)
    private val revert = context.getString(R.string.voice_revert)
    private val corrected = context.getString(R.string.voice_change_done)
    private val undoBounds = RectF()

    /** 中间那排滑过去的距离（像素）。 */
    var offset = 0f
        private set

    private fun middleWidth(viewWidth: Int) = viewWidth - logoSlot - hideSlot

    private fun layoutFor(width: Int): ToolbarLayout {
        if (layout.width != width || layout.mode != handMode || layout.controlsWidth != controlsWidth) {
            layout = ToolbarLayout(width, density, edgeWidth, tools.size, handMode, controlsWidth)
            offset = layout.snapped(offset)
        }
        return layout
    }

    fun toolsStart(viewWidth: Int) = layoutFor(viewWidth).left

    fun maxOffset(viewWidth: Int) = layoutFor(viewWidth).maxOffset

    fun snapped(offset: Float, viewWidth: Int) = layoutFor(viewWidth).snapped(offset)

    fun scrollTo(value: Float, viewWidth: Int) {
        offset = value.coerceIn(0f, maxOffset(viewWidth))
    }

    fun onLogo(x: Float) = x < logoSlot

    fun onHide(x: Float, viewWidth: Int) = x >= viewWidth - hideSlot

    fun toolAt(x: Float, viewWidth: Int): ToolbarTool? =
        layoutFor(viewWidth).indexAt(x, offset)?.let { tools[it] }

    /** 仅供整行可点击的设置提示使用。 */
    private fun drawCard(canvas: Canvas, viewWidth: Int) {
        val radius = (palette.boardRadius ?: 14f) * density
        cardRect.set(6 * density, 6 * density, viewWidth - 6 * density, barHeight - 4 * density)
        card.color = palette.keyShadow
        cardRect.offset(0f, density)
        canvas.drawRoundRect(cardRect, radius, radius, card)
        cardRect.offset(0f, -density)
        card.color = palette.surface
        canvas.drawRoundRect(cardRect, radius, radius, card)
    }

    /** 工具栏位置上临时放的一句提示（功能要先去设置里配好）：左边提示图标，中间一行字，右边 ›，整条可点。 */
    fun drawNotice(canvas: Canvas, viewWidth: Int, message: String) {
        val cy = barHeight / 2
        drawCard(canvas, viewWidth)
        stroke.color = palette.brand
        PanelIcons.draw(canvas, Icon.INFO, 30 * density, cy, 22 * density, stroke)
        noticeText.color = palette.text
        noticeText.textSize = 13 * density
        val left = 52 * density
        val right = viewWidth - 44 * density
        val shown = TextUtils.ellipsize(message, noticeText, right - left, TextUtils.TruncateAt.END).toString()
        canvas.drawText(shown, left, cy - (noticeText.descent() + noticeText.ascent()) / 2, noticeText)
        stroke.color = palette.gloss
        PanelIcons.draw(canvas, Icon.CHEVRON, viewWidth - 26 * density, cy, 20 * density, stroke)
    }

    /** 与普通提示一样整行可点。窄屏放不下完整对照时保留撤销操作。 */
    fun drawCorrection(canvas: Canvas, viewWidth: Int, change: String) {
        drawCard(canvas, viewWidth)
        val cy = barHeight / 2f
        noticeText.textSize = minOf(14f * density, barHeight * 0.29f)
        val baseline = cy - (noticeText.descent() + noticeText.ascent()) / 2
        val left = 18f * density
        val right = viewWidth - 14f * density
        val button = minOf(noticeText.measureText(revert) + 24f * density, (right - left).coerceAtLeast(1f))
        val room = right - button - left - 8f * density
        if (room > 0) {
            noticeText.color = palette.text
            val label = if (noticeText.measureText(change) <= room) change else corrected
            val shown = TextUtils.ellipsize(label, noticeText, room, TextUtils.TruncateAt.END)
            canvas.drawText(shown.toString(), left, baseline, noticeText)
        }
        val radius = minOf(16f * density, (barHeight - 14f * density) / 2)
        card.color = palette.brand
        canvas.drawRoundRect(right - button, cy - radius, right, cy + radius, radius, radius, card)
        noticeText.color = palette.onBrand
        val action = TextUtils.ellipsize(revert, noticeText, button, TextUtils.TruncateAt.END).toString()
        canvas.drawText(action, right - (button + noticeText.measureText(action)) / 2, baseline, noticeText)
    }

    /** 按钮在工具栏中间，点按范围在上下各多留一点。 */
    fun onUndo(x: Float, y: Float) = x in undoBounds.left..undoBounds.right &&
        kotlin.math.abs(y - undoBounds.centerY()) <= 24 * density

    private fun drawUndo(canvas: Canvas, width: Int, cy: Float, undoLabel: String) {
        val cx = width / 2f
        val radius = 18 * density
        val halfWidth = minOf(62 * density, middleWidth(width) / 2)
        if (halfWidth < 8 * density) {
            undoBounds.setEmpty()
            return
        }
        undoBounds.set(cx - halfWidth, cy - radius, cx + halfWidth, cy + radius)
        card.color = palette.brand
        card.alpha = if (palette.dark) 44 else 26
        canvas.drawRoundRect(undoBounds, radius, radius, card)

        noticeText.textSize = 15 * density
        val textWidth = noticeText.measureText(undoLabel)
        val icon = 21 * density
        val gap = 6 * density
        val scale = minOf(1f, (2 * halfWidth - 8 * density) / (icon + gap + textWidth))
        canvas.save()
        canvas.scale(scale, scale, cx, cy)
        stroke.color = if (palette.dark) palette.text else palette.brand
        PanelIcons.draw(canvas, Icon.UNDO, cx - (textWidth + gap) / 2, cy, icon, stroke)
        noticeText.color = stroke.color
        val baseline = cy - (noticeText.descent() + noticeText.ascent()) / 2
        canvas.drawText(undoLabel, cx + (icon + gap - textWidth) / 2, baseline, noticeText)
        canvas.restore()
    }

    private fun button(canvas: Canvas, x: Float, y: Float, diameter: Float, icon: Icon) {
        val radius = diameter / 2
        card.color = palette.keyShadow
        card.alpha /= 2
        canvas.drawCircle(x, y + 0.6f * density, radius, card)
        card.color = palette.surface
        canvas.drawCircle(x, y, radius, card)
        stroke.color = palette.text
        // 宽而扁的键盘和收起箭头略放大，与圆形表情和竖向话筒的视觉重量接近。
        val size = when (icon) {
            Icon.KEYBOARD, Icon.HIDE -> 0.69f
            Icon.MIC, Icon.CLIPBOARD, Icon.SYMBOLS -> 0.66f
            else -> 0.625f
        }
        PanelIcons.draw(canvas, icon, x, y, diameter * size, stroke)
        if (icon == Icon.ONE_HAND && handMode != HandMode.STANDARD) {
            val bx = x - radius * 0.62f
            val by = y + radius * 0.62f
            card.color = palette.brand
            canvas.drawCircle(bx, by, radius * 0.36f, card)
            stroke.color = palette.onBrand
            PanelIcons.draw(canvas, Icon.CHECK, bx, by, radius * 0.6f, stroke)
        }
    }

    /** 使用原品牌标，裁成与其他工具同样大小的圆形。 */
    private fun drawLogo(canvas: Canvas, x: Float, y: Float) {
        val radius = 16f * density
        val half = 17f * density
        logoClip.rewind()
        logoClip.addCircle(x, y, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(logoClip)
        logo?.setBounds((x - half).toInt(), (y - half).toInt(), (x + half).toInt(), (y + half).toInt())
        logo?.draw(canvas)
        canvas.restore()
    }

    fun draw(canvas: Canvas, viewWidth: Int, showTools: Boolean = true, undo: Boolean = false, label: String = undoLabel) {
        // 首排键面上方另有约 3 dp 的缝，圆钮取这段空间的中线。
        val cy = barHeight / 2 + 1.5f * density
        val row = layoutFor(viewWidth)
        drawLogo(canvas, logoSlot / 2, cy)
        button(canvas, viewWidth - hideSlot / 2, cy, 32f * density, Icon.HIDE)
        if (undo) {
            drawUndo(canvas, viewWidth, cy, label)
        } else if (showTools && row.diameter > 0f) {
            canvas.save()
            canvas.clipRect(row.left, 0f, row.right, barHeight)
            tools.forEachIndexed { index, tool ->
                val x = row.center(index, offset)
                if (x + row.diameter / 2 > row.left && x - row.diameter / 2 < row.right) {
                    button(canvas, x, cy, row.diameter, tool.icon)
                }
            }
            canvas.restore()
        }
    }
}
