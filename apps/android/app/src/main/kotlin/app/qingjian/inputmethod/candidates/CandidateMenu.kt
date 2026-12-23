package app.qingjian.inputmethod.candidates

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.PopupWindow
import app.qingjian.inputmethod.popup.ChoicePopup.Item
import app.qingjian.inputmethod.theme.Palette

/** 旧系统会裁掉超出输入法窗口的部分。把译文和操作分行放在候选条下方。 */
internal class CandidateMenu(private val anchor: View, private val palette: Palette) {
    private val density = anchor.resources.displayMetrics.density
    private val padding = 6f * density
    private val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 16f * this@CandidateMenu.density
        textAlign = Paint.Align.CENTER
    }
    private val note = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11f * this@CandidateMenu.density
        textAlign = Paint.Align.CENTER
        color = palette.gloss
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private class Cell(val item: Item, val bounds: RectF)
    private val cells = mutableListOf<Cell>()
    private var selected = -1
    private var initial = -1
    private var left = 0f
    private var top = 0f
    private val content = object : View(anchor.context) {
        override fun onDraw(canvas: Canvas) {
            val radius = (palette.keyRadius ?: 8f) * density
            fill.color = palette.keyShadow
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, fill)
            fill.color = palette.surface
            val stroke = density * 0.7f
            canvas.drawRoundRect(stroke, stroke, width - stroke, height - stroke, radius, radius, fill)
            cells.forEachIndexed { i, cell ->
                val rect = cell.bounds
                if (i == selected) {
                    fill.color = palette.accent
                    canvas.drawRoundRect(rect, radius, radius, fill)
                }
                val item = cell.item
                val detail = item.note.isNotEmpty() && rect.height() >= 35 * density
                val maxWidth = (rect.width() - 8 * density).coerceAtLeast(1f)
                title.color = if (item.fresh) palette.fresh else palette.text
                val label = TextUtils.ellipsize(item.title, title, maxWidth, TextUtils.TruncateAt.END)
                canvas.drawText(label.toString(), rect.centerX(), rect.centerY() + (if (detail) 0f else 5.5f * density), title)
                if (detail) {
                    val sub = TextUtils.ellipsize(item.note, note, maxWidth, TextUtils.TruncateAt.END)
                    canvas.drawText(sub.toString(), rect.centerX(), rect.centerY() + 14 * density, note)
                }
            }
        }
    }
    private val window = PopupWindow(content).apply {
        isTouchable = false
        isFocusable = false
        elevation = 5 * density
    }
    val showing get() = window.isShowing

    var gridMenu = false
        private set

    fun show(items: List<Item>, senses: Int, screenX: Float, gridY: Float? = null) {
        gridMenu = gridY != null
        cells.clear()
        initial = if (senses == 0 || gridMenu) -1 else 0
        selected = initial
        val origin = IntArray(2)
        anchor.getLocationOnScreen(origin)
        val maxWidth = (anchor.width - 4 * padding).coerceAtLeast(1f)
        val root = IntArray(2)
        anchor.rootView.getLocationOnScreen(root)
        // 展开面板内选手指上下空间更大的一侧。面板里直接松手始终取消。
        val above = gridY != null && gridY > anchor.height / 2f
        val available = when {
            gridY == null -> root[1] + anchor.rootView.height - origin[1] - anchor.height - 4 * padding
            above -> gridY - 4 * padding
            else -> anchor.height - gridY - 4 * padding
        }
        val limit = minOf(420 * density, maxWidth)
        val rows = mutableListOf<List<Item>>()
        var start = 0
        var widest = 0f
        for (end in listOf(senses, items.size)) {
            while (start < end) {
                var w = 0f
                var i = start
                while (i < end) {
                    val item = items[i]
                    val size = maxOf(78 * density, maxOf(title.measureText(item.title), note.measureText(item.note)) + 32 * density)
                    if (i > start && w + size > limit) break
                    w += size
                    i++
                }
                widest = maxOf(widest, w.coerceAtMost(limit))
                rows.add(items.subList(start, i))
                start = i
            }
        }
        val rowHeight = minOf(46 * density, available.coerceAtLeast(1f) / rows.size)
        rows.forEachIndexed { row, group ->
            val y = padding + row * rowHeight
            val width = widest / group.size
            group.forEachIndexed { column, item ->
                val x = padding + column * width
                cells.add(Cell(item, RectF(x, y, x + width, y + rowHeight)))
            }
        }
        window.width = (widest + padding * 2).toInt()
        window.height = (rows.size * rowHeight + padding * 2).toInt()
        val offset = (screenX - origin[0] - cells.first().bounds.centerX())
            .coerceIn(padding, (anchor.width - window.width - padding).coerceAtLeast(padding))
        left = origin[0] + offset
        val dy = when {
            gridY == null -> anchor.height + padding
            above -> gridY - window.height - padding
            else -> gridY + padding
        }
        top = origin[1] + dy
        anchor.getLocationInWindow(origin)
        window.showAtLocation(anchor, Gravity.TOP or Gravity.LEFT, (origin[0] + offset).toInt(),
            (origin[1] + dy).toInt())
        content.invalidate()
    }

    fun track(x: Float, y: Float) {
        val index = if (y < top && y >= top - anchor.height && x in left..left + window.width) initial
            else cells.indexOfFirst { it.bounds.contains(x - left, y - top) }
        if (index == selected) return
        selected = index
        content.invalidate()
    }

    fun finish(): Int? {
        window.dismiss()
        return selected.takeIf { it in cells.indices }
    }
}
