//! 展开选字：候选网格、单字筛选、九键整句和智能纠错。

package app.qingjian.inputmethod.candidates

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextPaint
import android.view.MotionEvent
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.candidates.grid.CandidateCell
import app.qingjian.inputmethod.candidates.grid.CandidateRows
import app.qingjian.inputmethod.candidates.grid.GridPinyin
import app.qingjian.inputmethod.candidates.grid.RepairPage
import app.qingjian.inputmethod.candidates.grid.SentenceEdit
import app.qingjian.inputmethod.candidates.grid.SentenceEditor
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
    private val bar: CandidateBarView,
) : PanelView(context, palette, actions, headerHeight) {
    override val hasHeader = false
    init {
        disableDoubleTap()
    }

    private enum class Tab(val label: Int) {
        ALL(R.string.grid_all), SINGLE(R.string.grid_single),
        SENTENCE(R.string.grid_sentence), REPAIR(R.string.grid_repair)
    }

    private val tabCount get() = if (canRepair) Tab.entries.size else 2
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
    private var labels: List<String> = emptyList()
    private var candidates: List<Candidate> = emptyList()
    private var singleChars = false
    private var canRepair = false
    private var searchTab: Tab? = null
    private val repairing get() = searchTab != null
    private var repairPage: RepairPage? = null
    private var touchedPage: RepairPage? = null
    private val repairSwitch = RectF()
    private val repairButton = RectF()
    private val repairArea = RectF()
    private val repairDelete = RectF()
    private var editor: SentenceEditor? = null
    private val previewScroll = scrollable(horizontal = true) { x, y -> editor?.contains(x, y) == true }
    private var polls = 0
    private val poll = object : Runnable {
        override fun run() {
            if (!repairing || !isAttachedToWindow) return
            val results = actions.pollRepair()
            if (results == null && ++polls < 125) {
                postDelayed(this, 40L)
                return
            }
            if (results == null) actions.cancelRepair()
            repairPage = RepairPage(results?.rows.orEmpty())
            if (searchTab == Tab.SENTENCE && results != null && results.changes.isNotEmpty()) {
                editor = SentenceEditor(context, ink, textScale, previewScroll, SentenceEdit(results))
                editor?.layout(repairArea)
            }
            invalidate()
        }
    }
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
    private val scroll = scrollable(horizontal = false) { x, y -> !repairing && body.contains(x, y) }
    private val sideScroll = scrollable(horizontal = false) { x, y -> !repairing && rail.contains(x, y) && y >= rail.top + slot }
    private val slot get() = rail.height() / 5
    private var rowHeight = 0f
    private var columnWidth = 0f
    private var cells: List<CandidateCell> = emptyList()

    fun show(preedit: String, candidates: List<Candidate>, singleChars: Boolean, pinyin: GridPinyin) {
        pressedCandidate = null
        val changed = this.preedit != preedit || this.pinyin != pinyin
        canRepair = actions.canRepair()
        if (changed || !canRepair) leaveRepair()
        if (changed) {
            prefix = ""
            strokes = false
            sideScroll.reset()
        }
        if (changed || this.singleChars != singleChars) scroll.reset()
        this.preedit = preedit
        this.candidates = candidates
        labels = candidates.map { candidateLabel(it.text) }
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
        val half = minOf(ink.dp(if (canRepair) 128f else 64f), width / 2f - ink.dp(52f))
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
        val footer = minOf(ink.dp(40f), body.height() / 4)
        repairArea.set(pad, headerHeight, width - pad, bottom - footer)
        editor?.layout(repairArea)
        repairDelete.set(width - pad - ink.dp(52f), repairArea.bottom, width - pad, bottom)
        repairSwitch.set(pad, repairArea.bottom, pad + minOf(ink.dp(86f), repairArea.width() * 0.4f), bottom)
        repairButton.set(repairSwitch)
        repairButton.inset(0f, minOf(ink.dp(5f), footer * 0.12f))
        val widths = candidates.mapIndexed { index, candidate ->
            val word = wordPaint.measureText(labels[index]) + if (candidate.cloud) cloudWidth else 0f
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
        if (repairing) return drawRepairs(canvas)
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
        val selected = searchTab?.ordinal ?: if (singleChars) 1 else 0
        val size = switch.width() / tabCount
        thumb.left = switch.left + size * selected
        thumb.right = thumb.left + size
        thumb.inset(ink.dp(2f), ink.dp(2f))
        ink.round(canvas, thumb, 12f, if (palette.dark) tint(65) else palette.surface)
        for (i in 0 until tabCount) {
            val tab = Tab.entries[i]
            val label = context.getString(
                if (tab == Tab.REPAIR && size < ink.dp(58f)) R.string.grid_repair_short else tab.label
            )
            val cx = switch.left + size * (i + 0.5f)
            ink.text(canvas, label, 12f, palette.text, cx, cy, bold = i == selected, maxWidth = size - ink.dp(6f))
        }
    }

    private fun selectTab(x: Float) {
        val index = ((x - switch.left) / switch.width() * tabCount).toInt().coerceIn(0, tabCount - 1)
        val tab = Tab.entries[index]
        if (tab == searchTab) return
        leaveRepair()
        when (tab) {
            Tab.ALL, Tab.SINGLE -> if ((tab == Tab.SINGLE) != singleChars) actions.toggleSingleChars()
            Tab.SENTENCE, Tab.REPAIR -> {
                // 切出单字过滤后，整句才能和「全部」里的常规候选去重。
                if (tab == Tab.SENTENCE && singleChars) actions.toggleSingleChars()
                if (!actions.startRepair(sameKeys = tab == Tab.SENTENCE)) return
                filter("")
                searchTab = tab
                polls = 0
                postDelayed(poll, 32L)
            }
        }
    }

    private fun leaveRepair() {
        if (!repairing) return
        removeCallbacks(poll)
        actions.cancelRepair()
        searchTab = null
        repairPage = null
        touchedPage = null
        editor = null
        previewScroll.reset()
    }

    override fun onDetachedFromWindow() {
        if (bar.choicesOpen) bar.closePopup()
        leaveRepair()
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // 结果在落指之后才到，松手不能选中尚未看过的整句。
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            touchedPage = repairPage
            pressedCandidate = if (repairing) null else hitWord(event.x, event.y)
        }
        val menu = bar.choicesOpen
        val handled = super.onTouchEvent(event)
        return if (menu) bar.onPopupTouch(event) else handled
    }

    private fun drawRepairs(canvas: Canvas) {
        val preview = editor
        preview?.draw(canvas)
        if (preview?.active == true) {
            drawRepairDelete(canvas)
            return
        }
        val list = RectF(repairArea)
        list.top = preview?.listTop ?: repairArea.top
        ink.round(canvas, list, radius, palette.surface)
        val page = repairPage
        val rows = page?.rows.orEmpty()
        val cx = list.centerX()
        val room = list.width() - ink.dp(24f)
        if (rows.isEmpty()) {
            val message = when {
                page == null -> R.string.grid_repair_loading
                searchTab == Tab.SENTENCE -> R.string.grid_sentence_empty
                else -> R.string.grid_repair_empty
            }
            ink.text(canvas, context.getString(message), 15f, palette.text, cx, list.centerY(), maxWidth = room)
        }
        val step = list.height() / RepairPage.SIZE
        for ((i, word) in rows.withIndex()) {
            val top = list.top + i * step
            if (i > 0) {
                ink.fill.color = separator
                canvas.drawRect(list.left, top, list.right, top + 1f, ink.fill)
            }
            val sp = minOf(18f * textScale, step / ink.density * 0.54f)
            val measured = ink.measure(word, sp)
            val lines = if (measured <= room || word.length < 2) listOf(word) else {
                val middle = word.offsetByCodePoints(0, word.codePointCount(0, word.length) / 2)
                listOf(word.substring(0, middle), word.substring(middle))
            }
            val lineHeight = step / lines.size
            val fit = minOf(sp, lineHeight / ink.density * 0.77f, room * sp / lines.maxOf { ink.measure(it, sp) })
            for ((j, line) in lines.withIndex()) {
                ink.text(canvas, line, fit, palette.text, cx, top + (j + 0.5f) * lineHeight)
            }
        }
        val cy = repairDelete.centerY()
        if (page?.hasMore == true) {
            ink.round(canvas, repairButton, 15f, palette.surface)
            val label = if (page.second) R.string.grid_repair_previous else R.string.grid_repair_next
            val withIcon = repairButton.width() >= ink.dp(76f)
            if (withIcon) ink.icon(canvas, Icon.SWAP, repairButton.left + ink.dp(18f), cy, 16f, highlight)
            val shift = if (withIcon) ink.dp(10f) else 0f
            ink.text(canvas, context.getString(label), 13f, palette.text, repairButton.centerX() + shift, cy,
                maxWidth = repairButton.width() - 2 * shift - ink.dp(8f))
            for (i in 0..1) {
                ink.fill.color = if ((i == 1) == page.second) highlight else tint(68)
                canvas.drawCircle(cx + ink.dp(if (i == 0) -5f else 5f), cy, ink.dp(2.6f), ink.fill)
            }
        } else if (page != null) {
            val hint = when {
                preview != null && previewScroll.max > 0f -> R.string.grid_edit_scroll
                preview != null -> R.string.grid_edit_hint
                searchTab == Tab.SENTENCE -> if (rows.isEmpty()) R.string.grid_sentence_note else R.string.grid_sentence_hint
                rows.isEmpty() -> R.string.grid_repair_note
                else -> R.string.grid_repair_hint
            }
            ink.text(canvas, context.getString(hint), 12f, palette.gloss, cx, cy,
                maxWidth = (room - 2 * repairDelete.width()).coerceAtLeast(1f))
        }
        drawRepairDelete(canvas)
    }

    private fun drawRepairDelete(canvas: Canvas) {
        KeyIcons.draw(canvas, Key.Backspace, repairDelete.centerX(), repairDelete.centerY(), ink.dp(22f), keyPaint)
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
            drawWord(canvas, cell.index, cx, y + rowHeight / 2, cell.span * columnWidth - ink.dp(8f))
        }
        canvas.restore()
    }

    private fun glossText(sense: Sense) = listOfNotNull(sense.pos, sense.text).joinToString(" ")

    private fun drawWord(canvas: Canvas, index: Int, cx: Float, cy: Float, maxWidth: Float) {
        val candidate = candidates[index]
        val gloss = candidate.senses.firstOrNull()
        val y = if (gloss == null) cy else cy - ink.dp(8f * textScale)
        val color = if (candidate.cloud) palette.cloud else palette.text
        val icon = if (candidate.cloud) cloudWidth else 0f
        val room = (maxWidth - icon).coerceAtLeast(1f)
        val text = fitCandidate(labels[index], wordPaint, room)
        wordPaint.color = color
        // 展开后多行候选使用系统常规字重，省去候选条的额外描边。
        val baseline = y - (wordPaint.descent() + wordPaint.ascent()) / 2
        canvas.drawText(text, cx + icon / 2, baseline, wordPaint)
        if (candidate.cloud) {
            val shown = wordPaint.measureText(text)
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
                    selectTab(x)
            }
            repairing -> {
                if (repairDelete.contains(x, y)) {
                    leaveRepair()
                    actions.deleteBackward()
                } else {
                    val page = repairPage ?: return
                    if (page !== touchedPage) return
                    if (repairSwitch.contains(x, y)) {
                        repairPage = page.turn()
                    } else if (repairArea.contains(x, y)) {
                        if (editor?.tap(x, y, actions::selectRepair) == true) return
                        val top = editor?.listTop ?: repairArea.top
                        val row = ((y - top) * RepairPage.SIZE / (repairArea.bottom - top)).toInt()
                        page.index(row)?.let { actions.selectRepair(it) }
                    }
                }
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
            body.contains(x, y) -> pressedCandidate?.let(actions::selectCandidate)
        }
    }

    private var pressedCandidate: Int? = null

    private fun hitWord(x: Float, y: Float): Int? {
        if (!body.contains(x, y) || delete.contains(x, y)) return null
        val row = ((y - body.top + scroll.offset) / rowHeight).toInt()
        val column = ((x - body.left) / columnWidth).toInt()
        return cells.firstOrNull { it.row == row && column in it.column until it.column + it.span }?.index
    }

    override fun onHold(x: Float, y: Float, rawX: Float) {
        val key = if (repairing) repairDelete else delete
        if (preedit.isNotEmpty() && key.contains(x, y)) actions.clearComposition()
        else if (!repairing) pressedCandidate?.let { index ->
            if (index == hitWord(x, y)) bar.openChoices(index, rawX, this, y)
        }
    }

    private companion object {
        const val KEYS = "hspnz"
        val STROKES = listOf("一", "丨", "丿", "丶", "乛")
    }
}
