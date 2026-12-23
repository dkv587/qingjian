package app.qingjian.inputmethod.candidates

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.text.TextPaint
import app.qingjian.inputmethod.core.frame.Candidate
import app.qingjian.inputmethod.core.strip.StripImage
import app.qingjian.inputmethod.core.strip.StripWord
import app.qingjian.inputmethod.panel.base.PanelIcons

/**
 * Rust 负责候选条排版、底色、拼音、图标和译文，正文由 Android 用系统字体绘制。
 * 拼音行那一截钉在视口上，候选那一截随横向滚动；
 * 通讯录里的名字在词的右上角补一个人头（各主题都有，不用每个主题自己画）。
 */
class CandidateStrip(private val density: Float, private val barHeight: Float, markColor: Int) {
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = markColor }
    private val wordPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val fill = Paint()
    private val src = Rect()
    private val dst = Rect()

    private var labels = arrayOfNulls<String>(0)
    private var available = FloatArray(0)
    private var preedit = ""
    private var image: StripImage? = null

    /** 当前一帧的候选，长按气泡要它们的译文。 */
    var candidates: List<Candidate> = emptyList()
        private set

    val hasPreedit: Boolean get() = preedit.isNotEmpty()
    val isEmpty: Boolean get() = preedit.isEmpty() && candidates.isEmpty()

    /** 主题底色；还没画过为透明。 */
    val background: Int get() = image?.background ?: 0

    /** 关译词时与键盘共用底板，右端按钮对齐候选格。 */
    val onBoard: Boolean get() = image?.onBoard == true
    val actionCenter: Float
        get() {
            val top = image?.candidatesTop ?: 0
            if (onBoard && top > 0) image?.hits?.firstOrNull()?.let { return it.rect.centerY() }
            return (top + barHeight) / 2f
        }

    /** 位图宽（像素），比视口宽时可以横向滚动。 */
    val contentWidth: Float get() = image?.bitmap?.width?.toFloat() ?: 0f

    fun show(preedit: String, candidates: List<Candidate>) {
        this.preedit = preedit
        this.candidates = candidates
        // 只在候选进入视口时处理混排间距。换帧清空旧标签，横滑和重绘时复用。
        if (labels.size < candidates.size) labels = arrayOfNulls(candidates.size) else labels.fill(null)
    }

    /** 换上新画的一帧；画不出来（null）时只铺底色。 */
    fun paint(image: StripImage?) {
        this.image = image
        if (image == null) return
        // 系统拉丁字形和渲染器所用字体宽度有差别。先用同一候选格的内边距，再考虑缩放。
        if (available.size < candidates.size) available = FloatArray(candidates.size)
        available.fill(0f)
        for (hit in image.hits) {
            if (hit.sense == null && hit.candidate in candidates.indices) available[hit.candidate] = hit.rect.width()
        }
    }

    fun indexAt(contentX: Float): Int = image?.candidateAt(contentX) ?: -1

    /** 点在拼音行上（视图坐标，拼音行不随候选滚动）：光标该落在第几个字之后；不在拼音行上为 -1。 */
    fun caretAt(x: Float, y: Float): Int = image?.caretAt(x, y) ?: -1

    /** 拖动中：只按横坐标找最近的缝，手指上下偏出拼音行也照样跟。 */
    fun caretNear(x: Float): Int = image?.caretNear(x) ?: -1

    /** 横屏分栏已有完整候选网格，顶部只取原拼音行。保留原宽度，让光标命中仍用同一套坐标。 */
    fun drawPreedit(canvas: Canvas, width: Int) {
        val frame = image ?: return
        val h = frame.candidatesTop.coerceIn(0, frame.bitmap.height)
        if (h == 0) return
        src.set(0, 0, minOf(width, frame.bitmap.width), h)
        dst.set(src)
        dst.offset(0, ((barHeight - h) / 2).toInt())
        canvas.drawBitmap(frame.bitmap, src, dst, null)
    }

    /** [scrollX] 是视图已经滚过去的距离，画布已经按它平移过。 */
    fun draw(canvas: Canvas, scrollX: Int, viewWidth: Int) {
        val image = image ?: return
        val bitmap = image.bitmap
        val top = image.candidatesTop.coerceIn(0, bitmap.height)
        fill.color = image.background
        canvas.drawRect(scrollX.toFloat(), 0f, (scrollX + viewWidth).toFloat(), barHeight, fill)
        // 没有拼音行（补全）时候选行在条里上下居中，不贴着顶
        val shift = if (top == 0) ((barHeight - bitmap.height) / 2).toInt().coerceAtLeast(0) else 0
        val right = minOf(scrollX + viewWidth, bitmap.width)
        if (right > scrollX && top < bitmap.height) {
            src.set(scrollX, top, right, bitmap.height)
            dst.set(src)
            dst.offset(0, shift)
            canvas.drawBitmap(bitmap, src, dst, null)
        }
        if (top > 0) {
            src.set(0, 0, minOf(viewWidth, bitmap.width), top)
            dst.set(scrollX, 0, scrollX + src.width(), top)
            canvas.drawBitmap(bitmap, src, dst, null)
        }
        for (word in image.words) {
            if (word.x + word.width / 2 < scrollX || word.x - word.width / 2 > scrollX + viewWidth) continue
            val candidate = candidates.getOrNull(word.index) ?: continue
            val text = labels[word.index] ?: candidateLabel(candidate.text).also { labels[word.index] = it }
            drawWord(canvas, word, text, shift)
        }
        val size = CONTACT_MARK_DP * density
        candidates.forEachIndexed { index, candidate ->
            if (!candidate.contact) return@forEachIndexed
            val word = image.wordRect(index) ?: return@forEachIndexed
            if (word.right < scrollX || word.left > scrollX + viewWidth) return@forEachIndexed
            // 格子左右各有一截内边距，人头放在右边那截里、贴着上沿
            val cx = word.right - size * 0.75f
            val cy = word.top + shift + size * 0.85f
            PanelIcons.draw(canvas, PanelIcons.Icon.USER, cx, cy, size, markPaint)
        }
    }

    /** 与展开选字面板一样走系统默认字族。只在系统字体明显超宽时收窄，避免侵入相邻候选。 */
    private fun drawWord(canvas: Canvas, word: StripWord, text: String, shift: Int) {
        val paint = wordPaint
        paint.textSize = word.size
        paint.textScaleX = 1f
        var width = paint.measureText(text)
        if (width <= 0f) return
        val raw = candidates[word.index]
        var limit = word.width + 4f * density
        if (width > limit && !raw.contact && !raw.cloud && text.hasLatinOrDigit()) {
            limit = maxOf(limit, (available.getOrNull(word.index) ?: 0f) - 8f * density)
            if (width > limit) {
                paint.textSize *= maxOf(0.92f, limit / width)
                width = paint.measureText(text)
            }
        }
        if (width > limit) paint.textScaleX = limit / width
        val x = word.x - minOf(width, limit) / 2
        val cy = word.y + shift
        val baseline = cy - (paint.ascent() + paint.descent()) / 2
        paint.withCandidateStyle(text) {
            drawRuns(canvas, word, text, x, baseline)
        }
    }

    private fun drawRuns(canvas: Canvas, word: StripWord, text: String, x: Float, baseline: Float) {
        val paint = wordPaint
        paint.color = word.color
        if (word.diff.isEmpty()) {
            canvas.drawText(text, x, baseline, paint)
            return
        }
        // 只给不同的字换色。按整词的字形位置划分，避免同一笔画重复绘制。
        fun run(start: Int, end: Int, color: Int) {
            if (end <= start) return
            paint.color = color
            val dx = paint.getRunAdvance(text, 0, text.length, 0, text.length, false, start)
            canvas.drawTextRun(text, start, end, 0, text.length, x + dx, baseline, false, paint)
        }
        val raw = candidates[word.index].text
        var start = 0
        for (range in word.diff) {
            if (range.first < 0 || range.last >= raw.length || range.isEmpty()) continue
            val from = labelOffset(raw, text, range.first)
            if (from < start) continue
            run(start, from, word.color)
            start = labelOffset(raw, text, range.last + 1)
            run(range.first, start, word.diffColor)
        }
        run(start, text.length, word.color)
    }

    private companion object {
        /** 人头标记多大（dp）：比译文字号小一点，不抢候选字。 */
        const val CONTACT_MARK_DP = 11f
    }
}
