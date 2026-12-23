package app.qingjian.inputmethod.keyboard.paint

import android.content.Context
import android.graphics.Canvas
import app.qingjian.inputmethod.R
import android.graphics.Paint
import android.graphics.Color
import android.graphics.RectF
import app.qingjian.inputmethod.keyboard.ShiftState
import app.qingjian.inputmethod.keyboard.SideColumn
import app.qingjian.inputmethod.keyboard.layout.Key
import app.qingjian.inputmethod.keyboard.layout.KeySlot
import app.qingjian.inputmethod.keyboard.layout.KeyboardMetrics
import app.qingjian.inputmethod.keyboard.layout.LetterKeyStyle
import app.qingjian.inputmethod.panel.base.PanelIcons
import app.qingjian.inputmethod.panel.base.VoiceIcon
import app.qingjian.inputmethod.theme.Palette

/** 画键与按键气泡。 */
class KeyPainter(
    context: Context,
    private val palette: Palette,
    private val metrics: KeyboardMetrics,
    /** 键面字号档的倍数（键盘设置「键面字号」），键上的主字与气泡一起缩放。 */
    private val textScale: Float,
    private val mist: Boolean,
) {
    var composing = false
    var holdingSend = false
    var voiceHoldSpace = false
    var voiceFinish = false
    private val finishLabel = context.getString(R.string.voice_finish_now)
    private val confirm = context.getString(R.string.mist_confirm)
    private val newline = context.getString(R.string.mist_enter)
    private val pinyin = context.getString(R.string.mist_pinyin)
    private val density = metrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val bubble = RectF()
    private val clearRect = RectF()
    private val letters = LetterKeyPainter(palette, density, textScale)
    private val plate = RectF()
    private var style: LetterKeyStyle? = null
    private val nineKey get() = style == LetterKeyStyle.NINE

    fun setLayout(rows: List<List<Key>>) {
        style = LetterKeyStyle.of(rows)
    }

    // 仅收进画出来的键面。按下、上滑和长按仍用完整的键位边界。
    private fun face(bounds: RectF): RectF {
        val inset = style?.insetDp ?: return bounds
        plate.set(bounds)
        plate.inset(0f, inset * density)
        return plate
    }

    var shift = ShiftState.OFF
    var chinese = true

    /** 中英键上的字（当前语言）与角上的小字（按一下切到的那种）。 */
    var languageLabel = "中"
    var languageHint = ""

    /** 回车键上的字（发送、搜索…）；null 画回车图标。 */
    var enterLabel: String? = null

    fun drawKey(canvas: Canvas, slot: KeySlot, down: Boolean) {
        val key = slot.key
        val layout = style
        val bounds = face(slot.bounds)
        val neutral = key is Key.Enter && mist && (enterLabel == null || composing)
        val brand = key is Key.Enter && !neutral
        drawPlate(
            canvas, bounds,
            when {
                brand -> palette.brand
                neutral && !down -> palette.functionalKey
                down && key == Key.Backspace -> palette.functionalKey
                down || ((key == Key.Shift || (key as? Key.Letter)?.flickShift == true) && shift.on) -> palette.accent
                nineKey && (key is Key.Language || key is Key.NumberPage) -> palette.surface
                key.functional || (nineKey && key is Key.Text) -> palette.functionalKey
                else -> palette.surface
            },
            softShadow = layout != null,
        )
        if (down && (brand || key == Key.Backspace)) {
            fill.color = PRESSED_SHADE
            canvas.drawRoundRect(bounds, metrics.radius, metrics.radius, fill)
        }

        // 锁定大写：在亮着的底色上再加右上角一个品牌色小点，和「只大写一次」分开
        if (shift == ShiftState.LOCKED && (key == Key.Shift || (key as? Key.Letter)?.flickShift == true)) {
            fill.color = palette.brand
            canvas.drawCircle(bounds.right - LOCK_DOT_INSET_DP * density, bounds.top + LOCK_DOT_INSET_DP * density, LOCK_DOT_DP * density, fill)
        }

        // 角标先画会把 ink 换成浅色，正文的颜色另存一份
        val labelColor = if (brand) palette.onBrand else palette.text
        ink.color = labelColor
        val label = label(key)
        when {
            key is Key.Space -> {
                val x = bounds.centerX()
                val y = bounds.centerY()
                when {
                    voiceFinish -> fitted(canvas, finishLabel, 13f, palette.gloss, x, y, bounds.width() * 0.9f)
                    voiceHoldSpace -> VoiceIcon.draw(
                        canvas, ink, x, y, minOf(24 * density, bounds.height() * 0.6f, bounds.width() * 0.56f), palette.text,
                    )
                    else -> fitted(canvas, label, 13f, palette.gloss, x, y, bounds.width() * 0.9f)
                }
                if (layout != null) key.flick?.let { letters.drawHint(canvas, bounds, layout, it) }
            }
            label.isEmpty() ->
                KeyIcons.draw(canvas, key, bounds.centerX(), bounds.centerY(), 24 * density, ink, shift)

            neutral -> fitted(canvas, label, 15f, palette.text, bounds.centerX(), bounds.centerY(), bounds.width() - density * 5)
            layout != null -> letters.drawLabel(canvas, bounds, layout, key, label, languageHint)

            // 兼作大写的 `;`：上方小 Shift 图标（上滑出它），中间 `;`，下方韵母
            key is Key.Letter && key.flickShift -> {
                ink.color = palette.gloss
                KeyIcons.draw(canvas, Key.Shift, bounds.centerX(), bounds.top + bounds.height() * 0.22f, 13 * density, ink, shift)
                text(canvas, label, 19f, labelColor, bounds.centerX(), bounds.top + bounds.height() * 0.5f)
                fitted(canvas, key.finals, 9f, palette.gloss, bounds.centerX(), bounds.top + bounds.height() * 0.8f, bounds.width() * 0.92f)
            }

            // 双拼：上方翘舌声母（没有就印角标），中间字母，下方韵母
            key is Key.Letter && (key.initial.isNotEmpty() || key.finals.isNotEmpty()) -> {
                val top = key.initial.ifEmpty { key.hint }
                val topColor = if (key.initial.isNotEmpty()) palette.brand else palette.gloss
                text(canvas, top, 10f, topColor, bounds.centerX(), bounds.top + bounds.height() * 0.2f)
                text(canvas, label, 19f, labelColor, bounds.centerX(), bounds.top + bounds.height() * 0.5f)
                fitted(canvas, key.finals, 9f, palette.gloss, bounds.centerX(), bounds.top + bounds.height() * 0.8f, bounds.width() * 0.92f)
            }

            key is Key.Letter && key.hint.isNotEmpty() -> {
                text(canvas, key.hint, 11f, palette.gloss, bounds.centerX(), bounds.top + bounds.height() * 0.24f)
                text(canvas, label, 21f, labelColor, bounds.centerX(), bounds.top + bounds.height() * belowHint)
            }

            // 中英键：角上写按一下会切到哪种语言，长按换
            key is Key.Language && languageHint.isNotEmpty() -> {
                text(canvas, languageHint, 10f, palette.gloss, bounds.right - bounds.width() * 0.22f, bounds.top + bounds.height() * 0.24f)
                text(canvas, label, 17f, labelColor, bounds.centerX(), bounds.centerY())
            }

            key is Key.Pair -> {
                text(canvas, key.hint, 11f, palette.gloss, bounds.centerX(), bounds.top + bounds.height() * 0.24f)
                text(canvas, label, 21f, labelColor, bounds.centerX(), bounds.top + bounds.height() * belowHint)
            }

            else -> {
                val size = when (key) {
                    is Key.Letter -> 22f
                    is Key.Zhuyin -> 20f
                    is Key.Text -> 20f
                    else -> 15f
                }
                text(canvas, label, size, ink.color, bounds.centerX(), bounds.centerY())
            }
        }
    }

    /** 按下的键上方放大显示 [text]（缺省是键面的字，上滑时是要出的那个）；顶排的气泡会画到候选条上。 */
    fun drawBubble(canvas: Canvas, slot: KeySlot, viewWidth: Int, text: String = label(slot.key)) {
        val bounds = slot.bounds
        val grow = 7f * density
        bubble.set(
            (bounds.left - grow).coerceAtLeast(metrics.gapX),
            bounds.top - metrics.rowHeight - 2 * density,
            (bounds.right + grow).coerceAtMost(viewWidth - metrics.gapX),
            bounds.top - 4 * density,
        )
        drawPlate(canvas, bubble, palette.surface)
        text(canvas, text, 30f, palette.text, bubble.centerX(), bubble.centerY())
    }

    /** 按下时定位，弹窗右边与删除键对齐。绘制和触摸共用同一块区域。 */
    fun placeClearHint(slot: KeySlot, viewWidth: Int) {
        val w = minOf(106 * density, viewWidth.toFloat())
        val right = slot.bounds.right.coerceIn(w, viewWidth.toFloat())
        val bottom = slot.bounds.top - 4 * density
        clearRect.set(right - w, bottom - 44 * density, right, bottom)
    }

    /** 快划超过上沿仍算选中，向下退回键面或向侧面划出则取消。 */
    fun overClearHint(x: Float, y: Float) = x >= clearRect.left && x <= clearRect.right && y <= clearRect.bottom

    fun drawClearHint(canvas: Canvas, label: String, armed: Boolean) {
        val radius = 9 * density
        fill.color = if (armed) CLEAR_RED else palette.surface
        fill.alpha = 255
        fill.setShadowLayer(7 * density, 0f, density, 0x30000000)
        canvas.drawRoundRect(clearRect, radius, radius, fill)
        fill.clearShadowLayer()
        if (palette.dark && !armed) {
            fill.color = palette.text
            fill.alpha = 30
            canvas.drawRoundRect(clearRect, radius, radius, fill)
        }

        ink.color = if (armed) Color.WHITE else palette.text
        ink.textSize = 14 * density
        val cy = clearRect.centerY()
        val gap = 5 * density
        val icon = 19 * density
        val iconX = clearRect.centerX() - (ink.measureText(label) + gap) / 2
        PanelIcons.draw(canvas, PanelIcons.Icon.TRASH, iconX, cy, icon, ink)
        val baseline = cy - (ink.descent() + ink.ascent()) / 2
        canvas.drawText(label, clearRect.centerX() + (icon + gap) / 2, baseline, ink)
    }

    /** 拼音列：一块圆角面板，项目竖排。 */
    fun drawSide(canvas: Canvas, side: SideColumn) {
        fill.color = palette.functionalKey
        val bounds = face(side.bounds)
        canvas.drawRoundRect(bounds, metrics.radius, metrics.radius, fill)
        canvas.save()
        canvas.clipRect(bounds)
        if (nineKey) {
            letters.drawSide(canvas, side)
        } else {
            side.visibleItems { item, cy -> text(canvas, item, 17f, palette.text, side.bounds.centerX(), cy) }
        }
        canvas.restore()
    }

    private fun label(key: Key) = when (key) {
        // 中文键盘一律画大写；英文跟着 Shift
        is Key.Letter -> if (shift.on || chinese) key.label.uppercase() else key.label
        is Key.Language -> if (mist && nineKey && chinese) pinyin else languageLabel
        is Key.Digit -> if (key.symbolsWhenIdle && !composing) "@#" else key.label
        is Key.Enter -> when {
            holdingSend -> newline
            mist && composing -> confirm
            mist -> enterLabel ?: newline
            else -> enterLabel.orEmpty()
        }
        else -> key.label
    }

    /** 字母和九键的底影更浅，气泡沿用原来的阴影。 */
    private fun drawPlate(canvas: Canvas, bounds: RectF, color: Int, softShadow: Boolean = false) {
        fill.color = palette.keyShadow
        val offset = if (softShadow) {
            fill.alpha = fill.alpha / if (mist) 5 else 2
            metrics.shadowOffset * 0.6f
        } else metrics.shadowOffset
        canvas.drawRoundRect(
            bounds.left, bounds.top + offset,
            bounds.right, bounds.bottom + offset,
            metrics.radius, metrics.radius, fill,
        )
        fill.color = color
        canvas.drawRoundRect(bounds, metrics.radius, metrics.radius, fill)
    }

    private fun text(canvas: Canvas, value: String, sp: Float, color: Int, cx: Float, cy: Float) {
        ink.textSize = sp * density * scaleOf(sp)
        ink.color = color
        canvas.drawText(value, cx, cy - (ink.descent() + ink.ascent()) / 2, ink)
    }

    /** 同 [text]，放不下 [maxWidth] 就缩小字号（双拼韵母一个键可能有两三个）。 */
    private fun fitted(canvas: Canvas, value: String, sp: Float, color: Int, cx: Float, cy: Float, maxWidth: Float) {
        ink.textSize = sp * density * scaleOf(sp)
        val width = ink.measureText(value)
        text(canvas, value, if (width > maxWidth) sp * maxWidth / width else sp, color, cx, cy)
    }

    /** 带角标的键上主字的纵向位置（占键高的比例）：字放大时往下让一点，不顶到角标。 */
    private val belowHint = 0.6f + (textScale - 1f).coerceAtLeast(0f) * 0.15f

    /** 键面字号只放大键上的主字；角标、双拼韵母这类小字（[HINT_MAX_SP] 以下）不跟，放大了会和主字挤在一起。 */
    private fun scaleOf(sp: Float) = if (sp > HINT_MAX_SP) textScale else 1f

    private companion object {
        const val CLEAR_RED = 0xFFDC382D.toInt()
        const val PRESSED_SHADE = 0x33000000

        const val HINT_MAX_SP = 11f

        /** 锁定大写的小点：半径与离键右上角的距离。 */
        const val LOCK_DOT_DP = 3.5f
        const val LOCK_DOT_INSET_DP = 9f
    }
}
