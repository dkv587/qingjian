//! 分栏一侧的常用字与候选。纵向滑动由 ScrollView 负责，点击始终使用原候选下标。

package app.qingjian.inputmethod.keyboard.landscape

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ScrollView
import androidx.core.graphics.ColorUtils
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.candidates.CandidateBarView
import app.qingjian.inputmethod.candidates.grid.CandidateRows
import app.qingjian.inputmethod.candidates.candidateLabel
import app.qingjian.inputmethod.candidates.fitCandidate
import app.qingjian.inputmethod.candidates.withCandidateStyle
import app.qingjian.inputmethod.core.frame.Candidate
import app.qingjian.inputmethod.panel.PanelActions
import app.qingjian.inputmethod.theme.Palette
import kotlin.math.ceil

@SuppressLint("ViewConstructor")
internal class LandscapeGrid(
    context: Context,
    private val palette: Palette,
    private val actions: PanelActions,
    private val textScale: Float,
    private val bar: CandidateBarView,
) : ScrollView(context) {
    private val density = resources.displayMetrics.density
    private val common = resources.getStringArray(R.array.landscape_words).toList()
    private val empty = context.getString(R.string.landscape_empty)
    private var quick = true
    private var words = common
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = ColorUtils.setAlphaComponent(palette.text, if (palette.dark) 32 else 16)
    private val highlight = if (palette.dark) palette.cloud else palette.brand
    private val card = RectF()
    private var row = 1f
    private var column = 1f
    private var pressedIndex = -1
    private var defaultHighlight = -1
    private var grid: CandidateRows? = null
    private var dirty = true

    private val sheet = object : View(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val rows = ROWS + (grid?.scrollRows ?: 0)
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), ceil(row * rows).toInt())
        }

        override fun onDraw(canvas: Canvas) {
            if (words.isEmpty()) {
                text.color = palette.gloss
                canvas.drawText(empty, width / 2f, height / 2f - (text.ascent() + text.descent()) / 2, text)
                return
            }
            val start = this@LandscapeGrid.scrollY
            val end = start + this@LandscapeGrid.height
            fill.color = line
            fill.strokeWidth = maxOf(1f, density * 0.55f)
            for (i in (start / row).toInt() + 1..(end / row).toInt()) {
                if (i * row < height) canvas.drawLine(0f, i * row, width.toFloat(), i * row, fill)
            }
            for (cell in grid?.cells.orEmpty()) {
                val y = row * cell.row
                if (y + row <= start) continue
                if (y >= end) break
                val x = column * cell.column
                card.set(x + density, y + density, x + column * cell.span - density, y + row - density)
                val selected = pressedIndex == cell.index || (!quick && cell.index == defaultHighlight && pressedIndex < 0)
                if (selected) {
                    fill.color = ColorUtils.setAlphaComponent(highlight, if (palette.dark) 48 else 25)
                    canvas.drawRoundRect(card, 8 * density, 8 * density, fill)
                }
                text.color = if (selected) highlight else palette.text
                val shown = fitCandidate(words[cell.index], text, card.width() - 4 * density)
                val baseline = card.centerY() - (text.ascent() + text.descent()) / 2
                text.withCandidateStyle(shown) { canvas.drawText(shown, card.centerX(), baseline, text) }
            }
        }

        override fun onDetachedFromWindow() {
            removeCallbacks(choices)
            pressedIndex = -1
            super.onDetachedFromWindow()
        }

        private fun hit(event: MotionEvent): Int {
            val r = (event.y / row).toInt()
            val c = (event.x / column).toInt()
            if (event.x < 0 || event.y < 0) return -1
            return grid?.cells?.firstOrNull { it.row == r && c in it.column until it.column + it.span }?.index ?: -1
        }

        private var screenX = 0f
        private val choices = Runnable {
            if (!quick && pressedIndex >= 0) {
                bar.openChoices(pressedIndex, screenX)
                if (bar.choicesOpen) parent.requestDisallowInterceptTouchEvent(true)
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked != MotionEvent.ACTION_MOVE) removeCallbacks(choices)
            if (bar.choicesOpen) {
                pressedIndex = -1
                invalidate()
                return bar.onPopupTouch(event)
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pressedIndex = hit(event)
                    if (!quick) bar.press.begin(pressedIndex, protect = true)
                    screenX = event.rawX
                    if (!quick) postDelayed(choices, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> if (hit(event) != pressedIndex) removeCallbacks(choices)
                MotionEvent.ACTION_UP -> {
                    val index = pressedIndex
                    pressedIndex = -1
                    if (index >= 0 && index == hit(event)) {
                        if (quick) actions.commitText(words[index]) else actions.selectCandidate(index)
                    }
                }
                MotionEvent.ACTION_CANCEL -> pressedIndex = -1
            }
            invalidate()
            return true
        }
    }

    init {
        background = GradientDrawable().apply {
            setColor(palette.surface)
            cornerRadius = (palette.boardRadius ?: 10f) * density
        }
        clipToOutline = true
        overScrollMode = OVER_SCROLL_IF_CONTENT_SCROLLS
        addView(sheet, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    // 只绘制可见四行。硬件加速会复用子视图的旧绘制指令，滚动时需重录新出现的行。
    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        sheet.invalidate()
    }

    fun show(preedit: String, candidates: List<Candidate>, highlight: Int) {
        defaultHighlight = highlight
        val undo = candidates.singleOrNull()?.undo == true
        quick = preedit.isEmpty() && (candidates.isEmpty() || undo)
        words = if (quick) common else candidates.map { candidateLabel(it.text) }
        pressedIndex = -1
        scrollTo(0, 0)
        dirty = true
        sheet.requestLayout()
        sheet.invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        if (dirty || w != measuredWidth || h != measuredHeight) {
            row = maxOf(1f, h / ROWS.toFloat())
            val count = if (quick) 6 else (w / (41f * density * textScale)).toInt().coerceIn(4, 8)
            column = maxOf(1f, w / count.toFloat())
            text.textSize = minOf(16f * density * textScale, row * 0.57f, if (quick) column * 0.4f else column * 0.68f)
            val widths = words.map { if (quick) column else text.measureText(it) + 12 * density }
            grid = CandidateRows(widths, count, ROWS, column, reserveBackspace = false)
            dirty = false
            sheet.forceLayout()
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private companion object {
        const val ROWS = 4
    }
}
