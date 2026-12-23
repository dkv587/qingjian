package app.qingjian.inputmethod.service

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.qingjian.inputmethod.candidates.CandidateBarView
import app.qingjian.inputmethod.candidates.CandidateGrid
import app.qingjian.inputmethod.candidates.StripSource
import app.qingjian.inputmethod.candidates.defaultHighlight
import app.qingjian.inputmethod.candidates.grid.GridPinyin
import app.qingjian.inputmethod.core.frame.Candidate
import app.qingjian.inputmethod.keyboard.BottomActionsView
import app.qingjian.inputmethod.keyboard.KeyboardView
import app.qingjian.inputmethod.keyboard.hand.HandAdjust
import app.qingjian.inputmethod.keyboard.hand.HandFrame
import app.qingjian.inputmethod.keyboard.hand.HandMode
import app.qingjian.inputmethod.keyboard.landscape.LandscapeFrame
import app.qingjian.inputmethod.keyboard.landscape.LandscapeLayout
import app.qingjian.inputmethod.panel.CatalogPanel
import app.qingjian.inputmethod.panel.EditPanel
import app.qingjian.inputmethod.panel.FunctionPanel
import app.qingjian.inputmethod.panel.KeyboardPickerPanel
import app.qingjian.inputmethod.panel.PanelActions
import app.qingjian.inputmethod.panel.PanelKind
import app.qingjian.inputmethod.panel.ToolbarPanel
import app.qingjian.inputmethod.panel.VoicePanel
import app.qingjian.inputmethod.panel.clipboard.ClipboardPanel
import app.qingjian.inputmethod.panel.clipboard.PiecesPanel
import app.qingjian.inputmethod.panel.editor.FloatingEditor
import app.qingjian.inputmethod.settings.BottomAction
import app.qingjian.inputmethod.settings.Settings
import app.qingjian.inputmethod.settings.ToolbarTool
import app.qingjian.inputmethod.theme.Palette

/**
 * 输入法的整块视图：候选条 + 键盘，全面屏适配开着且角上放了键时底下再接一条操作条，否则只让出导航栏的高度（悬浮键盘里两样都不要）。
 * 面板（[PanelKind]）盖在候选条与键盘那一整块上，高度跟键盘走；底下的键盘留着占位，关面板就露出来。
 */
class InputPanel(
    private val context: Context,
    settings: Settings,
    barListener: CandidateBarView.Listener,
    stripSource: StripSource,
    keyboardListener: KeyboardView.Listener,
    private val actions: PanelActions,
    onBottomAction: (BottomAction) -> Unit,
    /** 悬浮键盘里浮着用：不接底下的操作条，也不让导航栏。 */
    private val floating: Boolean = false,
) {
    private val config = context.resources.configuration
    private val wide = !floating && config.orientation == Configuration.ORIENTATION_LANDSCAPE
    private val compact = wide || floating

    private fun adjusted(value: Settings): Settings = if (wide) value.copy(
        heightPercent = LandscapeLayout.heightPercent(config.screenHeightDp), fullscreenAdapt = false,
    ) else value

    var settings = adjusted(settings)
        private set

    private val palette = Palette.of(settings.theme, settings.appearance.dark(context))

    val bar = CandidateBarView(
        context, palette, settings.textSize.scale, stripSource,
        when {
            wide -> settings.toolbar - ToolbarTool.ONE_HAND - ToolbarTool.RESIZE - ToolbarTool.FLOATING
            floating -> settings.toolbar - ToolbarTool.ONE_HAND - ToolbarTool.RESIZE
            else -> settings.toolbar
        }, barListener,
    ).apply { setHandMode(if (compact) HandMode.STANDARD else settings.handMode) }

    /** Android 11 自动填充服务交给输入法的建议，内容由系统托管。 */
    val inlineSuggestions = InlineSuggestionsHost(context, palette)
    val keyboard = KeyboardView(context, palette, this.settings, keyboardListener)

    /** 开着的面板；null 是键盘。 */
    var openPanel: PanelKind? = null
        private set

    private var panelView: View? = null

    fun updateToolbox(next: Settings) {
        settings = if (compact) next.copy(heightPercent = settings.heightPercent, fullscreenAdapt = false) else next
        keyboard.updateGestures(settings)
        (panelView as? FunctionPanel)?.updateSettings(settings)
    }

    private fun refreshSuggestions() {
        val shown = bar.acceptsSuggestions && inlineSuggestions.hasSuggestions
        bar.toolsReplaced = shown
        landscape?.refreshToolbar()
        inlineSuggestions.visibility = if (shown) View.VISIBLE else View.GONE
    }

    private val toolbar = FrameLayout(context).apply {
        clipChildren = false
        clipToPadding = false
        addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, bar.barHeight.toInt()))
        addView(inlineSuggestions, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, bar.barHeight.toInt()).apply {
            leftMargin = bar.toolbarEdgeWidth
            rightMargin = bar.toolbarEdgeWidth
        })
        inlineSuggestions.onChanged = ::refreshSuggestions
        bar.onToolbarStateChanged = ::refreshSuggestions
    }

    private val landscape = if (wide) LandscapeFrame(toolbar, bar, keyboard, palette, actions, settings.textSize.scale) else null

    fun allowSplit(value: Boolean) {
        landscape?.eligible = value
    }

    fun showComposition(preedit: String, candidates: List<Candidate>) {
        val highlight = candidates.defaultHighlight(settings.highlightFirstFollowUp)
        bar.show(preedit, candidates, highlight)
        landscape?.words?.show(preedit, candidates, highlight)
    }

    // 顶排按键的气泡要画到候选条上，一路都不裁子视图
    private val main: View = landscape ?: object : LinearLayout(context) {
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (adjustment != null && event.actionMasked == MotionEvent.ACTION_DOWN && event.y >= keyboard.top) {
                finishAdjustment()
            }
            return super.dispatchTouchEvent(event)
        }

        override fun dispatchDraw(canvas: Canvas) {
            super.dispatchDraw(canvas)
            keyboard.drawClearHint(canvas)
        }
    }.apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
        addView(toolbar)
        addView(keyboard)
    }

    private val stack = Stack(context, main).apply {
        clipChildren = false
        clipToPadding = false
        addView(main)
    }

    private var adjustment: HandAdjust? = null

    private fun finishAdjustment() {
        adjustment?.let(toolbar::removeView)
        adjustment = null
    }

    private fun adjustWidth() {
        if (adjustment != null) return finishAdjustment()
        if (openPanel != null) actions.closePanel()
        adjustment = HandAdjust(context, palette, settings.handWidth, ::finishAdjustment).also {
            toolbar.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, bar.barHeight.toInt()))
        }
    }

    private fun selectHand(mode: HandMode) {
        finishAdjustment()
        Settings.preferences(context).edit().putString(Settings.KEY_HAND_MODE, mode.name).apply()
    }

    fun toggleHand() {
        if (compact) return
        close()
        selectHand(if (settings.handMode == HandMode.STANDARD) HandMode.RIGHT else HandMode.STANDARD)
    }

    fun updateHand(mode: HandMode, percent: Int) {
        if (mode != settings.handMode) finishAdjustment()
        settings = settings.copy(handMode = mode, handWidth = percent)
        if (!compact) bar.setHandMode(mode)
        handFrame?.update(mode, percent)
    }

    private val handFrame = if (compact) null else HandFrame(
        stack, palette, bar.barHeight.toInt(), settings.handMode, settings.handWidth, ::selectHand, ::adjustWidth,
    )

    /** 建视图时量到的导航栏高度；用户换导航方式（手势 ↔ 三键）后会过时，见 [stale]。 */
    private val bottomInset = navigationBarHeight(context)

    // 底部操作条显隐会改变窗口高度，等工具箱关掉再同步，避免连点时目标移动。
    private val bottomActions = if (compact || (settings.bottomLeft == BottomAction.NONE && settings.bottomRight == BottomAction.NONE)) {
        null
    } else {
        BottomActionsView(context, palette, settings.bottomLeft, settings.bottomRight, onBottomAction)
    }

    private val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(palette.board)
        clipChildren = false
        clipToPadding = false
        addView(handFrame ?: stack)
        if (floating) return@apply
        setPadding(0, 0, 0, bottomInset)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // 手势导航下，输入法窗口还会在 captionBar 里画收起和切换键，可能高于普通导航栏。
            val systemControls = WindowInsets.Type.systemBars() or WindowInsets.Type.tappableElement() or
                WindowInsets.Type.mandatorySystemGestures()
            setOnApplyWindowInsetsListener { _, insets ->
                val bottom = maxOf(bottomInset, insets.getInsets(systemControls).bottom)
                if (paddingBottom != bottom) {
                    setPadding(0, 0, 0, bottom)
                    // 切换导航方式时，边距可能在首轮测量中才送达，下一轮重新量窗口高度。
                    post { if (isAttachedToWindow) requestLayout() }
                }
                insets
            }
            // 重新挂载时主动要一次边距。根窗口的普通导航栏高度可能不含输入法的收起、切换键。
            post { if (isAttachedToWindow) requestApplyInsets() }
        }
        bottomActions?.let {
            it.visibility = if (settings.fullscreenAdapt) View.VISIBLE else View.GONE
            addView(it)
        }
    }

    /** 系统画的收起、切换键跟随键盘实际配色，主题可能锁定深浅色。 */
    @Suppress("DEPRECATION")
    fun styleNavigationBar(window: Window) {
        val light = !palette.dark
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (light) mask else 0, mask)
        } else {
            val decor = window.decorView
            val mask = View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            val flags = decor.systemUiVisibility
            decor.systemUiVisibility = if (light) flags or mask else flags and mask.inv()
        }
        // Android 15 起由底板铺到系统栏下方，旧版三键导航有独立底色。
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            window.navigationBarColor = palette.board
        }
    }

    /** 打开 [kind]；拆词要带上那段文字 [text]。 */
    fun open(kind: PanelKind, text: String = "") {
        close()
        val header = bar.barHeight
        val panel = when (kind) {
            PanelKind.FUNCTIONS -> FunctionPanel(context, palette, actions, header, settings, ::toggleHand, compact)
            PanelKind.KEYBOARDS -> {
                val current = Settings.readLayout(Settings.preferences(context))
                KeyboardPickerPanel(context, palette, actions, header, current)
            }
            PanelKind.TOOLBAR -> ToolbarPanel(context, palette, actions, header, settings.toolbar)
            PanelKind.SYMBOLS, PanelKind.EMOJI -> CatalogPanel(
                context, palette, actions, header, kind,
                leftThumb = settings.arrangement == Settings.Arrangement.LEFT_THUMB,
            )
            PanelKind.CANDIDATES -> CandidateGrid(context, palette, actions, header, settings.textSize.scale, bar)
            PanelKind.CLIPBOARD, PanelKind.PHRASES -> ClipboardPanel(context, palette, actions, header, phrasesFirst = kind == PanelKind.PHRASES)
            PanelKind.PIECES -> PiecesPanel(context, palette, actions, header, text)
            PanelKind.EDIT -> EditPanel(context, palette, actions, header)
            // 语音面板带着回调，由 [openVoice] 盖上
            PanelKind.VOICE -> return
        }
        cover(kind, panel)
    }

    /** 盖上语音面板：右边那块写 [actionLabel]，点各块接回 [actions]。 */
    fun openVoice(actionLabel: String, actions: VoicePanel.Actions): VoicePanel {
        close()
        return VoicePanel(
            context, palette, actionLabel, actions, bar.barHeight,
            revealKeys = { allowPreview ->
                main.visibility = View.VISIBLE
                keyboard.showVoiceFinish(allowPreview)
            },
            hitsSpace = keyboard::onSpaceFace,
        ).also { cover(PanelKind.VOICE, it) }
    }

    private fun cover(kind: PanelKind, panel: View) {
        finishAdjustment()
        stack.addView(panel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        main.visibility = View.INVISIBLE
        panelView = panel
        openPanel = kind
        handFrame?.fullPanel = when (kind) {
            PanelKind.CANDIDATES, PanelKind.SYMBOLS, PanelKind.EMOJI, PanelKind.VOICE -> false
            else -> true
        }
        overlay?.bringToFront()
    }

    /** 一直盖在最上面的一层（同步的边缘光）。放进 [stack] 而不是在外面再包一层：输入法的视图外面多包一层，键盘就贴到屏幕顶上去了。 */
    fun addOverlay(view: View) {
        overlay = view
        stack.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private var overlay: View? = null

    val view: View get() = root

    /** 在候选条位置显示系统自动填充服务提供的内联视图。 */
    fun showInlineSuggestions(response: android.view.inputmethod.InlineSuggestionsResponse) {
        inlineSuggestions.show(response)
    }

    /** 清掉上一输入框留下的内联自动填充视图。 */
    fun clearInlineSuggestions() {
        inlineSuggestions.clear()
    }

    /** 编辑条（常用语编辑框、快捷翻译）摆在最上面（键盘照常可打）；[editor] 为 null 收起。 */
    fun showEditor(editor: View?) {
        root.getChildAt(0)?.takeIf { it is FloatingEditor }?.let(root::removeView)
        editor?.let { root.addView(it, 0) }
    }

    /** 剪贴板面板开着时重读（系统剪贴板刚记进一条）。 */
    fun refreshClipboard() {
        if (openPanel == PanelKind.CLIPBOARD) open(PanelKind.CLIPBOARD)
    }

    /** 编辑板开着时重画（输入框里选中的字变了，复制、剪切跟着亮或灰）。 */
    fun refreshEdit() {
        if (openPanel == PanelKind.EDIT) panelView?.invalidate()
    }

    /** 候选展开开着时换上这一帧的拼音与候选。 */
    fun showCandidates(preedit: String, candidates: List<Candidate>, singleChars: Boolean, pinyin: GridPinyin) {
        (panelView as? CandidateGrid)?.show(preedit, candidates, singleChars, pinyin)
    }

    /** 回到键盘；没开面板时什么都不做。 */
    fun close() {
        bottomActions?.visibility = if (settings.fullscreenAdapt) View.VISIBLE else View.GONE
        if (openPanel == PanelKind.VOICE) keyboard.showVoiceFinish(false)
        panelView?.let(stack::removeView)
        panelView = null
        openPanel = null
        handFrame?.fullPanel = false
        main.visibility = View.VISIBLE
    }

    /** 先量键盘那一块，面板一律量成同样高；MATCH_PARENT 在输入法窗口里会撑满整屏。 */
    private class Stack(context: Context, private val main: View) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            measureChild(main, widthMeasureSpec, heightMeasureSpec)
            val height = MeasureSpec.makeMeasureSpec(main.measuredHeight, MeasureSpec.EXACTLY)
            for (i in 0 until childCount) {
                getChildAt(i).takeIf { it !== main }?.measure(widthMeasureSpec, height)
            }
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), main.measuredHeight)
        }
    }

    /**
     * 导航栏高度变了（换了手势 / 三键导航）：输入法进程不一定重建视图，留着旧的底边，三键的导航栏会盖住最下一排键。
     * 服务每次弹键盘时问一次，变了就重建。
     */
    fun stale(): Boolean = navigationBarHeight(context) != bottomInset

    /** 输入法视图还没挂到窗口或系统没下发边距时，用普通导航栏高度兜底。 */
    private fun navigationBarHeight(context: Context): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return context.getSystemService(WindowManager::class.java).currentWindowMetrics.windowInsets
                .getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom
        }
        val id = context.resources.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else 0
    }
}
