package app.qingjian.inputmethod.service.floating

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.panel.base.PanelIcons
import app.qingjian.inputmethod.settings.FloatingKeyboard.Placement
import app.qingjian.inputmethod.theme.Palette
import kotlin.math.roundToInt

/** 只变换承载整块输入面板的视图，缩放时字形、候选、工具栏和触摸坐标一起变化。 */
@SuppressLint("ViewConstructor")
class FloatingFrame(
    context: Context,
    private val palette: Palette,
    content: View,
    private var position: Placement,
    transparency: Int,
    private val listener: Listener,
) : ViewGroup(context) {
    interface Listener {
        fun place(position: Placement)
        fun cycleTransparency()
        fun toggle()
    }

    private val density = resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).roundToInt()
    private val origin = IntArray(2)
    private val margins = Rect()
    private var navigationHeight = 0
    private lateinit var bounds: FloatingBounds
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val box = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            setColor(palette.board)
            cornerRadius = 15f * density
        }
        pivotX = 0f
        pivotY = 0f
        clipToOutline = true
        elevation = 9f * density
        addView(header(), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(30)))
        addView(content, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(handles(), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(20)))
    }

    init {
        setWillNotDraw(false)
        addView(box)
        setTransparency(transparency)
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val type = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                WindowInsetsCompat.Type.mandatorySystemGestures()
            val safe = insets.getInsets(type)
            if (margins.left != safe.left || margins.top != safe.top ||
                margins.right != safe.right || margins.bottom != safe.bottom
            ) {
                margins.set(safe.left, safe.top, safe.right, safe.bottom)
                requestLayout()
            }
            insets
        }
        post { if (isAttachedToWindow) requestApplyInsets() }
    }

    // 系统的收起和切换按钮跨在应用与导航栏之间，给它们铺同一块底色，整块浮窗之外仍由应用接收触摸。
    override fun onDraw(canvas: Canvas) {
        if (navigationHeight == 0) return
        paint.style = Paint.Style.FILL
        paint.color = palette.board
        canvas.drawRect(0f, (height - navigationHeight).toFloat(), width.toFloat(), height.toFloat(), paint)
    }

    fun setTransparency(percent: Int) {
        box.alpha = 1f - percent / 100f
    }

    /** 系统依据窗口坐标分发触摸，区域需与缩放后的可见范围一致。 */
    fun touchableRect(out: Rect) {
        getLocationInWindow(origin)
        val x = origin[0] + box.left
        val y = origin[1] + box.top
        out.set(x, y, x + (box.width * box.scaleX).roundToInt(), y + (box.height * box.scaleY).roundToInt())
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        box.measure(
            MeasureSpec.makeMeasureSpec(dp(360), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        // 旧系统可能已在输入法窗口外让过系统栏，只扣仍与视图重叠的部分。
        getLocationInWindow(origin)
        val edge = dp(6)
        val left = edge + maxOf(0, margins.left - origin[0])
        val top = edge + maxOf(0, margins.top - origin[1])
        val right = edge + maxOf(0, margins.right - (rootView.width - origin[0] - width))
        val nav = maxOf(0, margins.bottom - (rootView.height - origin[1] - height))
        if (nav != navigationHeight) {
            navigationHeight = nav
            invalidate()
        }
        val bottom = edge + maxOf(dp(24), navigationHeight)
        bounds = FloatingBounds(
            (width - left - right).toFloat(), (height - top - bottom).toFloat(),
            density, box.measuredHeight.toFloat() / box.measuredWidth,
        )
        val x = left + bounds.left(position).roundToInt()
        val y = top + bounds.top(position).roundToInt()
        box.scaleX = bounds.pixels(position) / box.measuredWidth
        box.scaleY = box.scaleX
        box.layout(x, y, x + box.measuredWidth, y + box.measuredHeight)
    }

    private fun header() = FrameLayout(context).apply {
        addView(button(false), FrameLayout.LayoutParams(dp(66), LayoutParams.MATCH_PARENT, Gravity.LEFT))
        addView(button(true), FrameLayout.LayoutParams(dp(66), LayoutParams.MATCH_PARENT, Gravity.RIGHT))
        addView(View(context).apply {
            background = GradientDrawable().apply {
                setColor(palette.faint)
                cornerRadius = dp(3).toFloat()
            }
        }, FrameLayout.LayoutParams(dp(36), dp(4), Gravity.CENTER))
        draggable(0)
    }

    private fun button(dock: Boolean) = object : View(context) {
        init {
            contentDescription = context.getString(if (dock) R.string.floating_dock else R.string.floating_transparency_title)
            setOnClickListener { if (dock) listener.toggle() else listener.cycleTransparency() }
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            paint.style = Paint.Style.FILL
            paint.color = if (isPressed) palette.functionalKey else palette.surface
            paint.alpha = 175
            val insetX = 4f * density
            val insetY = 3f * density
            canvas.drawRoundRect(insetX, insetY, width - insetX, height - insetY, cy, cy, paint)
            paint.color = palette.gloss
            if (dock) return PanelIcons.draw(canvas, PanelIcons.Icon.FULL_SIZE, cx, cy, 17f * density, paint)
            val r = 6f * density
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.6f * density
            canvas.drawCircle(cx, cy, r, paint)
            paint.style = Paint.Style.FILL
            canvas.drawArc(cx - r, cy - r, cx + r, cy + r, -90f, 180f, true, paint)
        }
    }

    private fun handles() = FrameLayout(context).apply {
        for (side in listOf(-1, 1)) {
            val handle = object : View(context) {
                override fun onDraw(canvas: Canvas) {
                    paint.color = palette.faint
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 2f * density
                    paint.strokeCap = Paint.Cap.ROUND
                    if (side > 0) canvas.scale(-1f, 1f, width / 2f, height / 2f)
                    for (i in listOf(6f, 12f)) {
                        canvas.drawLine(10f * density, (15f - i) * density, (10f + i) * density, 15f * density, paint)
                    }
                }
            }
            handle.draggable(side)
            addView(handle, FrameLayout.LayoutParams(dp(55), LayoutParams.MATCH_PARENT, if (side < 0) Gravity.LEFT else Gravity.RIGHT))
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun View.draggable(corner: Int) {
        contentDescription = context.getString(if (corner == 0) R.string.floating_move else R.string.floating_resize)
        var from = position
        var downX = 0f
        var downY = 0f
        setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    from = position
                    downX = event.rawX
                    downY = event.rawY
                }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                    position = bounds.drag(from, event.rawX - downX, event.rawY - downY, corner)
                    this@FloatingFrame.requestLayout()
                    if (event.actionMasked == MotionEvent.ACTION_UP) listener.place(position)
                }
                MotionEvent.ACTION_CANCEL -> {
                    position = from
                    this@FloatingFrame.requestLayout()
                }
            }
            true
        }
    }
}
