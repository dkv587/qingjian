//! 展开选字：拼音和笔画侧栏、全部和单字切换、可滚动的候选网格。

package app.qingjian.inputmethod.candidates

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.candidates.grid.CandidateCell
import app.qingjian.inputmethod.candidates.grid.CandidateRows
import app.qingjian.inputmethod.candidates.grid.GridPinyin
import app.qingjian.inputmethod.core.Native
import app.qingjian.inputmethod.core.frame.Candidate
import app.qingjian.inputmethod.core.frame.Sense
import app.qingjian.inputmethod.keyboard.layout.Key
import app.qingjian.inputmethod.keyboard.layout.KeyboardMetrics
import app.qingjian.inputmethod.keyboard.paint.KeyIcons
import app.qingjian.inputmethod.panel.PanelActions
import app.qingjian.inputmethod.panel.base.PanelIcons.Icon
import app.qingjian.inputmethod.panel.base.PanelView
import app.qingjian.inputmethod.theme.Palette

@SuppressLint("ViewConstructor")
class CandidateGrid(
    context: Context,
    palette: Palette,
    actions: PanelActions,
    headerHeight: Float,
    private val textScale: Float,
) : PanelView(context, palette, actions, headerHeight) {
    override val hasHeader = false
    private val tabs = listOf(R.string.grid_all, R.string.grid_single).map(context::getString)
    private val modes = listOf(R.string.grid_phonetic, R.string.grid_stroke).map(context::getString)
    private val radius = palette.keyRadius ?: 8f
    private fun tint(alpha: Int) = Color.argb(alpha, Color.red(palette.text), Color.green(palette.text), Color.blue(palette.text))
    private val highlight = if (palette.dark) palette.cloud else palette.brand
    private val separator = tint(if (palette.dark) 27 else 15)
    private val shade = tint(if (palette.dark) 30 else 20)
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.text }
    private val wordPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = ink.dp(18f * textScale)
        textAlign = Paint.Align.CENTER
    }
    private val glossSp = 11f * textScale
    private val cloudDp = 16f * textScale
    private val cloudWidth = ink.dp(cloudDp + 4f)

    private var preedit = ""
    private var candidates: List<Candidate> = emptyList()
    private var singleChars = false
    private var pinyin = GridPinyin()
    private var strokes = false
    private var prefix = ""
    private var codes: List<String> = emptyList()
    private val items get() = if (strokes) STROKES else pinyin.choices

    private val switch = RectF()
    private val thumb = RectF()
    private val rail = RectF()
    private val body = RectF()
    private val delete = RectF()
    private val railClip = Path()
    private val gridClip = Path()
    private val scroll = scrollable(horizontal = false) { x, y -> body.contains(x, y) }
    private val sideScroll = scrollable(horizontal = false) { x, y -> rail.contains(x, y) && y >= rail.top + slot }
    private val slot get() = rail.height() / 5
    private var rowHeight = 0f
    private var columnWidth = 0f
    private var cells: List<CandidateCell> = emptyList()

    fun show(preedit: String, candidates: List<Candidate>, singleChars: Boolean, pinyin: GridPinyin) {
        val changed = this.preedit != preedit || this.pinyin != pinyin
        if (changed) {
            prefix = ""
            strokes = false
            sideScroll.reset()
        }
        if (changed || this.singleChars != singleChars) scroll.reset()
        this.preedit = preedit
        this.candidates = candidates
        this.singleChars = singleChars
        this.pinyin = pinyin
        codes = emptyList()
        arrange()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = arrange()

    private fun arrange() {
        if (width == 0 || height <= headerHeight) return
        val pad = ink.dp(7f)
        val bottom = height - ink.dp(8f)
        val half = minOf(ink.dp(64f), width / 2f - ink.dp(52f))
        val cy = headerHeight * 0.62f
        switch.set(width / 2f - half, cy - ink.dp(14f), width / 2f + half, cy + ink.dp(14f))
        rail.setEmpty()
        if (pinyin.choices.isNotEmpty()) {
            rail.set(pad, headerHeight, pad + KeyboardMetrics.symbolRail(width, ink.density), bottom)
            railClip.round(rail)
        }
        sideScroll.max = slot * (items.size - 4)
        body.set(if (rail.isEmpty) pad else rail.right + ink.dp(5f), headerHeight, width - pad, bottom)
        gridClip.round(body)
        val glosses = candidates.any { it.senses.isNotEmpty() }
        val minHeight = ink.dp((if (glosses) 47f else 34f) * textScale)
        val rows = (body.height() / minHeight).toInt().coerceIn(2, 5)
        val columns = (body.width() / ink.dp(40f * textScale)).toInt().coerceIn(2, 5)
        rowHeight = body.height() / rows
        columnWidth = body.width() / columns
        delete.set(body.right - columnWidth, bottom - rowHeight, body.right, bottom)
        val widths = candidates.map { candidate ->
            val word = wordPaint.measureText(candidate.text) + if (candidate.cloud) cloudWidth else 0f
            val gloss = candidate.senses.firstOrNull()?.let { ink.measure(glossText(it), glossSp) } ?: 0f
            maxOf(word, gloss) + ink.dp(10f)
        }
        if (prefix.isNotEmpty() && codes.isEmpty()) {
            val initials = buildString {
                for (candidate in candidates) appendCodePoint(if (candidate.text.isEmpty()) 0 else candidate.text.codePointAt(0))
            }
            codes = Native.candidateStrokes(initials)?.split(',').orEmpty()
        }
        val layout = CandidateRows(widths, columns, rows, columnWidth, codes, prefix)
        cells = layout.cells
        scroll.max = layout.scrollRows * rowHeight
    }

    private fun Path.round(rect: RectF) {
        rewind()
        addRoundRect(rect, ink.dp(radius), ink.dp(radius), Path.Direction.CW)
    }

    override fun onDraw(canvas: Canvas) {
        drawHeader(canvas)
        if (!rail.isEmpty) drawRail(canvas)
        drawCells(canvas)
    }

    private fun drawHeader(canvas: Canvas) {
        val cy = switch.centerY()
        val pad = ink.dp(7f)
        ink.icon(canvas, Icon.COLLAPSE, width - ink.dp(31f), cy, 22f, palette.text)
        if (actions.english) return
        val marks = buildString { for (code in prefix) append(STROKES[KEYS.indexOf(code)]) }
        val markWidth = ink.measure(marks, 13f).coerceAtMost(width / 2f)
        val end = width - pad - markWidth
        val color = if (pinyin.pinned) highlight else palette.text
        ink.textStart(canvas, preedit, 12f * textScale, color, pad, headerHeight * 0.16f, end - pad)
        ink.textStart(canvas, marks, 13f, highlight, minOf(pad * 2 + ink.measure(preedit, 12f * textScale), end),
            headerHeight * 0.16f, width - pad)
        ink.round(canvas, switch, 14f, shade)
        thumb.set(switch)
        if (singleChars) thumb.left = switch.centerX() else thumb.right = switch.centerX()
        thumb.inset(ink.dp(2f), ink.dp(2f))
        ink.round(canvas, thumb, 12f, if (palette.dark) tint(65) else palette.surface)
        for ((i, label) in tabs.withIndex()) {
            val cx = switch.left + switch.width() * (i + 0.5f) / 2
            ink.text(canvas, label, 12f, palette.text, cx, cy, bold = (i == 1) == singleChars)
        }
    }

    private fun drawRail(canvas: Canvas) {
        canvas.save()
        canvas.clipPath(railClip)
        canvas.drawColor(palette.functionalKey)
        val top = rail.top + slot
        ink.fill.color = shade
        canvas.drawRect(rail.left, rail.top, rail.right, top, ink.fill)
        val cx = rail.centerX()
        val cy = rail.top + slot / 2
        ink.line(canvas, cx, cy - ink.dp(6f), cx, cy + ink.dp(6f), tint(58))
        for ((i, label) in modes.withIndex()) {
            val active = (i == 1) == strokes
            ink.text(canvas, label, if (active) 14f else 11f, if (active) palette.text else palette.gloss,
                cx + (i - 0.5f) * rail.width() * 0.42f, cy, bold = active)
        }
        canvas.clipRect(rail.left, top, rail.right, rail.bottom)
        for ((i, item) in items.withIndex()) {
            val y = top + i * slot - sideScroll.offset
            if (y + slot < top || y >= rail.bottom) continue
            if (i > 0) ink.line(canvas, rail.left, y, rail.right, y, separator)
            val sp = if (strokes) 17f else 14f
            val fit = ((rail.width() - ink.dp(5f)) / ink.measure(item, sp)).coerceAtMost(1f)
            ink.text(canvas, item, sp * fit, palette.text, cx, y + slot / 2)
        }
        canvas.restore()
    }

    private fun drawCells(canvas: Canvas) {
        canvas.save()
        canvas.clipPath(gridClip)
        canvas.drawColor(palette.surface)
        ink.fill.color = shade
        canvas.drawRect(delete, ink.fill)
        KeyIcons.draw(canvas, Key.Backspace, delete.centerX(), delete.centerY(), ink.dp(23f), keyPaint)
        canvas.clipOutRect(delete)
        if (cells.isEmpty()) {
            ink.text(canvas, context.getString(R.string.grid_empty), 14f, palette.gloss, body.centerX(), body.centerY())
        }
        for (cell in cells) {
            val y = body.top + cell.row * rowHeight - scroll.offset
            if (y + rowHeight < body.top || y >= body.bottom) continue
            if (cell.column == 0 && cell.row > 0) ink.line(canvas, body.left, y, body.right, y, separator)
            val cx = body.left + (cell.column + cell.span / 2f) * columnWidth
            drawWord(canvas, candidates[cell.index], cx, y + rowHeight / 2, cell.span * columnWidth - ink.dp(8f))
        }
        canvas.restore()
    }

    private fun glossText(sense: Sense) = listOfNotNull(sense.pos, sense.text).joinToString(" ")

    private fun drawWord(canvas: Canvas, candidate: Candidate, cx: Float, cy: Float, maxWidth: Float) {
        val gloss = candidate.senses.firstOrNull()
        val y = if (gloss == null) cy else cy - ink.dp(8f * textScale)
        val color = if (candidate.cloud) palette.cloud else palette.text
        val icon = if (candidate.cloud) cloudWidth else 0f
        val room = (maxWidth - icon).coerceAtLeast(1f)
        val text = TextUtils.ellipsize(candidate.text, wordPaint, room, TextUtils.TruncateAt.END).toString()
        wordPaint.color = color
        // 展开后多行候选使用系统常规字重，省去候选条的额外描边。
        val baseline = y - (wordPaint.descent() + wordPaint.ascent()) / 2
        canvas.drawText(text, cx + icon / 2, baseline, wordPaint)
        if (candidate.cloud) {
            val shown = minOf(wordPaint.measureText(candidate.text), room)
            ink.icon(canvas, Icon.CLOUD, cx - shown / 2 - ink.dp(2f), y, cloudDp, palette.cloud)
        }
        if (gloss != null) {
            ink.text(canvas, glossText(gloss), glossSp, if (gloss.fresh) palette.fresh else palette.gloss,
                cx, cy + ink.dp(12f * textScale), maxWidth = maxWidth)
        }
    }

    private fun filter(value: String) {
        prefix = value
        scroll.reset()
        arrange()
    }

    override fun onTap(x: Float, y: Float) {
        when {
            y < headerHeight -> when {
                x >= width - ink.dp(52f) -> actions.closePanel()
                !actions.english && x in switch.left..switch.right && y >= switch.top - ink.dp(6f) ->
                    if ((x >= switch.centerX()) != singleChars) actions.toggleSingleChars()
            }
            rail.contains(x, y) -> {
                val offset = y - rail.top - slot
                if (offset < 0) {
                    val next = x >= rail.centerX()
                    if (strokes != next) {
                        strokes = next
                        sideScroll.reset()
                        filter("")
                    }
                } else {
                    val i = ((offset + sideScroll.offset) / slot).toInt()
                    if (i !in items.indices) return
                    if (strokes) {
                        if (cells.isNotEmpty()) filter(prefix + KEYS[i])
                    } else actions.chooseGridPinyin(items[i])
                }
            }
            delete.contains(x, y) -> if (prefix.isEmpty()) actions.deleteBackward() else filter(prefix.dropLast(1))
            body.contains(x, y) -> {
                val row = ((y - body.top + scroll.offset) / rowHeight).toInt()
                val column = ((x - body.left) / columnWidth).toInt()
                val cell = cells.firstOrNull { it.row == row && column in it.column until it.column + it.span }
                if (cell != null) actions.selectCandidate(cell.index)
            }
        }
    }

    override fun onHold(x: Float, y: Float, rawX: Float) {
        if (preedit.isNotEmpty() && delete.contains(x, y)) actions.clearComposition()
    }

    private companion object {
        const val KEYS = "hspnz"
        val STROKES = listOf("一", "丨", "丿", "丶", "乛")
    }
}
