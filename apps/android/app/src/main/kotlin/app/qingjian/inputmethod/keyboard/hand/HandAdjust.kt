//! 单手宽度调节条复用设置页滑杆。松手时才移动键盘，避免右手模式下滑杆跟着手指一起偏移。

package app.qingjian.inputmethod.keyboard.hand

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.settings.Settings
import app.qingjian.inputmethod.settings.widget.Slider
import app.qingjian.inputmethod.theme.Palette

@SuppressLint("ViewConstructor")
internal class HandAdjust(context: Context, palette: Palette, initial: Int, done: () -> Unit) : LinearLayout(context) {
    init {
        val dp = resources.displayMetrics.density
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(palette.board)
        isClickable = true
        val value = TextView(context).apply {
            text = "$initial%"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(palette.text)
        }
        addView(value, LayoutParams((54 * dp).toInt(), LayoutParams.MATCH_PARENT))
        val slider = Slider(context, HandMode.MIN, HandMode.MAX, 1, initial, palette.brand, palette.functionalKey)
        slider.contentDescription = context.getString(R.string.hand_width)
        slider.onChange = { value.text = "$it%" }
        slider.onCommit = { Settings.preferences(context).edit().putInt(Settings.KEY_HAND_WIDTH, it).apply() }
        addView(slider, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(TextView(context).apply {
            setText(R.string.hand_done)
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(palette.brand)
            setOnClickListener { done() }
        }, LayoutParams((58 * dp).toInt(), LayoutParams.MATCH_PARENT))
    }
}
