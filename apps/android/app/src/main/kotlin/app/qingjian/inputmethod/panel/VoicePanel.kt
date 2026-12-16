//! 听写时覆盖按键。按住空格滑入弧形按钮，在抬手处决定撤回或执行输入框动作。

package app.qingjian.inputmethod.panel

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import androidx.core.graphics.ColorUtils
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.keyboard.Haptics
import app.qingjian.inputmethod.panel.base.Ink
import app.qingjian.inputmethod.panel.base.PanelIcons.Icon
import app.qingjian.inputmethod.panel.base.VoiceIcon
import app.qingjian.inputmethod.theme.Palette
import kotlin.math.abs

@SuppressLint("ViewConstructor")
class VoicePanel(
    context: Context,
    private val palette: Palette,
    private val actionLabel: String,
    private val actions: Actions,
    private val header: Float,
    private val revealKeys: (Boolean) -> Unit,
    private val hitsSpace: (Float, Float) -> Boolean,
) : View(context) {
    interface Actions {
        fun onCancel()
        fun onFinish(act: Boolean, hide: Boolean)
        fun acceptPreview()
    }

    enum class Target { NONE, CANCEL, ACTION }

    private val ink = Ink(palette, resources.displayMetrics.density)
    private val backdrop = Paint()
    private val base = Path()
    private val arc = RectF()
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val danger = if (palette.dark) 0xFFFF7878.toInt() else 0xFFCD302A.toInt()
    private val selectedSurface = if (palette.dark) ColorUtils.blendARGB(palette.surface, palette.text, 0.09f) else palette.surface
    private val actionColor = run {
        var color = palette.brand
        // 亮色主题上的浅色品牌色、暗色主题上的深色品牌色都会让提示难读。
        repeat(5) {
            if (ColorUtils.calculateContrast(color, selectedSurface or 0xff000000.toInt()) < 3.5) {
                color = ColorUtils.blendARGB(color, palette.text, 0.15f)
            }
        }
        color
    }
    private val neutral = ColorUtils.blendARGB(palette.board, palette.text, if (palette.dark) 0.13f else 0.045f)
    private val levels = FloatArray(25)
    private lateinit var pads: VoicePads
    private val undo = context.getString(R.string.voice_undo)
    private val undoHint = context.getString(R.string.voice_release_cancel)
    private val actionHint = if (actionLabel == context.getString(R.string.voice_done)) {
        context.getString(R.string.voice_release_done)
    } else context.getString(R.string.voice_release_action, actionLabel)
    private val release = context.getString(R.string.voice_release)
    private val listenLabel = context.getString(R.string.voice_listening)
    private val localTap = context.getString(R.string.voice_local_tap)
    private val tap = context.getString(R.string.voice_tap)
    private val processing = context.getString(R.string.voice_processing)

    var holding = false
    var offline = false
    var target = Target.NONE
        private set
    private val preparing = context.getString(R.string.voice_preparing)
    private var listening = false
    private var waitingForSpeech = true
    private var recognizing = false
    private var canAccept = false

    fun ready() {
        if (recognizing || listening) return
        listening = true
        if (holding) Haptics.tap(context)
        invalidate()
    }

    fun addLevel(level: Float) {
        if (recognizing) return
        System.arraycopy(levels, 1, levels, 0, levels.lastIndex)
        levels[levels.lastIndex] = level.coerceIn(0f, 1f)
        if (level > 0.12f) waitingForSpeech = false
        invalidate()
    }

    fun showProgress(allowPreview: Boolean) {
        recognizing = true
        canAccept = allowPreview
        revealKeys(allowPreview)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w <= 0 || h <= 0) return
        pads = VoicePads(w.toFloat(), h.toFloat())
        arc.set(pads.center - pads.radius, pads.top, pads.center + pads.radius, pads.top + 2 * pads.radius)
        backdrop.shader = LinearGradient(
            0f, h * 0.26f, 0f, h * 0.89f, palette.board, palette.surface, Shader.TileMode.CLAMP,
        )
        base.reset()
        base.moveTo(0f, h * 0.87f)
        base.quadTo(w / 2f, h * 0.61f, w.toFloat(), h * 0.87f)
        base.lineTo(w.toFloat(), h.toFloat())
        base.lineTo(0f, h.toFloat())
        base.close()
    }

    private fun targetAt(x: Float, y: Float) = when {
        !::pads.isInitialized || !pads.contains(x, y) -> Target.NONE
        x < pads.center -> Target.CANCEL
        else -> Target.ACTION
    }

    fun track(x: Float, y: Float) {
        val next = targetAt(x, y)
        if (next == target) return
        target = next
        if (next != Target.NONE) Haptics.tap(context)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (recognizing) {
            ink.fill.color = palette.board
            canvas.drawRect(0f, 0f, w, header, ink.fill)
            ink.text(canvas, processing, 15f, palette.gloss, w / 2, header / 2)
            return
        }
        if (!::pads.isInitialized) return
        canvas.drawRect(0f, 0f, w, h, backdrop)
        ink.fill.color = if (target == Target.NONE) palette.surface else ColorUtils.blendARGB(palette.surface, palette.board, 0.45f)
        canvas.drawPath(base, ink.fill)
        drawMeter(canvas, minOf(header / 2, h * 0.15f))
        drawPad(canvas, Target.CANCEL, undo)
        drawPad(canvas, Target.ACTION, actionLabel)
        val bottom = h * 0.9f
        when {
            !holding -> {
                ink.icon(canvas, Icon.MIC, w / 2, bottom, 23f, palette.brand)
                ink.icon(canvas, Icon.HIDE, w * 0.1f, bottom, 22f, palette.gloss)
                ink.icon(canvas, Icon.KEYBOARD, w * 0.9f, bottom, 23f, palette.gloss)
            }
            target != Target.NONE -> VoiceIcon.draw(canvas, ink.fill, w / 2, bottom, ink.dp(24f), palette.gloss)
            else -> ink.text(canvas, release, 15f, palette.gloss, w / 2, bottom)
        }
    }

    private fun drawPad(canvas: Canvas, which: Target, text: String) {
        val cancel = which == Target.CANCEL
        val selected = target == which
        val sign = if (cancel) -1 else 1
        val color = if (!selected) palette.text else if (cancel) danger else actionColor
        stroke.strokeWidth = pads.thickness * if (selected) 1.1f else 1f
        stroke.color = if (selected) selectedSurface else neutral
        canvas.drawArc(arc, -90f + sign * pads.start, sign * (pads.end - pads.start), false, stroke)
        val x = pads.center + sign * pads.labelOffset
        val y = pads.labelY
        val limit = width * 0.38f
        canvas.save()
        canvas.rotate(sign * pads.angle, x, y)
        ink.text(canvas, text, minOf(16f, pads.thickness / ink.density * 0.42f), color, x, y, maxWidth = limit)
        if (selected) {
            val hint = if (cancel) undoHint else actionHint
            ink.text(canvas, hint, 13f, color, x, y - pads.thickness * 0.56f - ink.dp(15f), maxWidth = limit)
        }
        canvas.restore()
    }

    private fun drawMeter(canvas: Canvas, cy: Float) {
        val cx = width / 2f
        val step = minOf(ink.dp(6.5f), width * 0.018f)
        val radius = step * 0.255f
        val middle = levels.size / 2
        if (!listening) {
            ink.text(canvas, preparing, 15f, palette.gloss, cx, cy)
            return
        }
        val waiting = waitingForSpeech && holding
        // 点按模式的操作提示单独放在波形下方，窄屏和英文下也不压到波形。
        val gap = minOf(ink.measure(listenLabel, 15f), width - 16 * step) / 2 + 2.5f * step
        if (waiting) {
            ink.text(canvas, listenLabel, 15f, palette.gloss, cx, cy, maxWidth = width - 16 * step)
        } else if (!holding) {
            ink.text(canvas, if (offline) localTap else tap, 14f, palette.gloss, cx, height * 0.30f, maxWidth = width * 0.91f)
        }
        ink.fill.color = palette.brand
        for (i in levels.indices) {
            val offset = i - middle
            if (waiting && abs(offset) < 7) continue
            val x = if (waiting) {
                val distance = gap + (abs(offset) - 7) * step
                if (offset < 0) cx - distance else cx + distance
            } else cx + offset * step
            val half = radius + levels[i] * minOf(ink.dp(16f), cy * 0.6f)
            canvas.drawRoundRect(x - radius, cy - half, x + radius, cy + half, radius, radius, ink.fill)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_UP || holding) return true
        val x = event.x
        val y = event.y
        if (recognizing) {
            if (canAccept && hitsSpace(x, y)) actions.acceptPreview()
            return true
        }
        val hit = targetAt(x, y)
        when {
            hit == Target.CANCEL -> actions.onCancel()
            hit == Target.ACTION -> actions.onFinish(act = true, hide = false)
            y < height * 0.78f -> return true
            x < width * 0.21f -> actions.onFinish(act = false, hide = true)
            x > width * 0.79f || abs(x - width / 2f) <= ink.dp(36f) -> actions.onFinish(act = false, hide = false)
            else -> return true
        }
        Haptics.tap(context)
        return true
    }
}
