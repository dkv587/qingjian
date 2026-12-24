package app.qingjian.inputmethod.service

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import app.qingjian.inputmethod.R
import app.qingjian.inputmethod.candidates.CandidateBarView
import app.qingjian.inputmethod.clipboard.ClipboardImageProvider
import app.qingjian.inputmethod.clipboard.ClipboardImageSaver
import app.qingjian.inputmethod.clipboard.sync.ClipboardSync
import app.qingjian.inputmethod.clipboard.ClipboardWatcher
import app.qingjian.inputmethod.clipboard.sync.NeonEdgeView
import app.qingjian.inputmethod.settings.PrivacyMode
import org.json.JSONObject
import app.qingjian.inputmethod.contacts.ContactsSync
import app.qingjian.inputmethod.core.AppLog
import app.qingjian.inputmethod.core.Engine
import app.qingjian.inputmethod.core.frame.Candidate
import app.qingjian.inputmethod.core.store.ClipboardStore
import app.qingjian.inputmethod.core.store.PhraseItem
import app.qingjian.inputmethod.core.store.Shuangpin
import app.qingjian.inputmethod.keyboard.KeyboardView
import app.qingjian.inputmethod.keyboard.SendHold
import app.qingjian.inputmethod.keyboard.ShiftState
import app.qingjian.inputmethod.keyboard.layout.Key
import app.qingjian.inputmethod.keyboard.layout.KeyboardLayout
import app.qingjian.inputmethod.panel.CursorMove
import app.qingjian.inputmethod.panel.PanelActions
import app.qingjian.inputmethod.panel.PanelKind
import app.qingjian.inputmethod.panel.VoicePanel
import app.qingjian.inputmethod.panel.editor.FloatingEditor
import app.qingjian.inputmethod.service.input.RangeDelete
import app.qingjian.inputmethod.service.input.AppLanguage
import app.qingjian.inputmethod.service.input.Composer
import app.qingjian.inputmethod.service.input.Language
import app.qingjian.inputmethod.service.input.enterLabel
import app.qingjian.inputmethod.service.input.wantsDirectInput
import app.qingjian.inputmethod.service.input.wantsPlainPunctuation
import app.qingjian.inputmethod.service.input.wantsNumbers
import app.qingjian.inputmethod.service.input.wantsPrivacy
import app.qingjian.inputmethod.service.floating.FloatingMode
import app.qingjian.inputmethod.settings.BottomAction
import app.qingjian.inputmethod.settings.FloatingKeyboard
import app.qingjian.inputmethod.settings.Settings
import app.qingjian.inputmethod.settings.ToolbarTool
import app.qingjian.inputmethod.settings.home.MainActivity
import app.qingjian.inputmethod.settings.page.PageActivity
import app.qingjian.inputmethod.settings.page.VoiceSettingsActivity
import app.qingjian.inputmethod.translate.QuickTranslate
import app.qingjian.inputmethod.verification.Presenter
import app.qingjian.inputmethod.voice.SpeechModels
import app.qingjian.inputmethod.voice.VoiceInput
import kotlin.concurrent.thread

/** 输入法服务：管生命周期、设置与视图，输入逻辑在 [Composer]。 */
class QingjianInputMethodService :
    InputMethodService(), Composer.Host, CandidateBarView.Listener, KeyboardView.Listener, PanelActions, VoiceInput.Host,
    FloatingMode.Host, FloatingEditors.Host {
    private lateinit var engine: Engine
    private lateinit var composer: Composer
    private var panel: InputPanel? = null
    private val paste = Presenter(this, { panel }, { editor != null }) { clipboardWatcher.textFor(it) }

    private val floating = FloatingMode(this, this)

    private lateinit var cloud: CloudServices

    private var enterLabel: String? = null

    private var shownPreedit = ""
    private var shownCandidates: List<Candidate> = emptyList()

    private var resizeFrom: Int? = null

    private val clipboardWatcher by lazy { ClipboardWatcher(this) }

    private var neon: NeonEdgeView? = null

    /** 同步的事件：键盘边缘亮灯，收到内容后开着的剪贴板面板重读。 */
    private val syncListener = object : ClipboardSync.Listener {
        override fun onSyncEvent(type: String, event: JSONObject) {
            val glow = neon?.takeIf { ClipboardSync.neonEnabled(this@QingjianInputMethodService) }
            when (type) {
                "started" -> glow?.start()
                "progress" -> glow?.speed(event.optLong("speed"))
                "finished" -> {
                    glow?.finish(true)
                    panel?.refreshClipboard()
                }
                "failed" -> glow?.finish(false)
            }
        }
    }

    /** 浮在键盘上方接管打字的编辑条（常用语编辑框、快捷翻译）；null 是没开。 */
    private lateinit var editors: FloatingEditors
    private val editor: FloatingEditor? get() = if (::editors.isInitialized) editors.current else null

    private lateinit var quickTranslate: QuickTranslate

    /** 语音输入：长按空格、工具栏话筒、全面屏底栏的语音键都进它。 */
    private lateinit var voice: VoiceInput

    /** 返回键关了面板，它的抬起也要吞掉。 */
    private var backConsumed = false

    /** 输入框里的选区（[onUpdateSelection] 跟着改）；两头相同是没选中字，编辑板据此亮或灰复制、剪切。 */
    private var selectionStart = 0
    private var selectionEnd = 0

    /** 编辑板选字时不动的那一头；另一头跟着方向键走。 */
    private val cursor = EditorCursor()

    private var writingSettings = false

    override fun writeSettings(block: () -> Unit) {
        writingSettings = true
        try {
            block()
        } finally {
            writingSettings = false
        }
    }

    private val settingsListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (AppLanguage.isMapping(key)) return@OnSharedPreferenceChangeListener
        contacts.sync()
        if (writingSettings) return@OnSharedPreferenceChangeListener
        if (key == Settings.KEY_APP_LANGUAGE) return@OnSharedPreferenceChangeListener
        if (key == PrivacyMode.KEY) {
            voice.cancel()
            if (quickTranslate.bar != null) closeEditor()
            cloud.syncVoice()
            cloud.sync()
            return@OnSharedPreferenceChangeListener
        }
        if (key == Settings.KEY_HAND_MODE || key == Settings.KEY_HAND_WIDTH) {
            // 仅移动和重新测量现有视图，保留组句、候选、键盘高度和系统导航栏边距。
            panel?.updateHand(Settings.handMode(prefs), Settings.handWidth(prefs))
        } else if (key == Settings.KEY_LAYOUT) {
            // 只换键位。替换整个输入视图会丢失系统在输入法窗口内下发的导航按钮高度。
            composer.layout = Settings.readLayout(prefs)
            showKeyboard()
        } else {
            setInputView(onCreateInputView())
        }
    }

    private lateinit var contacts: ContactsSync

    override fun onCreate() {
        super.onCreate()
        AppLog.info("ime create")
        engine = Engine(this) {
            composer.onEngineReady()
            cloud.sync()
            cloud.syncVoice()
            contacts.sync()
        }
        contacts = ContactsSync(this, engine)
        cloud = CloudServices(this, engine)
        composer = Composer(engine, this)
        quickTranslate = QuickTranslate(engine) { currentInputConnection }
        editors = FloatingEditors(this, engine, composer, cloud, quickTranslate, this)
        voice = VoiceInput(this, engine, this)
        languages.initial(composer)
        Settings.preferences(this).registerOnSharedPreferenceChangeListener(settingsListener)
        cloud.start()
        clipboardWatcher.onChanged = { panel?.refreshClipboard() }
        paste.start()
        clipboardWatcher.start()
        ClipboardSync.addListener(syncListener)
        ClipboardSync.apply(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        SpeechModels.clear()
    }

    override fun onDestroy() {
        voice.cancel()
        SpeechModels.clear()
        AppLog.info("ime destroy")
        clipboardWatcher.stop()
        paste.stop()
        contacts.stop()
        ClipboardSync.removeListener(syncListener)
        Settings.preferences(this).unregisterOnSharedPreferenceChangeListener(settingsListener)
        cloud.stop()
        engine.close()
        super.onDestroy()
    }

    override fun onCreateInputView(): View = createPanel(switchingFloat = false)

    private fun createPanel(switchingFloat: Boolean): View {
        voice.cancel()
        panel?.clearInlineSuggestions()
        val target = floating.target()
        AppLog.info("create input view${if (target != null) " (floating keyboard)" else ""}")
        val floatingSettings = target?.let { FloatingKeyboard.load(this) }
        val normal = Settings.load(this)
        val settings = if (target == null) normal else
            normal.copy(heightPercent = FloatingKeyboard.HEIGHT_PERCENT, fullscreenAdapt = false)
        composer.configure(settings, hideGlosses = floatingSettings?.glosses == false)
        engine.setAppearance(settings.theme, settings.textSize.scale)
        cloud.sync(settings)
        // 悬浮与停靠沿用同一套方案，重设会把未选的拼音原样提交。
        if (!switchingFloat) composer.applyScheme()
        val panel = InputPanel(
            this, settings, this,
            stripSource = { highlighted, dark, visibleWidth -> engine.renderStrip(highlighted, dark, visibleWidth) },
            keyboardListener = this,
            actions = this,
            onBottomAction = ::onBottomAction,
            floating = target != null,
        )
        this.panel = panel
        window.window?.let(panel::styleNavigationBar)
        panel.view.post { if (this.panel === panel) paste.refresh() }
        showKeyboard()
        if (switchingFloat) composer.redrawComposition()
        floating.wrap(target, settings, floatingSettings, panel.view)?.let { frame ->
            neon = null
            return frame
        }
        val glow = NeonEdgeView(this)
        neon = glow
        panel.addOverlay(glow)
        return panel.view
    }

    /** 横屏保留原应用的输入框，避免 Android 全屏编辑层盖住聊天或游戏。 */
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        floating.computeInsets(outInsets, window.window?.decorView?.height)
    }

    override val editorPackage: String? get() = currentInputEditorInfo?.packageName

    override fun rebuild() {
        closePanel()
        setInputView(createPanel(switchingFloat = true))
        updateFullscreenMode()
    }

    override val floatingKeyboard: Boolean? get() = floating.enabledHere

    override fun toggleFloatingKeyboard(landscapeOnly: Boolean) = floating.toggle(landscapeOnly)

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        setInputView(onCreateInputView())
    }

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        rangeDelete.finish(null, false)
        super.onStartInput(attribute, restarting)
        panel?.bar?.dismissNotice()
        paste.hide()
        panel?.clearInlineSuggestions()
        composer.directInput = attribute.wantsDirectInput()
        composer.plainPunctuation = attribute.wantsPlainPunctuation()
        composer.privateInput = attribute.wantsPrivacy()
        enterLabel = attribute.enterLabel()
        panel?.keyboard?.enterLabel = enterLabel
        val cleared = restarting && editor == null && composer.editorCleared(selectionEnd, attribute.initialSelStart, attribute.initialSelEnd)
        composer.selectionChanged(-1, -1)
        selectionStart = attribute.initialSelStart
        selectionEnd = attribute.initialSelEnd
        if (!restarting || cleared || !composer.resume()) {
            composer.abandon()
            if (editor == null) languages.restore(composer, attribute)
        }
        if (attribute.wantsNumbers()) composer.showNumbers()
        panel?.allowSplit(composer.canSplit && editor?.lettersOnly != true)
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        AppLog.info(
            "start input view: ${info.packageName}, inputType 0x${Integer.toHexString(info.inputType)}, " +
                "imeOptions 0x${Integer.toHexString(info.imeOptions)}, restarting $restarting",
        )
        floating.rememberLandscapeApp(info.packageName)
        if (panel?.stale() == true || floating.target() != floating.packageName) {
            setInputView(onCreateInputView())
            updateFullscreenMode()
        }
        // 网络可能换了（「只在 Wi-Fi 下使用」）
        cloud.sync()
        // 上次读通讯录时系统给了空结果（「仅在使用中允许」时后台读不到），键盘弹出时再读
        contacts.retryIfEmpty()
        clipboardWatcher.capture()
        paste.refresh()
        // 进程可能刚被系统杀过又拉起，或开关刚改过；顺便补一轮
        ClipboardSync.apply(this)
        ClipboardSync.changed()
    }

    /** 系统问「该不该显示键盘」：接着实体键盘时缺省不显示，有时候弹不出来先看这一条。 */
    override fun onEvaluateInputViewShown(): Boolean {
        val shown = super.onEvaluateInputViewShown()
        if (!shown) {
            val config = resources.configuration
            AppLog.warn("input view not shown: keyboard ${config.keyboard}, hardKeyboardHidden ${config.hardKeyboardHidden}")
        }
        return shown
    }

    override fun onWindowShown() {
        super.onWindowShown()
        AppLog.info("window shown")
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        if (::voice.isInitialized) voice.cancel()
        AppLog.info("window hidden")
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        panel?.keyboard?.cancelSendHold()
        super.onFinishInputView(finishingInput)
        voice.cancel()
        panel?.bar?.dismissNotice()
        closeEditor()
        panel?.close()
        paste.hide()
        composer.abandon()
    }

    override fun onFinishInput() {
        paste.hide()
        panel?.clearInlineSuggestions()
        super.onFinishInput()
    }

    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? =
        if (android.os.Build.VERSION.SDK_INT >= 30) InlineSuggestionsHost.request(this, uiExtras) else null

    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        val target = panel ?: return false
        target.showInlineSuggestions(response)
        return true
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        selectionStart = minOf(newSelStart, newSelEnd)
        selectionEnd = maxOf(newSelStart, newSelEnd)
        panel?.bar?.expireDelete(cursorPosition)
        composer.selectionChanged(selectionStart, selectionEnd)
        panel?.refreshEdit()
        if (editor != null) return
        if (composer.editorCleared(maxOf(oldSelStart, oldSelEnd), selectionStart, selectionEnd)) return composer.abandon()
        if (newSelStart != newSelEnd || newSelStart == 0 || candidatesEnd != -1) composer.dismissEnglish()
        val moved = newSelStart != candidatesEnd || newSelEnd != candidatesEnd
        if (candidatesEnd != -1 && moved) composer.onCursorMovedAway()
        if (candidatesEnd == -1 && newSelStart == newSelEnd) composer.refreshCompletions(movedBack = newSelStart < oldSelStart)
    }

    // 编辑条开着时打的字进编辑条
    override val connection: InputConnection? get() = editor?.connection ?: currentInputConnection

    override var shift: ShiftState
        get() = panel?.keyboard?.shift ?: ShiftState.OFF
        set(value) {
            panel?.keyboard?.shift = value
        }

    override fun sendKey(keyCode: Int) = editor?.onKey(keyCode) ?: sendDownUpKeyEvents(keyCode)

    override val canHoldSend: Boolean
        get() = editor == null && !composer.directInput && currentInputEditorInfo?.let { SendHold.supports(it.imeOptions) } == true

    override fun performEditorAction(): Boolean = editor == null && sendDefaultEditorAction(true)

    override val allowPredictionUpdate get() = panel?.let { it.bar.press.allowPrediction(it.openPanel != null) } == true

    override fun showComposition(preedit: String, candidates: List<Candidate>) {
        shownPreedit = preedit
        panel?.keyboard?.setComposing(preedit.isNotEmpty())
        shownCandidates = candidates
        panel?.showComposition(preedit, candidates)
        if (panel?.openPanel == PanelKind.CANDIDATES) {
            // 组句结束（preedit 已空）即自动收起展开面板回到主键盘，即使上屏后联想仍带出了 candidates
            if (preedit.isEmpty() || candidates.isEmpty()) {
                closePanel()
            } else {
                panel?.showCandidates(preedit, candidates, composer.singleChars, composer.gridPinyin)
            }
        }
    }

    override fun onExpand() {
        openPanel(PanelKind.CANDIDATES)
        panel?.showCandidates(shownPreedit, shownCandidates, composer.singleChars, composer.gridPinyin)
    }

    override fun selectCandidate(index: Int) = composer.select(index)

    override fun chooseGridPinyin(item: String) = composer.chooseGridPinyin(item)

    override fun toggleSingleChars() = composer.toggleSingleChars()

    override fun canRepair() = composer.canRepair()
    override fun startRepair(sameKeys: Boolean) = composer.startRepair(sameKeys)
    override fun cancelRepair() = composer.cancelRepair()
    override fun pollRepair() = composer.pollRepair()
    override fun selectRepair(index: Int, picks: IntArray?) {
        if (!composer.selectRepair(index, picks)) toast(getString(R.string.grid_edit_unavailable))
    }

    override fun clearComposition() = composer.onKey(Key.Clear)

    override fun showKeyboard() {
        val panel = panel ?: return
        panel.allowSplit(composer.canSplit && editor?.lettersOnly != true)
        val keyboard = panel.keyboard
        val settings = panel.settings
        keyboard.setComposing(shownPreedit.isNotEmpty())
        keyboard.chinese = composer.chinese
        keyboard.languageLabel = composer.language.key
        keyboard.languageHint = composer.partner.key
        keyboard.languageChoices = Language.entries.map { it.title }
        keyboard.languageChoice = composer.language.ordinal
        keyboard.enterLabel = editor?.enterLabel ?: enterLabel
        val fullWidth = composer.options.fullWidthPunctuation
        // 滑行只给拼音全键盘与英文键盘（常用语编辑条的英文键盘也算）：双拼、五笔、日语的字母不是这样拼词的
        keyboard.swipeLayout = composer.page == Composer.Page.LETTERS && (
            editor?.lettersOnly == true || (!composer.nineKey && !composer.fourteenKey && !composer.zhuyin && !composer.shuangpin && !composer.wubi && !composer.japanese)
        )
        when {
            composer.page == Composer.Page.NUMBERS -> keyboard.setRows(KeyboardLayout.numbers(), side = true)
            // 常用语的输入码只收字母，九宫格、注音打不出来，换成英文全键盘
            editor?.lettersOnly == true -> keyboard.setRows(KeyboardLayout.qwerty(chinese = false))
            composer.nineKey -> keyboard.setRows(KeyboardLayout.nineKey(getString(R.string.extras_symbols), tallEnter = settings.theme == Settings.MIST_THEME), side = true)
            composer.fourteenKey -> keyboard.setRows(KeyboardLayout.fourteenKey(fullWidth))
            composer.zhuyin -> keyboard.setRows(KeyboardLayout.zhuyin(fullWidth))
            composer.shuangpin -> keyboard.setRows(
                KeyboardLayout.shuangpin(
                    Shuangpin.keycaps(composer.shuangpinScheme), composer.shuangpinScheme, fullWidth,
                    hints = settings.shuangpinHints,
                ),
            )
            else -> keyboard.setRows(KeyboardLayout.qwerty(composer.chinese, composer.japanese, fullWidth))
        }
        showSideItems(emptyList())
    }

    /** 左列：数字键盘上是符号，九宫格组句中是同码拼音，平时是标点。 */
    override fun showSideItems(pinyinChoices: List<String>) {
        panel?.keyboard?.setSideItems(
            when {
                composer.page == Composer.Page.NUMBERS -> KeyboardLayout.NUMBER_SIDE
                else -> pinyinChoices.ifEmpty {
                    KeyboardLayout.sidePunctuation(composer.options.fullWidthPunctuation,
                        panel?.settings?.quickMarks ?: KeyboardLayout.DEFAULT_MARKS)
                }
            },
        )
    }

    private fun onTyping() {
        panel?.bar?.expireDelete()
        paste.onTyping()
    }

    override fun onKey(key: Key, repeat: Boolean) = composer.onKey(key, repeat).also { onTyping() }
    override fun onKeyChoice(text: String) = composer.onKeyChoice(text).also { onTyping() }
    override fun onLanguageChoice(index: Int) = composer.chooseLanguage(Language.entries[index])

    override fun onLanguageChanged() {
        writeSettings { languages.remember(composer, currentInputEditorInfo) }
        showKeyboard()
    }

    override fun onCursorMove(steps: Int) {
        if (!composer.composing) SpaceCursor.move(editor, currentInputConnection, selectionStart, selectionEnd, steps)
    }
    override fun onSideItem(item: String) = composer.onSideItem(item)
    override fun onSelect(index: Int) = composer.select(index)
    override fun onMoveCaret(index: Int) = composer.moveCaret(index)
    override fun onSelectTranslation(index: Int, sense: Int) = composer.selectTranslation(index, sense)
    override fun onPriority(index: Int, value: Int) = composer.setPriority(index, value)
    override fun onBlock(index: Int) = composer.block(index)
    override fun onForget(index: Int) = composer.forget(index)
    override fun showNotice(text: String) = toast(candidateNotice(text))
    override fun openSymbolPanel() = openPanel(PanelKind.SYMBOLS)

    override fun onToolbar(tool: ToolbarTool): Unit = when (tool) {
        ToolbarTool.EMOJI -> openPanel(PanelKind.EMOJI)
        ToolbarTool.KEYBOARDS -> openPanel(PanelKind.KEYBOARDS)
        ToolbarTool.VOICE -> voice.startFromButton()
        ToolbarTool.SYMBOLS -> openPanel(PanelKind.SYMBOLS)
        ToolbarTool.CLIPBOARD -> clipboard()
        ToolbarTool.TRANSLATE -> toggleTranslate()
        ToolbarTool.RESIZE -> startResize()
        ToolbarTool.PHRASES -> openPanel(PanelKind.PHRASES)
        ToolbarTool.SWITCH_INPUT_METHOD -> switchInputMethod()
        ToolbarTool.SETTINGS -> openSettings()
        ToolbarTool.EDIT -> openPanel(PanelKind.EDIT)
        ToolbarTool.FLOATING -> toggleFloatingKeyboard()
        ToolbarTool.ONE_HAND -> panel?.toggleHand() ?: Unit
    }

    override fun openFunctions() = openPanel(PanelKind.FUNCTIONS)

    override fun openPanel(kind: PanelKind) {
        panel?.open(kind)
    }

    override fun closePanel() {
        // 返回键关的是语音面板：这一段不要了
        if (voice.active) {
            voice.cancel()
            return
        }
        val candidates = panel?.openPanel == PanelKind.CANDIDATES
        panel?.close()
        // 单字是展开面板里的筛选：收起就回到全部候选
        if (candidates && composer.singleChars) composer.toggleSingleChars()
    }

    override fun commitText(text: String) = composer.commitPanelText(text).also { onTyping() }

    override fun commitSymbol(text: String) = composer.commitPanelSymbol(text)

    override fun deleteBackward() = composer.onKey(Key.Backspace)

    override fun moveCursor(move: CursorMove, selecting: Boolean) {
        connection?.let { cursor.move(it, move, selecting, selectionStart, selectionEnd) }
    }

    override fun editText(id: Int) {
        connection?.performContextMenuAction(id)
    }

    override val hasSelection: Boolean get() = selectionStart != selectionEnd

    override fun startResize() {
        closePanel()
        panel?.bar?.startResize()
    }

    override fun switchInputMethod() {
        getSystemService(InputMethodManager::class.java).showInputMethodPicker()
    }

    override fun chooseLayout(layout: Settings.Layout) {
        closePanel()
        composer.chooseLanguage(Language.CHINESE)
        Settings.preferences(this).edit().putString(Settings.KEY_LAYOUT, layout.name).apply()
    }

    override fun chooseEnglish() {
        closePanel()
        composer.chooseLanguage(Language.ENGLISH)
    }

    override fun chooseJapanese() {
        closePanel()
        composer.chooseLanguage(Language.JAPANESE)
    }

    override val english: Boolean get() = !composer.chinese && !composer.japanese

    override val japanese: Boolean get() = composer.japanese

    /** 保留工具箱和已经下发的导航栏边距，避免换掉整个输入视图时跳动一帧。 */
    private fun applyToolbox(edit: SharedPreferences.Editor) {
        writeSettings { edit.apply() }
        val settings = Settings.load(this)
        panel?.updateToolbox(settings)
        composer.keepChinese = settings.keepChinese
        composer.traditional = settings.traditional
    }

    override fun setToggle(key: String, on: Boolean) =
        applyToolbox(Settings.preferences(this).edit().putBoolean(key, on))

    override fun setChoice(key: String, value: String) {
        val edit = Settings.preferences(this).edit().putString(key, value)
        if (key == Settings.KEY_ARRANGEMENT) applyToolbox(edit) else edit.apply()
    }

    /** 面板开着时系统返回键先关面板。 */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && event.repeatCount == 0 && panel?.openPanel != null) {
            closePanel()
            backConsumed = true
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && backConsumed) {
            backConsumed = false
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun openSettings(page: Class<out PageActivity>?) {
        startActivity(
            Intent(this, page ?: MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
    }

    override fun hideKeyboard() = requestHideSelf(0)

    private fun onBottomAction(action: BottomAction): Unit = when (action) {
        BottomAction.SWITCH_INPUT_METHOD -> switchInputMethod()
        BottomAction.VOICE -> voice.startFromButton()
        BottomAction.CLIPBOARD -> clipboard()
        BottomAction.HIDE_KEYBOARD -> hideKeyboard()
        BottomAction.NONE -> Unit
    }

    /** 工具栏、全面屏底栏的剪贴板：打开剪贴板面板。 */
    private fun clipboard() = openPanel(PanelKind.CLIPBOARD)

    override val clipboardLimit: Int get() = Settings.load(this).clipboardLimit

    override fun openPieces(text: String) {
        panel?.open(PanelKind.PIECES, text)
    }

    override fun textPieces(text: String): List<String> = engine.textPieces(text)

    override fun phrasesChanged() = engine.reloadPhrases(ClipboardStore.userDir(this))

    override fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    override fun voiceNeedsSetup() = needsSetup(getString(R.string.voice_needs_setup), VoiceSettingsActivity::class.java)

    /**
     * 要先配好才能用的功能（语音、快捷翻译）：在工具栏的位置放一句提示，点它打开 [page]；
     * 不只弹 toast：toast 一闪就过，也没有去设置的路。键盘没建起来时退回 toast。
     */
    override fun needsSetup(message: String, page: Class<*>) {
        val bar = panel?.bar ?: return toast(message)
        closePanel()
        bar.showNotice(message) {
            startActivity(Intent(this, page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    override fun composeText(text: String) {
        currentInputConnection?.setComposingText(text, 1)
    }

    override fun finishComposeText() {
        currentInputConnection?.finishComposingText()
    }

    override fun copyToClipboard(text: String) {
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("青简", text))
        toast("已复制")
    }

    /**
     * 剪贴板里点了图片：输入框收图片就用 `commitContent` 发过去（对方经 [ClipboardImageProvider] 临时授权读），
     * 不收的就放回系统剪贴板，让用户长按粘贴。
     */
    override fun commitImage(path: String) {
        val uri = ClipboardImageProvider.uriOf(path)
        val mime = ClipboardImageProvider.mimeOf(path)
        val accepts = currentInputEditorInfo?.contentMimeTypes.orEmpty().any { ClipDescription.compareMimeTypes(mime, it) }
        val connection = currentInputConnection
        if (accepts && connection != null) {
            val info = InputContentInfo(uri, ClipDescription("图片", arrayOf(mime)), null)
            if (connection.commitContent(info, InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)) return
        }
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newUri(contentResolver, "图片", uri))
        toast("这里不能直接发图片，已放进剪贴板，长按输入框粘贴")
    }

    override fun saveImage(path: String) {
        val main = Handler(Looper.getMainLooper())
        val app = applicationContext
        thread(name = "qingjian-save-image") {
            val outcome = ClipboardImageSaver.save(app, path)
            main.post {
                when (outcome) {
                    ClipboardImageSaver.Outcome.Saved -> toast("已保存到相册")
                    is ClipboardImageSaver.Outcome.Failed -> toast(outcome.message)
                }
            }
        }
    }

    override val wantsDirectInput: Boolean get() = currentInputEditorInfo?.wantsDirectInput() == true

    override fun showEditor(editor: View?) {
        panel?.showEditor(editor)
    }

    override fun editPhrase(phrase: PhraseItem?, group: String) = editors.editPhrase(phrase, group)

    override fun editClip(index: Int, text: String) = editors.editClip(index, text)

    override fun toggleTranslate() = editors.toggleTranslate()

    private fun closeEditor() {
        if (::editors.isInitialized) editors.close()
    }

    override fun onVoiceHold(): Boolean = voice.start(holding = true)

    override fun onVoiceDrag(x: Float, y: Float) = voice.drag(x, y)

    override fun onVoiceRelease(cancel: Boolean) = voice.release(cancel)

    override fun onSwipe(input: String) = composer.onSwipe(input).also { onTyping() }

    override val cursorPosition: Int get() = if (editor == null && !hasSelection) selectionEnd else -1

    private val languages = AppLanguage(this)
    private val rangeDelete = RangeDelete()
    override val canDragDelete get() = cursorPosition > 0 && shownPreedit.isEmpty() &&
        !composer.privateInput && !composer.directInput && shownCandidates.none { it.undo || it.contact }

    override fun previewDelete(steps: Int, start: Boolean) {
        if (start && canDragDelete) rangeDelete.begin(connection, cursorPosition)
        rangeDelete.preview(connection, steps)
    }

    override fun finishDelete(delete: Boolean) {
        val undo = rangeDelete.finish(connection, delete) ?: return
        composer.abandon()
        panel?.bar?.showDeleteUndo(undo.cursor) {
            if (!undo.restore(connection)) toast(getString(R.string.undo_drag_expired))
        }
    }

    override fun onReselect(): Boolean = composer.reselect()

    override fun onBackspaceDown() = composer.onBackspaceDown().also { panel?.bar?.expireDelete() }

    override fun onClearBefore() = composer.clearBefore()

    // 回车键写的字（发送、搜索…）照搬到面板右边的键上；多行框没有动作，写「完成」
    override fun openVoicePanel(actions: VoicePanel.Actions): VoicePanel? =
        panel?.openVoice((editor?.enterLabel ?: enterLabel) ?: getString(R.string.voice_done), actions)

    override fun closeVoicePanel() { panel?.close() }
    override val keyboardVisible get() = isInputViewShown && panel?.bar?.isShown == true
    override val allowVoiceCorrection get() = !composer.privateInput && !composer.directInput && editor == null
    override fun prepareVoice() {
        panel?.bar?.dismissNotice()
        composer.prepareVoice()
    }

    override fun commitVoice(text: String, original: String?) {
        val undo = composer.commitVoice(text, original) ?: return
        panel?.bar?.showVoiceUndo(undo.change) {
            if (!undo.restore(connection)) toast(getString(R.string.voice_undo_expired))
        }
    }

    override fun performVoiceAction() { if (editor == null && enterLabel != null) performEditorAction() }

    override fun onResizeDrag(deltaPx: Float, done: Boolean) {
        val keyboard = panel?.keyboard ?: return
        val from = resizeFrom ?: Settings.load(this).heightPercent.also { resizeFrom = it }
        val percent = (from + deltaPx / keyboard.baseHeight * 100).toInt()
            .coerceIn(Settings.HEIGHT_MIN, Settings.HEIGHT_MAX)
        keyboard.setHeightPercent(percent)
        if (done) {
            resizeFrom = null
            writeSettings { Settings.preferences(this).edit().putInt(Settings.KEY_HEIGHT, percent).commit() }
        }
    }
}
