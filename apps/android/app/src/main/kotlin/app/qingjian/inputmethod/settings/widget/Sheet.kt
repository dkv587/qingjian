package app.qingjian.inputmethod.settings.widget

import android.app.Activity
import android.graphics.Rect
import android.os.Build
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.animation.PathInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.panel.base.PanelIcons.Icon

/**
 * 底部浮起的选项单：盖在整个窗口上（压暗的底点了就收起），卡片离屏幕边留一圈、大圆角。
 * 单选点一项就收起；多选、填字点「完成」「保存」才交出结果；危险操作要再点一次红字按钮；动作列表点一项就做。
 * 返回键 / 返回手势先收起选项单；填字时卡片跟着输入法升起来。
 */
class Sheet private constructor(private val activity: Activity, private val ui: SettingsWidgets) {
    private val colors get() = ui.colors
    private val root = FrameLayout(activity)
    private val card = LinearLayout(activity)
    private var backCallback: Any? = null
    private var closing = false
    private var legacyLayout: ViewTreeObserver.OnGlobalLayoutListener? = null

    /** 收起时调（点了按钮、点了外面、返回手势都算）。 */
    private var onClosed: (() -> Unit)? = null

    private fun show(title: String, note: String?, body: View?, buttons: View) {
        root.apply {
            setBackgroundColor(colors.scrim)
            isFocusableInTouchMode = true
            setOnClickListener { close() }
            setOnKeyListener { _, code, event ->
                if (code == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) close()
                code == KeyEvent.KEYCODE_BACK
            }
        }
        card.apply {
            orientation = LinearLayout.VERTICAL
            background = ui.rounded(colors.sheet, RADIUS)
            elevation = ui.dp(12).toFloat()
            isClickable = true
            setPadding(ui.dp(12), ui.dp(20), ui.dp(12), ui.dp(12))
            addView(ui.text(title, 18f, colors.text, bold = true).apply { gravity = Gravity.CENTER })
            note?.let {
                addView(ui.text(it, 13f, colors.secondary).apply {
                    gravity = Gravity.CENTER
                    setLineSpacing(0f, 1.2f)
                    setPadding(ui.dp(16), ui.dp(6), ui.dp(16), 0)
                })
            }
            body?.let {
                // 先给确认按钮留出高度，横屏或大字号时只缩短可滚动的选项区。
                addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    topMargin = ui.dp(12)
                    if (it is ScrollView) weight = 1f
                })
            }
            addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ui.dp(if (body == null) 16 else 8) })
        }
        val margin = ui.dp(10)
        root.addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply {
            setMargins(margin, 0, margin, ui.dp(BOTTOM_GAP_DP))
        })
        fun fit(left: Int, top: Int, right: Int, bottom: Int) {
            val params = card.layoutParams as FrameLayout.LayoutParams
            val gap = ui.dp(BOTTOM_GAP_DP)
            if (params.leftMargin == margin + left && params.rightMargin == margin + right &&
                params.topMargin == top && params.bottomMargin == gap + bottom
            ) return
            params.setMargins(margin + left, top, margin + right, gap + bottom)
            card.requestLayout()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            root.setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                fit(bars.left, bars.top, bars.right, maxOf(bars.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom))
                insets
            }
        }
        (activity.window.decorView as ViewGroup).addView(root, MATCH_PARENT, MATCH_PARENT)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            // 浮层直接放在 DecorView 上，旧系统只缩内容区，需要按实际可见窗口避让键盘。
            val visible = Rect()
            val location = IntArray(2)
            legacyLayout = ViewTreeObserver.OnGlobalLayoutListener {
                root.getWindowVisibleDisplayFrame(visible)
                root.getLocationOnScreen(location)
                fit(
                    (visible.left - location[0]).coerceAtLeast(0),
                    (visible.top - location[1]).coerceAtLeast(0),
                    (location[0] + root.width - visible.right).coerceAtLeast(0),
                    (location[1] + root.height - visible.bottom).coerceAtLeast(0),
                )
            }.also { root.viewTreeObserver.addOnGlobalLayoutListener(it) }
        }
        root.requestApplyInsets()
        root.requestFocus()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val callback = OnBackInvokedCallback { close() }
            activity.onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
            backCallback = callback
        }
        root.alpha = 0f
        root.animate().alpha(1f).setDuration(FADE_MS).start()
        card.post {
            card.translationY = card.height.toFloat() / 2
            card.animate().translationY(0f).setDuration(SLIDE_MS).setInterpolator(EASE).start()
        }
    }

    fun close() {
        if (closing) return
        closing = true
        legacyLayout?.let { root.viewTreeObserver.removeOnGlobalLayoutListener(it) }
        activity.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(root.windowToken, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            (backCallback as? OnBackInvokedCallback)?.let(activity.onBackInvokedDispatcher::unregisterOnBackInvokedCallback)
        }
        onClosed?.invoke()
        card.animate().translationY(card.height.toFloat() / 3).setDuration(FADE_MS).start()
        root.animate().alpha(0f).setDuration(FADE_MS).withEndAction {
            (root.parent as? ViewGroup)?.removeView(root)
        }.start()
    }

    /** 选项单里的一行：整行可按，按下变底色，右边放 [trailing]。 */
    private fun item(label: String, color: Int, bold: Boolean, trailing: View?, onClick: () -> Unit) = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = ui.dp(54)
        setPadding(ui.dp(16), 0, ui.dp(16), 0)
        background = ui.pressable(16f, colors.sheet)
        setOnClickListener { onClick() }
        addView(ui.text(label, 16f, color, bold), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        trailing?.let(::addView)
    }

    /** 选项多时只占屏幕一半多一点，里面滚。 */
    private fun list(rows: List<View>): View {
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            rows.forEach(::addView)
        }
        val limit = (activity.resources.displayMetrics.heightPixels * 0.55f).toInt()
        return object : ScrollView(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val bounded = when (MeasureSpec.getMode(heightMeasureSpec)) {
                    MeasureSpec.EXACTLY -> heightMeasureSpec
                    MeasureSpec.AT_MOST -> MeasureSpec.makeMeasureSpec(minOf(limit, MeasureSpec.getSize(heightMeasureSpec)), MeasureSpec.AT_MOST)
                    else -> MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST)
                }
                super.onMeasure(widthMeasureSpec, bounded)
            }
        }.apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(column)
        }
    }

    private fun pill(label: String, background: Int, color: Int, onClick: () -> Unit) = ui.text(label, 16f, color, bold = true).apply {
        gravity = Gravity.CENTER
        this.background = ui.rounded(background, 25f)
        foreground = ui.pressable(25f, android.graphics.Color.TRANSPARENT)
        setOnClickListener { onClick() }
    }

    private fun buttons(vararg pills: View) = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        pills.forEachIndexed { index, pill ->
            addView(pill, LinearLayout.LayoutParams(0, ui.dp(50), 1f).apply { if (index > 0) marginStart = ui.dp(8) })
        }
    }

    private fun cancel() = pill(activity.getString(android.R.string.cancel), colors.field, colors.text) { close() }

    /** 多选的圆圈：选中实心竹青带勾，没选是一圈灰线。 */
    private fun checkCircle(on: Boolean) = (if (on) ui.icon(Icon.CHECK, colors.onBrand, 14f) else View(activity)).apply {
        background = ui.rounded(if (on) colors.brand else android.graphics.Color.TRANSPARENT, 11f).apply {
            if (!on) setStroke(ui.dp(1) * 3 / 2, ui.colors.faint)
        }
        layoutParams = LinearLayout.LayoutParams(ui.dp(22), ui.dp(22))
    }

    companion object {
        private const val RADIUS = 30f
        private const val BOTTOM_GAP_DP = 12
        private const val FADE_MS = 180L
        private const val SLIDE_MS = 250L

        /** 配对码的有效期，与 qingjian-clipboard-sync 的 `PAIR_CODE_LIFETIME` 一致。 */
        private const val CODE_SECONDS = 120
        private val EASE = PathInterpolator(0.2f, 0.9f, 0.3f, 1f)

        /** 单选：当前项竹青字带勾，点一项交出下标并收起。 */
        fun pick(activity: Activity, ui: SettingsWidgets, title: String, note: String?, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
            val sheet = Sheet(activity, ui)
            val rows = options.mapIndexed { index, label ->
                val on = index == selected
                sheet.item(label, if (on) ui.colors.brand else ui.colors.text, on, if (on) ui.icon(Icon.CHECK, ui.colors.brand, 20f) else null) {
                    sheet.close()
                    if (!on) onPick(index)
                }
            }
            sheet.show(title, note, sheet.list(rows), sheet.buttons(sheet.cancel()))
        }

        /** 多选：点行切换勾选，「完成」（或 [doneLabel]）交出结果；[needOne] 时一项都没勾按钮不响应。 */
        fun checks(
            activity: Activity, ui: SettingsWidgets, title: String, note: String?, options: List<String>, checked: BooleanArray,
            doneLabel: String = activity.getString(R.string.sheet_done), needOne: Boolean = false,
            onCancel: (() -> Unit)? = null, onDone: (BooleanArray) -> Unit,
        ) {
            val sheet = Sheet(activity, ui)
            sheet.onClosed = onCancel
            val picked = checked.copyOf()
            val rows = options.mapIndexed { index, label ->
                val holder = FrameLayout(activity).apply { addView(sheet.checkCircle(picked[index])) }
                sheet.item(label, ui.colors.text, false, holder) {
                    picked[index] = !picked[index]
                    holder.removeAllViews()
                    holder.addView(sheet.checkCircle(picked[index]))
                }
            }
            val done = sheet.pill(doneLabel, ui.colors.brand, ui.colors.onBrand) {
                if (needOne && picked.none { it }) return@pill
                sheet.onClosed = null
                sheet.close()
                onDone(picked)
            }
            sheet.show(title, note, sheet.list(rows), sheet.buttons(sheet.cancel(), done))
        }

        /**
         * 配对码：一格一个数字的大字，下面倒数还剩多久；到时间调 [onRenew] 换一个新的（拿不到就收起）。
         * 返回这张选项单，配对成功时调用方收起它；[onClosed] 在收起时调。
         */
        fun code(activity: Activity, ui: SettingsWidgets, title: String, note: String, code: String, onRenew: () -> String?, onClosed: () -> Unit): Sheet {
            val sheet = Sheet(activity, ui)
            sheet.onClosed = onClosed
            val digits = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            val left = ui.text("", 13f, ui.colors.secondary).apply {
                gravity = Gravity.CENTER
                setPadding(0, ui.dp(12), 0, 0)
            }
            fun fill(value: String) {
                digits.removeAllViews()
                value.forEachIndexed { index, digit ->
                    digits.addView(ui.text(digit.toString(), 28f, ui.colors.text, bold = true).apply {
                        gravity = Gravity.CENTER
                        background = ui.rounded(ui.colors.field, 14f)
                    }, LinearLayout.LayoutParams(ui.dp(42), ui.dp(56)).apply { if (index > 0) marginStart = ui.dp(8) })
                }
            }
            fill(code)
            var remaining = CODE_SECONDS
            val tick = object : Runnable {
                override fun run() {
                    if (sheet.closing) return
                    if (remaining <= 0) {
                        val next = onRenew() ?: return sheet.close()
                        fill(next)
                        remaining = CODE_SECONDS
                    }
                    left.text = activity.getString(R.string.sync_code_left, remaining / 60, remaining % 60)
                    remaining--
                    left.postDelayed(this, 1000)
                }
            }
            val body = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(digits)
                addView(left)
            }
            sheet.show(title, note, body, sheet.buttons(sheet.pill(activity.getString(R.string.close), ui.colors.field, ui.colors.text) { sheet.close() }))
            tick.run()
            return sheet
        }

        /** 危险操作确认：[note] 写后果，红底的 [action] 再点一次才做。 */
        fun confirm(
            activity: Activity, ui: SettingsWidgets, title: String, note: String?, action: String,
            onCancel: (() -> Unit)? = null, onConfirm: () -> Unit,
        ) {
            val sheet = Sheet(activity, ui)
            sheet.onClosed = onCancel
            val go = sheet.pill(action, ui.colors.danger, 0xFFFFFFFF.toInt()) {
                sheet.onClosed = null
                sheet.close()
                onConfirm()
            }
            sheet.show(title, note, null, sheet.buttons(sheet.cancel(), go))
        }

        fun message(activity: Activity, ui: SettingsWidgets, title: String, message: String) {
            val sheet = Sheet(activity, ui)
            val body = ui.text(message, 16f, ui.colors.text).apply {
                setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8))
                setTextIsSelectable(true)
            }
            val done = sheet.pill(activity.getString(android.R.string.ok), ui.colors.brand, ui.colors.onBrand) { sheet.close() }
            sheet.show(title, null, sheet.list(listOf(body)), sheet.buttons(done))
        }

        /** 动作列表：每项一行居中，[danger] 里的下标用红字；点一项收起再做。 */
        fun actions(
            activity: Activity, ui: SettingsWidgets, title: String, note: String?, labels: List<String>,
            danger: Set<Int> = emptySet(), onPick: (Int) -> Unit,
        ) {
            val sheet = Sheet(activity, ui)
            val rows = labels.mapIndexed { index, label ->
                sheet.item(label, if (index in danger) ui.colors.danger else ui.colors.text, false, null) {
                    sheet.close()
                    onPick(index)
                }.apply { (getChildAt(0) as android.widget.TextView).gravity = Gravity.CENTER }
            }
            sheet.show(title, note, sheet.list(rows), sheet.buttons(sheet.cancel()))
        }

        /**
         * 填一行字：输入框预填 [current]（[secret] 时按密码显示、不预填），弹出时就拉起输入法；
         * 「保存」（或 [action]）交出去掉首尾空白的字。
         */
        fun text(
            activity: Activity, ui: SettingsWidgets, title: String, note: String?, current: String, hint: String?, inputType: Int,
            secret: Boolean = false, action: String = activity.getString(R.string.sheet_save),
            privateInput: Boolean = false, onSave: (String) -> Unit,
        ) {
            val sheet = Sheet(activity, ui)
            val field = EditText(activity).apply {
                setSingleLine()
                this.inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else inputType
                if (!secret) {
                    setText(current)
                    setSelection(current.length)
                }
                hint?.let(::setHint)
                setHintTextColor(ui.colors.faint)
                setTextColor(ui.colors.text)
                textSize = 16f
                background = ui.rounded(ui.colors.field, 16f)
                setPadding(ui.dp(16), 0, ui.dp(16), 0)
                minimumHeight = ui.dp(52)
                imeOptions = EditorInfo.IME_ACTION_DONE
                if (privateInput) imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            }
            val save = {
                sheet.close()
                onSave(field.text.toString().trim())
            }
            field.setOnEditorActionListener { _, id, _ -> (id == EditorInfo.IME_ACTION_DONE).also { if (it) save() } }
            val go = sheet.pill(action, ui.colors.brand, ui.colors.onBrand) { save() }
            val body = FrameLayout(activity).apply {
                setPadding(ui.dp(4), 0, ui.dp(4), 0)
                addView(field, FrameLayout.LayoutParams(MATCH_PARENT, ui.dp(52)))
            }
            sheet.show(title, note, body, sheet.buttons(sheet.cancel(), go))
            field.post {
                field.requestFocus()
                activity.getSystemService(InputMethodManager::class.java).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }
}
