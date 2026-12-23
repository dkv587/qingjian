package app.qingjian.inputmethod.service.input

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.inputmethod.InputConnection
import app.qingjian.inputmethod.candidates.grid.GridPinyin
import app.qingjian.inputmethod.core.Engine
import app.qingjian.inputmethod.core.InputOptions
import app.qingjian.inputmethod.core.frame.Candidate
import app.qingjian.inputmethod.core.frame.Frame
import app.qingjian.inputmethod.keyboard.ShiftState
import app.qingjian.inputmethod.keyboard.layout.Key
import app.qingjian.inputmethod.keyboard.layout.KeyboardLayout
import app.qingjian.inputmethod.settings.Settings
import kotlin.math.abs

/**
 * 输入逻辑：把键盘的键翻成 Engine 操作，把帧落到输入框（组句文本）上，再让 [Host] 重画。
 * 不碰视图，也不管服务的生命周期。
 */
class Composer(private val engine: Engine, private val host: Host) {
    private val handler = Handler(Looper.getMainLooper())

    interface Host {
        val connection: InputConnection?
        val cursorPosition: Int
        val allowPredictionUpdate: Boolean

        /** Shift 的状态；单次的出过一个大写字母后由这边熄掉。 */
        var shift: ShiftState

        fun sendKey(keyCode: Int)

        /** 执行输入框的缺省动作（搜索、发送、下一项）；没有缺省动作返回 false。 */
        fun performEditorAction(): Boolean

        fun showComposition(preedit: String, candidates: List<Candidate>)

        /** 键位表变了（中英、符号页、九宫格）。 */
        fun showKeyboard()

        fun showSideItems(pinyinChoices: List<String>)

        /** 打开分类符号面板。 */
        fun openSymbolPanel()

        /** 语言或中英键的另一边变了：记下来，中英键重画。 */
        fun onLanguageChanged()

        /** 一句话提示（删候选的结果）。 */
        fun showNotice(text: String)
    }

    /** 上一帧的 preedit，非空即在组句。 */
    private var preedit = ""

    private val editor = EditorComposition()
    private var lastWord: LastWord? = null

    fun selectionChanged(start: Int, end: Int) {
        if (nineKey && !privateInput && !composing && start != end) engine.verifyNineContext("")
        if (lastWord?.selection(start, end) != true) lastWord = null
    }

    fun reselect(): Boolean {
        val word = lastWord ?: return false
        lastWord = null
        val connection = host.connection ?: return false
        if (!nineKey || !stripOnlyPinyin || composing || privateInput || !engine.ready ||
            !word.matches(connection, host.cursorPosition)) return false
        val restored = engine.retryKeys(word.keys)
        if (restored.preedit.isEmpty() || restored.candidates.isEmpty() || !word.remove(connection)) {
            apply(engine.clear())
            return false
        }
        word.retry(engine::retryDeletedWord)
        editor.expectRetraction()
        apply(restored)
        return true
    }

    private val englishInput = EnglishInput()

    /** 中文拼音只在候选条显示，输入框里只放已经选好的词。 */
    private val stripOnlyPinyin: Boolean get() = chinese && !directInput && !zhuyin && !wubi && !expression

    private var pinyinChoices: List<String> = emptyList()

    /** 最后一个音节定音后，展开面板仍能就地改选。普通键盘的标点列不受影响。 */
    var gridPinyin = GridPinyin()
        private set

    /** 候选条上是补全（邮箱后缀），见 [refreshCompletions]。 */
    private var completing = false

    /** 退格由应用异步执行，等选区回调确认后再取剩余上文。 */
    private var awaitingDelete = false

    /** 删除键按下时在组句（见 [onBackspaceDown]）。 */
    private var backspaceComposing = false

    /** 删除键按下时光标前的文字，上划清空的撤销用；组句中为 null。 */
    private var beforeBackspace: String? = null

    /** 这个输入框不过引擎，见 [wantsDirectInput]。 */
    var directInput = false

    /** 网址框：标点不转全角、敲标点时原样落下字母，见 [wantsPlainPunctuation]。 */
    var plainPunctuation = false

    /** 私密输入（不学习、不记统计与生词、不发云端），见 [wantsPrivacy]；引擎没装好时先记着，装好了在 [onEngineReady] 里补。 */
    var privateInput = false
        set(value) {
            field = value
            engine.setPrivate(value)
        }

    /** 现在用的语言。 */
    var language = Language.CHINESE
        private set

    /** 中英键按一下切到的另一种语言；与 [language] 是一对。 */
    var partner = Language.ENGLISH
        private set

    /** 长按挑语言时另一边固定是中文（缺省开）；关了就是「当前语言 ↔ 挑的那种」，见 [chooseLanguage]。 */
    var keepChinese = true

    val chinese: Boolean get() = language == Language.CHINESE

    /** 日语罗马音：敲的字母进 Core 的罗马音缓冲区，不经拼音引擎。 */
    val japanese: Boolean get() = language == Language.JAPANESE

    private val english: Boolean get() = language == Language.ENGLISH

    /** 上次点 Shift 的时刻，两次点得够近就锁定。 */
    private var lastShiftTap = 0L

    /** 键盘停在哪一页：字母或数字键盘（123）。 */
    enum class Page { LETTERS, NUMBERS }

    var page = Page.LETTERS
        private set

    var layout = Settings.Layout.QWERTY
        set(value) {
            if (field == value) return
            field = value
            applyScheme()
        }

    /** 候选出繁体（功能面板的「繁体」）；引擎没装好时先记着，装好了在 [onEngineReady] 里补上。 */
    var traditional = false
        set(value) {
            if (field == value) return
            field = value
            if (engine.ready) apply(engine.setTraditional(value))
        }

    val canSplit: Boolean get() = chinese && page == Page.LETTERS && !directInput

    /** 九宫格只管中文；英文模式退回全键盘。 */
    val nineKey: Boolean get() = layout == Settings.Layout.NINE_KEY && chinese

    /** 十四键同样只管中文；引擎里与九宫格是同一个方案，只换并键的码。 */
    val fourteenKey: Boolean get() = layout == Settings.Layout.FOURTEEN_KEY && chinese

    /** 注音（大千）同样只管中文，英文退回全键盘。 */
    val zhuyin: Boolean get() = layout == Settings.Layout.ZHUYIN && chinese

    /** 双拼、五笔也只管中文；英文退回全键盘、英文模式。 */
    val shuangpin: Boolean get() = layout == Settings.Layout.SHUANGPIN && chinese

    val wubi: Boolean get() = layout == Settings.Layout.WUBI && chinese

    /** 双拼方案与 preedit 写法、五笔混输与空码清码（键盘设置里的，同 PC 的 `[general]`、`[code.wubi86]` 那几项）。 */
    var shuangpinScheme = Settings.DEFAULT_SHUANGPIN
    var shuangpinRawPreedit = false
    var wubiMixed = false
    var wubiClearOnEmpty = false

    /** 模糊音、中文标点全半角、打拼音时给不给英文词（键盘设置里的，交给 Core）；引擎没装好时先记着。 */
    var options = InputOptions()
        set(value) {
            if (field == value) return
            field = value
            if (engine.ready) apply(engine.setOptions(value))
        }

    /** 英文始终直接上屏，开关只管是否显示补全。 */
    var englishCandidates = true

    /** 只有中文和日语的字母需要组句。 */
    private val composesLetters: Boolean get() = !directInput && !english

    private val composing: Boolean get() = preedit.isNotEmpty()

    /** 组句处在算式（`v1+2`）或码点里，见 [Frame.expression]。 */
    private var expression = false

    /** 这段组句在单字模式，见 [Frame.singleChars]。 */
    var singleChars = false
        private set

    /** 上一帧的候选。 */
    private var candidates: List<Candidate> = emptyList()

    /**
     * 滑完一笔（[input] 是轨迹与键位的 JSON）：同点字母，组句时解出的字母进组句，
     * 字母直接上屏时上屏解出的整串（Shift 单次首字母大写，锁定全大写）。
     */
    fun onSwipe(input: String) {
        if (composing || (engine.ready && composesLetters && !host.shift.on)) {
            apply(engine.swipe(input))
            return
        }
        val letters = engine.decodeSwipe(input)
        if (letters.isEmpty()) return
        typeLetters(
            when (host.shift) {
                ShiftState.LOCKED -> letters.uppercase()
                ShiftState.ONCE -> letters.replaceFirstChar { it.uppercase() }
                ShiftState.OFF -> letters
            },
        )
        consumeShift()
    }

    fun onKey(key: Key, repeat: Boolean = false) {
        lastWord = lastWord?.takeIf {
            !repeat && !composing && !privateInput && nineKey && stripOnlyPinyin &&
                it.beforeKey(key, host.connection, host.cursorPosition, engine::retryDeletedWord)
        }
        awaitingDelete = false
        if (englishInput.active && key !is Key.Letter && key != Key.Shift && key != Key.Backspace) dismissEnglish()
        if ((key == Key.Backspace || key == Key.Clear) && !composing && completing &&
            engine.shouldDismissOffer(retype = key == Key.Clear)
        ) {
            apply(engine.clear())
            return
        }
        when (key) {
            is Key.Letter -> when {
                composing || (engine.ready && composesLetters && !host.shift.on) ->
                    apply(engine.push(key.char.code))

                else -> {
                    typeLetters(if (host.shift.on) key.label.uppercase() else key.label)
                    consumeShift()
                }
            }

            is Key.Pair -> if (engine.ready) apply(engine.push(key.code.code))

            // 分词键只在组句中有意义
            Key.Separator -> if (composing && engine.ready) apply(engine.push('\''.code))

            is Key.Zhuyin ->
                if (engine.ready && !directInput) apply(engine.push(key.code.code)) else commit(key.label)

            is Key.Digit -> when {
                key.symbolsWhenIdle && !composing -> host.openSymbolPanel()
                !engine.ready -> Unit
                key.digit != SEPARATOR_DIGIT -> apply(engine.push(key.digit.code))
                // 分词键只在组句中有意义
                composing -> apply(engine.push('\''.code))
            }

            is Key.Text -> {
                // 日语里的长音：罗马音的 `-`，进缓冲区转成「ー」
                if (japanese && engine.ready && !directInput && key.text in LONG_VOWEL) {
                    apply(engine.push('-'.code))
                    return
                }
                if (composing && expression) {
                    onExpressionText(key.text)
                    return
                }
                when {
                    !composing -> Unit
                    // 敲邮箱：@ 前的字母是用户名，原样落下，不顶首选
                    key.text == "@" && !zhuyin -> apply(engine.commitRaw())
                    plainPunctuation -> apply(engine.commitRaw())
                    else -> selectFirst()
                }
                // 中文标点键：Core 按设置转全角（引号成对、数字后的点保持半角）或原样
                val punct = key.punct
                commitSymbol(
                    when {
                        punct == null -> key.text
                        // 网址框里中文键盘的「。」「，」也落半角
                        plainPunctuation -> punct.toString()
                        chinese && !directInput -> engine.punctuate(punct)
                        else -> key.text
                    },
                    pairable = !plainPunctuation && !directInput,
                )
            }

            Key.Clear -> if (composing) apply(engine.clear())

            Key.Shift -> if (!composing) toggleShift()

            Key.Backspace -> if (composing || (repeat && backspaceComposing)) {
                // 组句还在，或者按住的那一笔是从组句里开始的：交给引擎判断（issue #932 ——
                // 组句删空后的自动重复要停在输入法里，手一下一下点的照删）。
                // 组句外起手的长按不走这里：引擎那边组句本来就是空的，交过去只回一帧空的，
                // 后面自动重复的那几下就白删了，按住只删得掉第一个字。
                apply(engine.backspace(repeat))
            } else {
                awaitingDelete = completing
                pairs.deleteBackward()
            }

            is Key.Space -> if (composing) apply(engine.space()) else commit(" ")

            is Key.Enter -> when {
                composing -> settle()
                !host.performEditorAction() -> host.sendKey(KeyEvent.KEYCODE_ENTER)
            }

            is Key.Symbols -> {
                if (composing) selectFirst()
                host.openSymbolPanel()
            }

            is Key.NumberPage, is Key.Letters -> {
                // 算式里换去数字键盘接着打，不顶首选
                if (composing && !expression) selectFirst()
                page = when (key) {
                    is Key.NumberPage -> Page.NUMBERS
                    else -> Page.LETTERS
                }
                host.showKeyboard()
            }

            is Key.Language -> {
                val from = language
                switchTo(partner)
                partner = from
                host.onLanguageChanged()
            }
        }
    }

    /** 上次用的语言与另一边（从设置里读回来）；引擎的模式在 [onEngineReady] 里补。 */
    fun restoreLanguages(language: Language, partner: Language) {
        this.language = language
        this.partner = when {
            partner != language -> partner
            language == Language.CHINESE -> Language.ENGLISH
            else -> Language.CHINESE
        }
    }

    /**
     * 长按中英键或键盘选择里挑了 [target]：切过去，并把中英键的另一边定下来。[keepChinese] 开着另一边总有中文
     * （挑中文时另一边是切走前那种）；关着另一边就是切走前的语言，英 ↔ 日 这种也行。
     */
    fun chooseLanguage(target: Language) {
        if (target == language) return
        val from = language
        partner = if (keepChinese && target != Language.CHINESE && from != Language.CHINESE) Language.CHINESE else from
        switchTo(target)
        host.onLanguageChanged()
    }

    /** 只在上一段组句已经丢弃后恢复，不当作手动切换写回。 */
    internal fun activateLanguages(target: Language, other: Language) {
        val old = language
        restoreLanguages(target, other)
        if (engine.ready && old != target) {
            if (old == Language.JAPANESE) apply(engine.setJapanese(false))
            applyLanguage()
        }
        host.showKeyboard()
    }

    /** 切到 [target]：离开日语先关罗马音缓冲区，进英文 / 中文换引擎的模式；组句中的输入由会话先落下。 */
    private fun switchTo(target: Language) {
        if (target == language) return
        if (composing && zhuyin) selectFirst()
        val wasJapanese = japanese
        language = target
        if (engine.ready) {
            if (wasJapanese) apply(engine.setJapanese(false))
            applyLanguage()
        }
        host.showKeyboard()
    }

    /** 引擎按 [language] 设好模式。 */
    private fun applyLanguage() {
        if (japanese) {
            apply(engine.setJapanese(true))
        } else {
            apply(engine.setEnglishMode(!chinese))
            applyScheme()
        }
    }

    /** 表情 / 剪贴板 / 常用语面板里点的一格：组句中先顶首选再上屏。 */
    fun commitPanelText(text: String) {
        if (composing) selectFirst()
        commit(text)
    }

    /** 符号面板里点的一格：组句中先顶首选，再按成对符号规则上屏。 */
    fun commitPanelSymbol(text: String) {
        if (composing) selectFirst()
        commitSymbol(text, pairable = !plainPunctuation && !directInput)
    }

    /** 开始说话前：组句落下（同回车），识别出的字接在后面。 */
    fun prepareVoice() {
        dismissEnglish()
        if (composing) settle()
    }

    /** 识别出的字上屏：过引擎（繁体输出、输入历史与统计）；不过引擎的输入框与引擎没装好时原样上屏。 */
    internal fun commitVoice(text: String, original: String?): VoiceUndo? {
        if (!engine.ready || directInput) {
            commit(original ?: text)
            return null
        }
        val frame = engine.commitVoice(if (privateInput) original ?: text else text)
        apply(frame)
        if (original == null || privateInput) return null
        val prior = engine.voiceOutput(original) ?: return null
        return VoiceUndo.capture(host.connection ?: return null, frame.commit, prior)
    }

    fun setPriority(index: Int, value: Int) = apply(engine.setPriority(index, value))

    fun select(index: Int) = choose { before ->
        if (before.isNullOrEmpty() || privateInput || directInput) engine.select(index)
        else engine.selectEnglish(index, before)
    }

    private fun choose(select: (String?) -> Frame) {
        if (!englishInput.active) return apply(select(null))
        val frame = host.connection?.let { englishInput.choose(it, select) }
        apply(frame ?: engine.clear())
    }

    /** 展开面板里点了「全部 / 单字」。 */
    fun toggleSingleChars() = apply(engine.toggleSingleChars(), gridPinyin.choices)

    fun canRepair() = nineKey && stripOnlyPinyin && composing && !privateInput && engine.canRepair()
    fun startRepair(sameKeys: Boolean) = canRepair() && engine.startRepair(sameKeys)
    fun cancelRepair() = engine.cancelRepair()
    fun pollRepair() = engine.pollRepair()
    fun selectRepair(index: Int, picks: IntArray?): Boolean {
        if (!canRepair() || host.connection == null) return false
        val result = engine.selectRepair(index, picks)
        if (result.commit.isEmpty()) return false
        apply(result)
        return true
    }

    fun chooseGridPinyin(item: String) {
        if (item !in gridPinyin.choices) return
        if (gridPinyin.pinned) {
            // 只在全部定音后才有这一条路径。先在引擎内撤回定音，不向输入框发退格。
            val restored = engine.backspace(false)
            if (item !in restored.pinyinChoices) return apply(restored)
        }
        apply(engine.pin(item), gridPinyin.choices)
    }

    /** 点了拼音行第 [index] 个字之后：光标挪进拼音里，接着敲的字、退格都在那里。 */
    fun moveCaret(index: Int) {
        if (composing) apply(engine.moveCaret(index))
    }

    fun selectTranslation(index: Int, sense: Int) = choose { engine.selectTranslation(index, sense) }

    /** 拼音列：组句中点的是拼音（定下这个音节），平时点的是标点。 */
    fun onSideItem(item: String) {
        if (item in pinyinChoices) chooseGridPinyin(item) else onKey(KeyboardLayout.sideKey(item))
    }

    /** 长按候选选了「删除」：用户词整删、词库词清学习记录，结果用一句话提示。 */
    fun block(index: Int) = apply(engine.blockCandidate(index))
    fun forget(index: Int) = apply(engine.forget(index))

    /**
     * 长按气泡里选的字符。全键盘选小写 = 照常敲这个字母；九宫格、十四键组句中选小写 = 这一位就是这个字母
     * （进缓冲区，和拼音列定音节一个道理）。其余（数字、大写、符号）先顶首选再上屏；
     * 角标里有全角写法的标点（`;` `?` 这些）同标点键一样交 Core 按设置转全角。
     */
    fun onKeyChoice(text: String) {
        val letter = text.singleOrNull()?.takeIf { it in 'a'..'z' }
        when {
            // 全键盘长按选小写 = 照常敲这个字母
            letter != null && !nineKey && !fourteenKey -> onKey(Key.Letter(letter))
            english && text.singleOrNull()?.let { it in 'A'..'Z' } == true -> typeLetters(text)
            composing && letter != null && engine.ready -> apply(engine.push(letter.code))
            else -> onKey(Key.Text(text, punct = text.singleOrNull()?.takeIf { it in FULL_WIDTH_HINTS }))
        }
    }

    /**
     * 算式里按的符号键：数字与运算符进缓冲区（× ÷ 换成 Core 认的 * /）；`=` 上屏「算式=结果」那条，没有就上屏首选；
     * 别的符号先顶首选再上屏。
     */
    private fun onExpressionText(text: String) {
        val c = text.singleOrNull()?.let(engine::expressionChar)
        when {
            c != null -> apply(engine.push(c.code))
            c == '=' -> {
                val index = candidates.indexOfFirst { '=' in it.text }
                if (index >= 0) select(index) else selectFirst()
            }

            else -> {
                selectFirst()
                commit(text)
            }
        }
    }

    /** 按住空格左右滑：不在组句时按方向键挪光标。 */
    fun moveCursor(steps: Int) {
        // 组句中不响应：落下拼音再挪会把没选的字母上屏；拼音里的光标靠点拼音行挪（[moveCaret]）
        if (steps == 0 || composing) return
        val code = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        repeat(abs(steps)) { host.sendKey(code) }
    }

    private fun typeLetters(text: String) {
        if (host.connection?.commitText(text, 1) != true) return
        if (english && englishCandidates && !directInput && engine.ready) refreshCompletions(false, typed = true)
    }

    fun dismissEnglish() {
        if (englishInput.active) apply(engine.clear())
    }

    /**
     * 光标停下（上屏、删字、挪光标之后）且不在组句：按光标前的文字问 Core 有没有补全（「用户名@」后的邮箱后缀），
     * 有就放在候选条上，选中走 [select]。只显示、不写输入框，所以不会再触发光标变化。
     */
    fun refreshCompletions(movedBack: Boolean, typed: Boolean = false) {
        val deleted = awaitingDelete && movedBack
        awaitingDelete = false
        if (composing || !engine.ready) return
        val before = host.connection?.getTextBeforeCursor(COMPLETION_CONTEXT, 0)?.toString().orEmpty()
        // 复用补全读取的光标前文，发送清空或移动光标后不再接着上一句选词。
        if (nineKey && !privateInput && !directInput && !typed) engine.verifyNineContext(before)
        if (englishInput.active && !typed && !deleted) {
            if (!englishInput.matches(before)) dismissEnglish()
            return
        }
        if (!typed && !completing && '@' !in before && before.lastOrNull()?.let(engine::mayEndCalculation) != true) return
        val suggest = typed || (deleted && englishInput.active)
        englishInput.reset()
        // 邮箱域名优先。普通英文只查询单词，无需先为整段上下文生成另一帧。
        val frame = if (!suggest) engine.complete(before, deleted) else {
            val email = if ('@' in before) engine.complete(before, deleted) else null
            email?.takeIf { it.candidates.isNotEmpty() }
                ?: engine.suggestEnglish(englishInput.update(before, COMPLETION_CONTEXT))
        }
        candidates = frame.candidates
        completing = candidates.isNotEmpty()
        host.showComposition("", candidates)
    }

    /**
     * 删除键按下那一刻（删字之前）：组句中记下「这一下是在删拼音」，否则记下光标前的文字，
     * 接着上划清空时撤销要连按下时删掉的那个字一起放回。
     */
    fun onBackspaceDown() {
        backspaceComposing = composing
        beforeBackspace = if (composing) null else host.connection?.getTextBeforeCursor(MAX_CLEAR, 0)?.toString()
        if (englishInput.active && !englishInput.matches(beforeBackspace.orEmpty())) dismissEnglish()
    }

    /**
     * 删除键上划：按下时在组句就只清拼音（删到没拼音了也不去动输入框里的字）；否则删掉光标前的文字（最多 [MAX_CLEAR] 个），
     * 候选条上放「撤销」，点了原样放回。按下时那一下已经删的字（按键事件可能还没到应用）也算在撤销里。
     */
    fun clearBefore() {
        if (backspaceComposing || composing) {
            backspaceComposing = false
            if (composing) apply(engine.clear())
            return
        }
        val connection = host.connection ?: return
        val remaining = connection.getTextBeforeCursor(MAX_CLEAR, 0)?.toString().orEmpty()
        val removed = beforeBackspace?.takeIf { it.startsWith(remaining) } ?: remaining
        beforeBackspace = null
        if (remaining.isNotEmpty()) connection.deleteSurroundingText(remaining.length, 0)
        if (removed.isNotEmpty()) apply(engine.cleared(removed))
    }

    /** 点到别处时保留输入框中已经选好的词，丢弃候选条上还没选的拼音。 */
    fun onCursorMovedAway() {
        if (!composing) return
        if (stripOnlyPinyin) {
            if (editor.active) host.connection?.finishComposingText()
            abandon()
        } else {
            settle()
        }
    }

    fun editorCleared(previousEnd: Int, start: Int, end: Int): Boolean =
        composing && editor.wasCleared(host.connection, previousEnd, start, end)

    /** 连接重启时保留组句；直接上屏的英文不恢复旧候选。 */
    fun resume(): Boolean {
        if (!composing) return completing && !englishInput.active
        editor.resume()
        return true
    }

    /** 悬浮切换只换视图，重画原来的候选与九键同码拼音，不重复写入输入框。 */
    fun redrawComposition() {
        host.showSideItems(pinyinChoices)
        host.showComposition(preedit, candidates)
    }

    /** 输入框换了或键盘收起：组句不带走。 */
    fun abandon() {
        beforeBackspace = null
        lastWord = null
        preedit = ""
        editor.reset()
        englishInput.reset()
        pinyinChoices = emptyList()
        gridPinyin = GridPinyin()
        expression = false
        candidates = emptyList()
        completing = false
        awaitingDelete = false
        engine.reset()
        host.shift = ShiftState.OFF
        host.showSideItems(pinyinChoices)
        host.showComposition("", emptyList())
        if (page != Page.LETTERS) {
            page = Page.LETTERS
            host.showKeyboard()
        }
    }

    /** 数字类输入框（电话、数字、日期时间）：直接换到数字键盘，「返回」仍可回字母。 */
    fun showNumbers() {
        if (page == Page.NUMBERS) return
        page = Page.NUMBERS
        host.showKeyboard()
    }

    fun configure(settings: Settings, hideGlosses: Boolean) {
        layout = settings.layout
        traditional = settings.traditional
        keepChinese = settings.keepChinese
        shuangpinScheme = settings.shuangpinScheme
        shuangpinRawPreedit = settings.shuangpinRawPreedit
        wubiMixed = settings.wubiMixed
        wubiClearOnEmpty = settings.wubiClearOnEmpty
        options = settings.inputOptions.let { options ->
            if (hideGlosses) options.copy(learningLanguage = InputOptions.LEARNING_OFF) else options
        }
        englishCandidates = settings.englishCandidates
        if (!englishCandidates) dismissEnglish()
    }

    /** 引擎刚装好：补上输入方案与繁体开关。 */
    fun onEngineReady() {
        engine.setPrivate(privateInput)
        applyScheme()
        if (!chinese) applyLanguage()
        if (traditional) apply(engine.setTraditional(true))
        apply(engine.setOptions(options))
    }

    /** 引擎的输入方案跟着键盘走；引擎装好、换布局、切中英时调。 */
    fun applyScheme() {
        if (!engine.ready) return
        apply(engine.setNineKey(nineKey || fourteenKey, fourteenKey))
        apply(engine.setZhuyin(zhuyin))
        apply(engine.setShuangpin(if (shuangpin) shuangpinScheme else "", shuangpinRawPreedit))
        apply(engine.setWubi(wubi, wubiMixed, wubiClearOnEmpty))
    }

    /**
     * 回车、挪光标时把组句落下：拼音原样落下敲的字母；注音缓冲区里是大千键位的 ASCII，落下没意义，上屏首选（与桌面端回车一致）。
     */
    private fun settle() = if (zhuyin) selectFirst() else apply(engine.commitRaw())

    /** 点 Shift：灭 → 单次；单次时紧接着再点 → 锁定，隔久了再点 → 灭；锁定时点 → 灭。 */
    private fun toggleShift() {
        val now = SystemClock.uptimeMillis()
        host.shift = when (host.shift) {
            ShiftState.OFF -> ShiftState.ONCE
            ShiftState.ONCE -> if (now - lastShiftTap < DOUBLE_TAP_MS) ShiftState.LOCKED else ShiftState.OFF
            ShiftState.LOCKED -> ShiftState.OFF
        }
        lastShiftTap = now
    }

    /** 出过一个字母：单次的 Shift 熄掉，锁定的留着。 */
    private fun consumeShift() {
        if (host.shift == ShiftState.ONCE) host.shift = ShiftState.OFF
    }

    /** 空格 / 标点顶首选；没有候选（切不动）就原样上屏。 */
    private fun selectFirst() {
        var frame = engine.select(0)
        if (frame.commit.isEmpty() && frame.preedit.isNotEmpty()) frame = engine.commitRaw()
        apply(frame)
    }

    private fun apply(frame: Frame, lastChoices: List<String> = emptyList()) {
        awaitingDelete = false
        englishInput.reset()
        val connection = host.connection ?: return
        // 一段组句开头：组合文字放进去之前读光标前后文，给云联想
        val surrounding = if (engine.predicting && preedit.isEmpty() && frame.preedit.isNotEmpty()) {
            (connection.getTextBeforeCursor(SURROUNDING_BEFORE, 0)?.toString().orEmpty()) to
                (connection.getTextAfterCursor(SURROUNDING_AFTER, 0)?.toString().orEmpty())
        } else {
            null
        }
        expression = frame.expression
        lastWord = if (nineKey && stripOnlyPinyin && !privateInput && frame.retryKeys.isNotEmpty()) {
            LastWord.capture(connection, host.cursorPosition, frame.commit, frame.retryKeys)
        } else null
        editor.apply(connection, frame, stripOnlyPinyin)
        preedit = frame.preedit
        pinyinChoices = frame.pinyinChoices
        gridPinyin = if (frame.fullyPinned && pinyinChoices.isEmpty()) {
            GridPinyin(lastChoices, pinned = true)
        } else GridPinyin(pinyinChoices)
        singleChars = frame.singleChars
        candidates = frame.candidates
        // 不在组句却带着候选：上屏通讯录名字后接着给的电话、邮箱，光标再动时要问 Core 还留不留
        completing = frame.preedit.isEmpty() && frame.candidates.isNotEmpty()
        host.showSideItems(pinyinChoices)
        host.showComposition(frame.preedit, frame.candidates)
        if (frame.notice.isNotEmpty()) host.showNotice(frame.notice)
        surrounding?.let { (before, after) -> engine.setSurrounding(before, after) }
        handler.removeCallbacks(pollPrediction)
        if (engine.predicting && composing) handler.postDelayed(pollPrediction, PREDICTION_POLL_MS)
    }

    /** 组句中隔一会儿取一次云联想结果；到了就插进候选重画，组句结束不再取。 */
    private val pollPrediction: Runnable = Runnable {
        // 取结果时 Rust 已经插入新候选。先判断能否刷新，避免画面与上屏下标错位。
        // 用户已开始选词时停止本轮轮询，下一次编辑拼音后由 apply 重新调度。
        if (!composing || !host.allowPredictionUpdate) return@Runnable
        val frame = engine.pollPrediction()
        if (frame != null && frame.preedit == preedit) {
            candidates = frame.candidates
            host.showComposition(frame.preedit, frame.candidates)
        }
        if (engine.predicting) handler.postDelayed(pollPrediction, PREDICTION_POLL_MS)
    }

    private fun commit(text: String) {
        host.connection?.commitText(text, 1)
    }

    private val pairs = PairEditor(engine, host)
    private fun commitSymbol(text: String, pairable: Boolean) = pairs.commitSymbol(text, pairable, english)

    private companion object {
        const val SEPARATOR_DIGIT = '1'

        /** 两次点 Shift 间隔在这以内算双击（锁定大写）。 */
        const val DOUBLE_TAP_MS = 350L

        /** 云联想给的光标前后文：Engine 会按观察窗口再裁（前 64、后 32）。 */
        const val SURROUNDING_BEFORE = 64
        const val SURROUNDING_AFTER = 32

        /** 组句中取云联想结果的间隔。 */
        const val PREDICTION_POLL_MS = 150L

        /** 补全看光标前多少个字：用户名加域名前缀够了。 */
        const val COMPLETION_CONTEXT = 80

        /** 上划清空最多删光标前几个字（UTF-16 单位）：再长的文档一次删不完，再划一次。 */
        const val MAX_CLEAR = 5000

        /** 日语里当长音敲的键。 */
        val LONG_VOWEL = setOf("-", "ー")

        /**
         * 字母键角标里转全角后还是同一个符号的标点：中文键盘上划、长按出它们时按「中文标点」设置转全角。
         * `_` `^` 这类转出来是另一个符号（——、……），照键面原样上屏。
         */
        private const val FULL_WIDTH_HINTS = "!?:;()~,."
    }
}
