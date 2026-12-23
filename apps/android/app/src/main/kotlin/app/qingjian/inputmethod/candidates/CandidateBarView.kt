package app.qingjian.inputmethod.candidates

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.OverScroller
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.core.frame.Candidate
import app.qingjian.inputmethod.keyboard.Haptics
import app.qingjian.inputmethod.keyboard.hand.HandMode
import app.qingjian.inputmethod.panel.base.PanelIcons
import app.qingjian.inputmethod.popup.ChoicePopup
import app.qingjian.inputmethod.settings.ToolbarTool
import app.qingjian.inputmethod.theme.Palette
import kotlin.math.roundToInt

/**
 * 键盘上方那一条，三种样子：组句中是候选（[CandidateStrip]，位图来自 [source]，横向滑动、长按弹译词气泡），
 * 平时是工具栏（[Toolbar]，中间那排可横滑），调高度时是拖动手柄（[ResizeHandle]）。
 */
@SuppressLint("ViewConstructor")
class CandidateBarView(
    context: Context,
    private val palette: Palette,
    /** 候选字号档的倍数：调大时条跟着高，候选不被截。 */
    textScale: Float,
    private val source: StripSource,
    /** 工具栏中间那排放的工具（用户定制的）。 */
    tools: List<ToolbarTool>,
    private val listener: Listener,
) : View(context) {
    interface Listener {
        fun onSelect(index: Int)

        /** 点了拼音行：光标挪到第 [index] 个字之后。 */
        fun onMoveCaret(index: Int)

        /** 长按气泡里选了译词：上屏第 [index] 个候选的第 [sense] 条译文。 */
        fun onSelectTranslation(index: Int, sense: Int)

        /** 长按气泡里选了「删除」：删第 [index] 个候选（用户词、学习记录）。 */
        fun onBlock(index: Int)
        fun onForget(index: Int)
        fun onPriority(index: Int, value: Int)

        /** 工具栏中间那排点了一个工具；调高度在这里自己处理，不会传出去。 */
        fun onToolbar(tool: ToolbarTool)

        /** 工具栏左端的 logo：进功能面板。 */
        fun openFunctions()

        /** 工具栏右端：收起键盘。 */
        fun hideKeyboard()

        /** 拖动调高度：[deltaPx] 是手指相对按下处往上走的距离，[done] 表示手指抬起。 */
        fun onResizeDrag(deltaPx: Float, done: Boolean)

        /** 点了候选右端的 ⌄：展开全部候选（[CandidateGrid]）。 */
        fun onExpand()

        /** 点上屏联想右端的 ×，与九键「重输」共用收起联想的操作。 */
        fun clearComposition()
    }

    private val density = resources.displayMetrics.density
    val barHeight = 62f * density * maxOf(1f, textScale)
    private val strip = CandidateStrip(density, barHeight, palette.gloss)
    private val toolbar = Toolbar(context, palette, density, barHeight, tools)
    private val resizeHandle = ResizeHandle(
        palette, density, barHeight,
        onDrag = listener::onResizeDrag,
        onDone = { resizing = false },
    )

    private var resizing = false
        set(value) {
            field = value
            invalidate()
            onToolbarStateChanged?.invoke()
        }

    private var popup = CandidateMenu(this, palette)
    private var blockItem = -1

    private val divider = Paint().apply {
        color = palette.faint
        strokeWidth = maxOf(1f, density * 0.7f)
    }

    /** 候选右端操作按钮的宽度；候选滚到它底下为止。 */
    private val actionSlot = 46f * density
    private val actionFill = Paint()
    private val actionIcon = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.text }

    private val undoShown: Boolean get() = strip.candidates.singleOrNull()?.undo == true
    private val action get() = strip.candidates.stripAction(strip.hasPreedit, sideSuggestions)

    internal var divided = false
        set(value) {
            if (value == field) return
            field = value
            scroller.forceFinished(true)
            scrollTo(0, 0)
            invalidate()
        }

    // 开启译词时保留原候选条。关闭后让侧栏选词，顶部专供拼音光标，联想时恢复工具栏。
    private val sideOnly get() = divided && strip.onBoard && !undoShown
    private val sideSuggestions get() = sideOnly && !strip.hasPreedit && !strip.isEmpty

    /** 工具栏位置上的一句提示与点它要做的事；null 是没有提示。几秒后、出候选或点过就收起。 */
    private var notice: Pair<String, () -> Unit>? = null
    private var voiceUndo = false

    internal fun showVoiceUndo(change: String?, restore: () -> Unit) {
        showNotice(change ?: context.getString(R.string.voice_change_done), restore)
        voiceUndo = true
    }

    private var deleteAt: Int? = null

    internal fun showDeleteUndo(cursor: Int, restore: () -> Unit) {
        showNotice(context.getString(R.string.undo_drag_delete), restore)
        deleteAt = cursor
    }

    internal fun expireDelete(cursor: Int = -1) {
        if (deleteAt != null && deleteAt != cursor) dismissNotice()
    }

    private val clearNotice = Runnable {
        deleteAt = null
        notice = null
        voiceUndo = false
        invalidate()
        onToolbarStateChanged?.invoke()
    }

    internal val toolbarShown: Boolean get() = !resizing && (strip.isEmpty || sideSuggestions) && notice == null

    /** 中间的系统建议只在工具栏状态出现，不盖住组句、提示和高度手柄。 */
    val acceptsSuggestions: Boolean get() = toolbarShown && strip.isEmpty

    fun setHandMode(mode: HandMode) {
        toolbar.handMode = mode
        invalidate()
    }

    internal fun toolsStart(controlsWidth: Int): Float {
        if (toolbar.controlsWidth != controlsWidth) {
            toolbar.controlsWidth = controlsWidth
            invalidate()
        }
        return toolbar.toolsStart(width)
    }

    val toolbarEdgeWidth: Int get() = toolbar.edgeWidth.toInt()
    var onToolbarStateChanged: (() -> Unit)? = null
    var toolsReplaced: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    /** 候选能用的宽度：给右端按钮留出一格。 */
    private val stripWidth: Int get() = if (action != StripAction.NONE) width - actionSlot.toInt() else width

    /** 气泡对着的候选下标；气泡开着时高亮跟到它上面。 */
    private var popupIndex = -1
    internal val press = CandidatePress()
    private var defaultHighlight = -1

    /** 气泡里「删除」那一项的下标；这个候选删不了时为 -1。 */
    private var forgetItem = -1

    private var actionStart = -1
    private var priority: Int? = null

    private val scroller = OverScroller(context)

    /** 这一下按在拼音行上：左右拖是挪光标，不滚候选、不弹译词。 */
    private var onPreedit = false

    /** 拖动中光标上次挪到的位置（拼音行第几个字之后）；还没挪过为 -1。 */
    private var dragCaret = -1

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            scroller.forceFinished(true)
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (onPreedit) {
                dragCaret(e2.x)
                return true
            }
            if (toolbarShown) {
                toolbar.scrollTo(toolbar.offset + dx, width)
                invalidate()
                return true
            }
            scrollTo((scrollX + dx).toInt().coerceIn(0, maxScroll()), 0)
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (onPreedit) return true
            if (toolbarShown) {
                scroller.fling(toolbar.offset.toInt(), 0, -vx.toInt(), 0, 0, toolbar.maxOffset(width).toInt(), 0, 0)
            } else {
                scroller.fling(scrollX, 0, -vx.toInt(), 0, 0, maxScroll(), 0, 0)
            }
            postInvalidateOnAnimation()
            return true
        }

        override fun onLongPress(e: MotionEvent) = openTranslations(e)

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (!press.stale) tap(e.x, e.y)
            return true
        }
    })

    init {
        setBackgroundColor(palette.board)
    }

    /** 拼音行右侧的提示（删候选的结果）由渲染器从 Rust 那边的帧里取，这里只要拼音和候选。 */
    fun show(preedit: String, candidates: List<Candidate>, highlight: Int) {
        press.nextFrame()
        defaultHighlight = highlight
        closePopup()
        if (preedit.isNotEmpty() || candidates.isNotEmpty()) clearNotice.run()
        strip.show(preedit, candidates)
        if (!strip.isEmpty) toolbar.scrollTo(toolbar.snapped(toolbar.offset, width), width)
        scroller.forceFinished(true)
        scrollTo(0, 0)
        repaint()
        onToolbarStateChanged?.invoke()
    }

    /** 在工具栏的位置放一句提示 [message]，点它执行 [action]（打开对应的设置页）。 */
    fun showNotice(message: String, action: () -> Unit) {
        deleteAt = null
        voiceUndo = false
        notice = message to action
        removeCallbacks(clearNotice)
        postDelayed(clearNotice, NOTICE_MS)
        invalidate()
        onToolbarStateChanged?.invoke()
    }

    internal fun dismissNotice() {
        if (notice == null) return
        removeCallbacks(clearNotice)
        clearNotice.run()
    }

    /** 进入拖动调高度（功能面板里点「键盘高度」）。 */
    fun startResize() {
        resizing = true
    }

    /** 按当前高亮重画位图：新的一帧到了、或长按气泡换了对着的候选。 */
    private fun repaint() {
        val highlighted = if (popupIndex >= 0) popupIndex else defaultHighlight
        strip.paint(if (strip.isEmpty || undoShown) null else source.render(highlighted, palette.dark, stripWidth))
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w != oldw && !strip.isEmpty) {
            repaint()
            scrollTo(scrollX.coerceIn(0, maxScroll()), 0)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), barHeight.toInt())
    }

    /** 慢拖按松手位置对齐，快划沿用惯性算出的终点，避免停在半个圆钮上。 */
    private fun settleToolbar() {
        val start = toolbar.offset.roundToInt()
        val projected = if (scroller.isFinished) toolbar.offset else scroller.finalX.toFloat()
        val end = toolbar.snapped(projected, width).roundToInt()
        scroller.forceFinished(true)
        if (start == end) return
        val duration = (120 + kotlin.math.abs(end - start) / density).toInt().coerceAtMost(300)
        scroller.startScroll(start, 0, end - start, 0, duration)
        postInvalidateOnAnimation()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            if (toolbarShown) toolbar.scrollTo(scroller.currX.toFloat(), width) else scrollTo(scroller.currX, 0)
            postInvalidateOnAnimation()
        }
    }

    override fun onDraw(canvas: Canvas) = when {
        resizing -> resizeHandle.draw(canvas, width)
        deleteAt != null && notice != null -> toolbar.draw(canvas, width, undo = true, label = notice!!.first)
        undoShown -> toolbar.draw(canvas, width, undo = true)
        (strip.isEmpty || sideSuggestions) && voiceUndo -> toolbar.drawCorrection(canvas, width, notice!!.first)
        (strip.isEmpty || sideSuggestions) && notice != null -> toolbar.drawNotice(canvas, width, notice!!.first)
        strip.isEmpty || sideSuggestions -> toolbar.draw(canvas, width, showTools = !toolsReplaced)
        else -> drawCandidates(canvas)
    }

    private fun drawCandidates(canvas: Canvas) {
        if (sideOnly) strip.drawPreedit(canvas, stripWidth) else strip.draw(canvas, scrollX, stripWidth)
        if (action != StripAction.NONE) drawAction(canvas)
        if (!strip.onBoard) {
            canvas.drawRect(scrollX.toFloat(), height - divider.strokeWidth, scrollX + width.toFloat(), height.toFloat(), divider)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = when {
        resizing -> resizeHandle.onTouch(event, width)
        popup.showing -> onPopupTouch(event)
        else -> {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                onPreedit = !strip.isEmpty && caretAt(event.x, event.y) >= 0
                val onCandidate = !strip.isEmpty && !sideOnly && !onPreedit && event.x < stripWidth
                press.begin(if (onCandidate) strip.indexAt(event.x + scrollX) else -1, !strip.isEmpty && !onPreedit)
                dragCaret = -1
                // 长按一触发 GestureDetector 就不再给拖动；按在拼音行上先停一停再拖也要跟
                gestures.setIsLongpressEnabled(!onPreedit)
            }
            val handled = gestures.onTouchEvent(event)
            if (toolbarShown && (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL)) {
                settleToolbar()
            }
            handled
        }
    }

    /** 钉在右端的展开或关闭按钮，与底板连成一片时对齐候选格，不画分隔线。 */
    private fun drawAction(canvas: Canvas) {
        val left = scrollX + stripWidth.toFloat()
        actionFill.color = strip.background
        canvas.drawRect(left, 0f, scrollX + width.toFloat(), height.toFloat(), actionFill)
        val cy = if (sideOnly) barHeight / 2 else strip.actionCenter
        if (!strip.onBoard) {
            canvas.drawRect(left, cy - 12 * density, left + divider.strokeWidth, cy + 12 * density, divider)
        }
        val icon = if (action == StripAction.DISMISS) PanelIcons.Icon.CLOSE else PanelIcons.Icon.EXPAND
        PanelIcons.draw(canvas, icon, left + actionSlot / 2, cy, 24 * density, actionIcon)
    }

    /**
     * 沿拼音行拖：光标跟着手指落到最近的字缝，每过一格轻震一下（#881）。
     * 拼音行按视图坐标画、不随候选滚动；新的一帧到了缝的位置会变，所以每次按手指重新找。
     */
    private fun dragCaret(x: Float) {
        val caret = strip.caretNear(x)
        if (caret < 0 || caret == dragCaret) return
        dragCaret = caret
        Haptics.tap(context)
        listener.onMoveCaret(caret)
    }

    private fun caretAt(x: Float, y: Float) = when {
        !sideOnly -> strip.caretAt(x, y)
        strip.hasPreedit && x < stripWidth -> strip.caretNear(x)
        else -> -1
    }

    private fun tap(x: Float, y: Float) {
        if (undoShown || deleteAt != null) {
            when {
                toolbar.onUndo(x, y) -> if (deleteAt == null) listener.onSelect(0) else {
                    val restore = notice?.second
                    dismissNotice()
                    restore?.invoke()
                }
                toolbar.onLogo(x) -> listener.openFunctions()
                toolbar.onHide(x, width) -> listener.hideKeyboard()
            }
            return
        }
        if (press.index >= 0) {
            listener.onSelect(press.index)
            return
        }
        if (x >= stripWidth) {
            when (action) {
                StripAction.DISMISS -> listener.clearComposition()
                StripAction.EXPAND -> listener.onExpand()
                StripAction.NONE -> Unit
            }
            return
        }
        // 拼音行钉在视口上，不随候选滚动，按视图坐标查
        val caret = caretAt(x, y)
        if (caret >= 0) {
            listener.onMoveCaret(caret)
            return
        }
        if (sideOnly && strip.hasPreedit) return
        if (!strip.isEmpty && !sideSuggestions) return
        notice?.let { (_, action) ->
            clearNotice.run()
            action()
            return
        }
        // 靠边的工具和固定钮以两者的中线分界，优先命中工具格。
        val tool = if (toolsReplaced) null else toolbar.toolAt(x, width)
        when {
            tool == ToolbarTool.RESIZE -> resizing = true
            tool != null -> listener.onToolbar(tool)
            toolbar.onLogo(x) -> listener.openFunctions()
            toolbar.onHide(x, width) -> listener.hideKeyboard()
        }
    }

    /** 长按后向下滑入译词或排序操作，直接松开不改变排序。 */
    private fun openTranslations(event: MotionEvent) {
        if (sideOnly || event.x >= stripWidth) return
        openChoices(press.index, event.rawX)
    }

    internal fun openChoices(index: Int, screenX: Float, grid: View? = null, y: Float? = null) {
        val candidate = strip.candidates.getOrNull(index) ?: return
        val senses = candidate.senses
        val manageable = candidate.forgettable && !candidate.contact
        if (senses.isEmpty() && !manageable) return
        if (popup.showing) closePopup()
        if (grid != null) popup = CandidateMenu(grid, palette)
        popupIndex = index
        repaint()
        Haptics.hold(context)
        val items = senses.map { sense ->
            ChoicePopup.Item(sense.text, listOfNotNull(sense.pos, sense.reading).joinToString(" "), sense.fresh)
        }.toMutableList()
        priority = candidate.priority
        actionStart = items.size
        if (priority != null) {
            val pin = if (priority == 1) R.string.unpin_word else R.string.pin_word
            val lower = if (priority == -1) R.string.restore_word else R.string.lower_word
            items.add(ChoicePopup.Item(context.getString(pin)))
            items.add(ChoicePopup.Item(context.getString(lower)))
        }
        blockItem = -1
        forgetItem = -1
        if (manageable) {
            blockItem = items.size
            items.add(ChoicePopup.Item(context.getString(R.string.habit_block)))
            forgetItem = items.size
            val note = if (priority == null) context.getString(R.string.candidate_forget_note) else ""
            items.add(ChoicePopup.Item(context.getString(if (priority == null) R.string.candidate_forget else R.string.menu_forget), note))
        }
        popup.show(items, actionStart, screenX, y)
    }

    internal val choicesOpen get() = popup.showing

    internal fun onPopupTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> popup.track(event.rawX, event.rawY)

            MotionEvent.ACTION_UP -> {
                val index = popupIndex
                val block = blockItem
                val forget = forgetItem
                closePopup()?.let { item ->
                    when {
                        item == block -> listener.onBlock(index)
                        item == forget -> listener.onForget(index)
                        item < actionStart -> listener.onSelectTranslation(index, item)
                        item == actionStart -> listener.onPriority(index, if (priority == 1) 0 else 1)
                        else -> listener.onPriority(index, if (priority == -1) 0 else -1)
                    }
                }
            }

            MotionEvent.ACTION_CANCEL -> closePopup()
        }
        return true
    }

    internal fun closePopup(): Int? {
        val sense = if (popup.showing) popup.finish() else null
        if (popup.gridMenu) popup = CandidateMenu(this, palette)
        val moved = popupIndex >= 0 && popupIndex != defaultHighlight
        popupIndex = -1
        if (moved) repaint()
        return sense
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        closePopup()
    }

    private fun maxScroll(): Int = if (sideOnly) 0 else (strip.contentWidth - stripWidth).toInt().coerceAtLeast(0)

    private companion object {
        const val NOTICE_MS = 5000L
    }
}
