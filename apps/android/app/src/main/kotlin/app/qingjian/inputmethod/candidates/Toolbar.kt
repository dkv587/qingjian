package app.qingjian.inputmethod.candidates

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.panel.base.PanelIcons
import app.qingjian.inputmethod.panel.base.PanelIcons.Icon
import app.qingjian.inputmethod.settings.ToolbarTool
import app.qingjian.inputmethod.theme.Palette

/**
 * 不在组句时候选条的样子：左边 logo 进功能面板、右边收起键盘，两头固定、各隔一道竖线，宽度一样；
 * 中间是用户定制的 [tools]，一屏最多放 [VISIBLE_SLOTS] 个，多出来的横着滑出来，不满时平分中间那段。
 */
class Toolbar(
    context: Context,
    private val palette: Palette,
    private val density: Float,
    private val barHeight: Float,
    private val tools: List<ToolbarTool>,
) {
    private val logo = context.getDrawable(R.drawable.ic_brand)
    val edgeWidth = 62f * density
    private val logoSlot = edgeWidth
    private val hideSlot = edgeWidth
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint().apply { color = palette.faint }
    private val card = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cardRect = RectF()
    private val noticeText = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val undoLabel = context.getString(R.string.undo_clear)
    private val undoBounds = RectF()

    /** 中间那排滑过去的距离（像素）。 */
    var offset = 0f
        private set

    private fun middleWidth(viewWidth: Int) = viewWidth - logoSlot - hideSlot

    private fun middleSlot(viewWidth: Int) = middleWidth(viewWidth) / tools.size.coerceIn(1, VISIBLE_SLOTS)

    fun maxOffset(viewWidth: Int) = (middleSlot(viewWidth) * tools.size - middleWidth(viewWidth)).coerceAtLeast(0f)

    fun scrollTo(value: Float, viewWidth: Int) {
        offset = value.coerceIn(0f, maxOffset(viewWidth))
    }

    fun onLogo(x: Float) = x < logoSlot

    fun onHide(x: Float, viewWidth: Int) = x > viewWidth - hideSlot

    /** 中间那排 [x] 处的工具；落在空处（全移除了）为 null。 */
    fun toolAt(x: Float, viewWidth: Int): ToolbarTool? {
        if (tools.isEmpty()) return null
        return tools[((x - logoSlot + offset) / middleSlot(viewWidth)).toInt().coerceIn(0, tools.size - 1)]
    }

    /** 浮在键盘上方的一块圆角卡片，底下一道与按键同样的底影，和键盘分出层次。 */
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

    /** 按钮在工具栏中间，点按范围在上下各多留一点。 */
    fun onUndo(x: Float, y: Float) = x in undoBounds.left..undoBounds.right &&
        kotlin.math.abs(y - undoBounds.centerY()) <= 24 * density

    private fun drawUndo(canvas: Canvas, width: Int, cy: Float) {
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

    fun draw(canvas: Canvas, viewWidth: Int, showTools: Boolean = true, undo: Boolean = false) {
        val cy = barHeight / 2
        drawCard(canvas, viewWidth)
        // 与 Windows 托盘同一张品牌标
        val logoSize = (30 * density).toInt()
        val logoCentre = (logoSlot / 2).toInt()
        logo?.setBounds(
            logoCentre - logoSize / 2, (cy - logoSize / 2).toInt(),
            logoCentre + logoSize / 2, (cy + logoSize / 2).toInt(),
        )
        logo?.draw(canvas)

        stroke.color = palette.gloss
        val slot = middleSlot(viewWidth)
        val divider = viewWidth - hideSlot
        canvas.save()
        canvas.clipRect(logoSlot, 0f, divider, barHeight)
        if (undo) drawUndo(canvas, viewWidth, cy)
        else if (showTools) tools.forEachIndexed { i, tool ->
            PanelIcons.draw(canvas, tool.icon, logoSlot + slot * (i + 0.5f) - offset, cy, 26 * density, stroke)
        }
        canvas.restore()
        line.strokeWidth = density
        canvas.drawLine(logoSlot, cy - 12 * density, logoSlot, cy + 12 * density, line)
        canvas.drawLine(divider, cy - 12 * density, divider, cy + 12 * density, line)
        stroke.color = palette.gloss
        PanelIcons.draw(canvas, Icon.HIDE, viewWidth - hideSlot / 2, cy, 24 * density, stroke)
    }

    private companion object {
        const val VISIBLE_SLOTS = 5
    }
}
