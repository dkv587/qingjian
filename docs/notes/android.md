# Android 实现要点

`apps/android` 的功能怎么接到 Core、各处的取舍。目录与构建见 [apps/android/README.md](../../apps/android/README.md)，用户怎么用见 [user/platforms/android.md](../user/platforms/android.md)。

## 键盘

- 展开候选的「整句」和「智能纠错」由 CandidateGrid 按需启动，切换时先取消上次查询。整句按原键串查找，按输出字形排除常规候选和重复项后最多显示三条。Session 向后台传数字串、启用的随包词库路径和屏蔽词，整句查询还传中文首选和繁简设置，工作线程独立打开词库和轻量模型，只读、不接云端。主线程轮询最多约 5 秒。按输出字形去重、过滤屏蔽词后保留原文下标，RepairPage 每页三条。「换一批」和「上一批」在本地切换同一份结果，落指后结果才返回时不响应点选。编辑、切换输入框或离开时丢弃任务，选择时核对原串和结果下标，按本地整句上屏并保留重选能力。
- 九键完整选词时 Session 随帧返回原键串。LastWord 仅在内存保留最近一次，长按重输须核对输入连接、选区和原文，确认可恢复候选后才撤回原文。EditorComposition 排除此次主动撤回产生的空框回调。
- DeleteDrag 区分左滑选字和上滑清空，RangeDelete 按 ICU 字形簇预览原生选区，最多 64 个，抬手核对范围和内容。DeleteUndo 在确认删除后保留原文 5 秒，恢复前校验输入连接、折叠光标及前后各 24 个 UTF-16 单元，失效不插入。九键空闲侧栏从 Settings.quickMarks 读自定义顺序。
- 整句页的首选换字预览随备选一起返回，按 Unicode 码点索引。长句横滑，点击一个位置展示至多五个同码替换字。切换位置保留预览，再点已选项还原该字，取消清空所有改动。JNI 回传每个位置的下标，-1 表示保持原字，普通备选和纠错传空引用。Session 核对键串和首选，Core 合并选中文字和音节，校验最终字形与屏蔽词后提交。已学首选不在模型路径中时，可用完整回拼的首选原文和音节生成替换项。
- AppLanguage 按普通输入框的包名保存中英文选择，默认关闭。开启时不改全局语言对，关闭时一并清除映射。应用映射不随偏好备份。
- [九键离线整句实验](android-nine-lab.md)覆盖随包主词库、通用词库、成语和轻量模型，比较首选、同码整句、四类误触纠错和上屏联想。手动纠错与实验共用 Core 搜索，普通候选仍走原查询。
- 运行 `cargo run -p qingjian-android --example nine_sentences` 可比较九键首选。仅主词库、无用户历史的 20 句合成样本，关模型命中 18 句，接现有轻量语言模型命中 17 句，再接同模型的短语评分也为 17 句。「回头联系」在后两种配置下为「回头建议」。样本不含扩展词库和真实用户分布，不能据此推断总体准确率或更换随包模型。

- 布局：拼音 26 键 / 九宫格 / 双拼 / 五笔 86 / 注音大千，加上英文 26 键与日语罗马音，在键盘选择面板里切。英文只切到英文（全键盘），中文布局不变。
- 全键盘：字母键角标（首排数字、二三排符号，中文 H J 是中文引号），长按弹 大写 / 角标符号 / 小写；中文底排 符 / 123，英文底排 !?# / 123（中英文共用分类符号面板）。
  按住空格左右滑挪光标（`space_cursor`，缺省开；横向挪过 14dp 且比竖向多才算，起手在空格上，与字母键起手的滑行、上滑分得开；组句中不响应：先 `commitRaw` 再挪会把没选的字母上屏；拼音里的光标靠点拼音行挪，见下条）、按住不动进语音（见下文「语音输入」）；回车键按输入框的动作写 发送 / 搜索 / 前往 / 下一项 / 完成（`EnterLabel`），多行框画回车图标。
  `SpaceCursor` 在应用输入框中只用 `setSelection` 移动光标。Android 12 起优先通过 `getSurroundingText` 读取两侧各至多 128 个 UTF-16 码元，并用窗口偏移换算绝对位置。旧系统或缺少偏移时，结合最近的选区回调读取移动方向上的文字。第一步先收起已有选区，剩余步数按字符边界计算。到达边界或无法定位时停止，避免方向键把焦点移给其他控件。浮动编辑条仍在内部处理左右键。
- 点拼音行挪光标（#881）：渲染器给出拼音行各字之间的位置（`StripMeta.preedit_edges`），候选条点在拼音行里按最近的缝走 `Native.moveCaret`，
  Core `Engine::move_cursor_to_marked` 换回缓冲区光标（全拼按字母、双拼展开全拼时按最近的音节边界、显示敲的键时按键；纠错 / 辅码 / 注音 / 九宫格对不上，不挪）；`Frame.preedit_cursor` 让候选条把光标画在中间。光标在开头时 `Session::backspace` 先挪到末尾再删（没有方向键挪回去，不然退格就卡住了）。
- 九宫格拼音行的下划线：`Frame.preedit_pinned` 是拼音行里定下的音节（字符起止，前面留着的词 + `Engine::nine_key_pinned`），`strip::preedit` 把它切成 `PreeditStyle::Pinned` 一段。
- 删除键上划清空（`flick_clear`，缺省开）：按下时 `onBackspaceDown` 记下光标前的文字（最多 `MAX_CLEAR` = 5000），先退格一次。开始连删（400 ms）或提前上划 10 dp 时显示「上滑清空」。上划超过 18 dp 且滑进提示框时停止连删、变红，快划越过上沿仍有效。滑回键面或横向离开取消清空，松手时再核对位置。
  `InputPanel` 的主布局在子视图画完后调用 `KeyboardView.drawClearHint`，让九键顶排的提示框落在布局范围内。`KeyPainter` 在按下时定位提示框，绘制和命中共用边界。
  按下时在组句只清拼音。否则 `Composer.clearBefore` 删光标前的文字，`Native.cleared` 在补全里放带 `FrameCandidate.undo` 标志的操作，工具栏据此显示「撤销清空」。点击走原有的候选选择路径，恢复按下时的文字，包括连删的部分。普通同名候选仍按候选词显示。
- 上滑（`flick_symbols`，缺省开，#882）：只看方向不看列。手指离开按下那一点 10dp 起就得一直在往上的扇形里（横向不超过往上的 1.2 倍，约偏离竖直 50°，含历史点），
  往上过 18dp 抬手出 `Key.flick`（长按不滑直接抬手那一项：字母键是角标，九宫格是数字），出的总是按下的键；中途偏出扇形（横走、往下、拐弯）这一笔就作废，交给滑行或点按。
  两者同时成立时上滑优先（一路往斜上走的滑行词很少）。手指一进扇形就撤掉等着的长按：慢慢往斜上划时长按先到点弹气泡、手指再一歪就选上了气泡左边的大写，这是 #882 说的「误触大写」。
- 长按出大写（`long_press_upper`，缺省关）：字母键长按不滑直接抬手出气泡第 0 项（大写）而不是角标；上滑仍是角标，两条手势各管各的，不随状态换含义。
- Shift 是三态 `ShiftState`：点一下单次，350 ms 内再点锁定（单次键亮着，锁定再加右上角一个品牌色小点；微软双拼的 `;` 同样显示），锁定时再点解锁；单次的出过一个字母就熄。拼音、日语组句中 Shift 不响应（大写字母在 Core 另有含义），输入英文时可以随时切换。
- 英文点按和滑行都通过 `Composer.typeLetters` 直接上屏。开启英文候选时，`EnglishInput` 从光标前的上下文取出当前单词，`Session::suggest_english` 生成无组句的候选帧。第一项保留原拼写，点选词或译词时再次核对单词和选区，前缀一致的补全只追加后缀。退格由应用执行，收到光标后退回调后更新候选。应用清空、选区变化或重启连接时丢弃失效的候选。
- 单手模式由 `keyboard/hand/HandFrame` 给工具栏、候选和按键分配实际宽度。`hand_mode` 存标准、左手或右手，`hand_width` 存 70% 到 88% 的宽度，默认 78%。键盘至少 252 dp，侧栏至少 44 dp，两边放不下时用全宽。设置变化只更新原有视图，保留组句和导航栏边距。
  侧栏可恢复全尺寸、调节宽度和换手。候选展开、符号和表情随键盘靠边，其他面板临时用全宽。游戏浮窗和底部快捷键沿用各自的布局。工具箱第三页的「符号靠左」单独控制下述键位排法。
- `Settings.Arrangement` 控制符号侧栏位置，默认 `LEFT_THUMB`，也可选择 `RIGHT_THUMB`。旧配置 `STANDARD` 回落到左侧。
- 「系统灰蓝」的九键由 `KeyboardMetrics` 为双行确认键分配一个连续触摸区域，空格右上角按上滑内容绘制 0。空闲时 1 键打开符号面板，组句时用于分词。
- 「123」进数字键盘：左列可拖的符号，中间 3×3 数字，右列 删除 / . / @。输入框是电话、数字、日期时间类（`EditorInfo.wantsNumbers`）时 `onStartInput` 直接换到这一页；`abandon` 每次换输入框都回字母页，离开时不用另记原来的键盘。
- 九宫格是 Core 的 `nine_key` 方案（[design/nine-key.md](../design/nine-key.md)）：左列是同码的拼音，点一下定下音节，不在组句时放标点。
  拼音九键的底排两端与侧列等宽，两个切换键等宽，空格占剩余宽度。九键和普通全键盘由 `LetterKeyPainter` 绘制。九键按 WXYZ 的宽度统一限制字母大小，数字放右上角。全键盘把角标按字形居中排在字母上方。两种布局只收进绘制边界，命中范围仍用 `KeyboardMetrics` 的原始键位。数字页共用侧列的触摸逻辑，保留自己的键面。
  数字键长按弹 `abc2ABC`（`1` 键是 `1@-_/`），组句中选小写字母就把这一位定成这个字母。九宫格的查询不走模糊音。
- 注音大千按电脑大千键位排四排，键面画注音、进引擎的是大千的 ASCII 键（Core 的 `zhuyin::map_key`）。空格走 `Session::space`：缺声调时是一声，否则上屏首选。
- 双拼九套方案与「输入时显示按键」（`shuangpin_raw_preedit`）同 PC；键上印的声韵母从 Core 的方案表取（`Native.shuangpinKeycaps`），用 `;` 当韵母的方案二排末尾多一个 `;` 键；声韵母小字可关（`shuangpin_hints`）。
  微软双拼照手机键盘的习惯（搜狗等）把 `;` 放在 Shift 位（`Key.Letter.flickShift`）：点按永远是 `;`、上滑是 Shift，不按组句状态换含义；二排回到九个键。
- 五笔走 Core 的形码管线，码表是随包的 `wubi86.qj`（词库仓库发的，dicts-fetch 取到 `data/generated/schemes/`，打包时放进数据目录顶层，第一次切到五笔时读）；「五笔拼音混输」开着时拼音也能打。
- 日语罗马音（测试版）走 Core 的 `RomajiComposer`，不经拼音引擎；候选是小词表汉字、平假名、片假名、原样罗马音，回车上屏平假名。
- 中英键按一下在一对语言间切（缺省 中 ↔ 英），长按竖排弹出全部语言。「换语言时保留中文」开着时另一边总是中文；当前语言与另一边存在设置里。
- 全面屏适配开着时，系统导航栏上方左右各放一个键（切换输入法 / 语音 / 剪贴板 / 收起键盘 / 不放），两边不能放相同的功能。`BottomActionsView` 的触摸范围只包含快捷键栏。
- `InputPanel` 在根布局底部预留导航栏高度。Android 11 起还随输入法窗口的边距更新，取系统栏、可点按区域和强制手势区域的最大底边，避免手势导航的收起和切换键覆盖快捷键。每次弹键盘（`onStartInputView`）复查导航栏高度，手势与三键导航切换后高度变了就重建。游戏浮窗自行处理边距。
  输入视图挂载后请求重新分发边距，底边发生变化时再排一次布局，避免首轮测量只算入普通导航栏。切换中文布局时只更新引擎方案与键位，复用已经量好的输入视图。键盘选择面板打开时重读当前布局，首页只更新状态卡和「输入」行的文字，保留试打框的焦点。
- 重建输入视图时，`InputPanel.styleNavigationBar` 按 `Palette.dark` 设置系统导航键明暗，兼顾锁定深浅色的主题。Android 11 起用 `WindowInsetsController`，更早版本只改导航栏对应的标志位。Android 15 之前还将独立导航栏底色设为键盘底色。
- 日志：Rust 的 tracing 同时写 logcat 与 `files/logs/ime.<日期>.log`（按天、留 7 天，不经后台线程，没接住的异常记完再退）；Kotlin 经 `AppLog` → `Native.log` 写同一份。`QingjianApp` 一起来就装上，并补记 `getHistoricalProcessExitReasons` 里上回之后的退出原因（Android 11 起）。文件缺省 info，开了详细日志才记 debug（带打的字）；开关存在单独的 `diagnostics` prefs，放设置那份会触发键盘重建。「数据 → 日志 → 打包日志」见 `LogPack`：日志 + 设置清单（抹掉像密钥的项）+ 机型、省电、输入法、随包数据清单。
- 密码、网址、邮箱与非文本输入框不过引擎。`inputType` 整个是 0 才算非文本；类别是 0 却带文本标志的（抖音直播间报 `0x20000`）照常组句。

## 候选条

- 退格与九键「重输」先经 `Session::should_dismiss_offer` 区分推荐。通讯录详情和清空撤销两键均只收起，普通联想仅重输收起。普通退格沿用应用的删除行为，`Composer` 只在本次按键后收到光标回退通知时传入删除标志。`Session::complete_at_cursor` 仅在原有联想仍有效时根据实际剩余文字重新联想，普通挪动光标不会触发。空格和回车不选联想词。
- `FrameCandidate.follow_up` 标出上屏后生成的联想，连续选词与退格刷新走同一条路径。`InputPanel` 统一给候选条和横屏分栏传默认高亮下标。首项是联想且 `highlight_first_follow_up` 关闭时传 -1，开启时传 0。长按气泡和触摸反馈仍由当前手势决定。

- 学习语言为「不显示」且候选没有译文时，`StripPainter` 从当前主题派生底板同色的候选条，按深浅色缓存，换主题或字号时重建。上屏联想（`follow_up_at` 有值）保留空提示行，与拼音行使用相同的字号和内边距，不生成拼音光标或触点。邮箱、算式等独立补全仍居中。拼音、候选、点击区域一起布局，`StripMeta.on_board` 让壳省去横竖分隔线，右端按钮对齐首个候选格。开启学习但当前词没有译文时仍用原主题。

- `Renderer::render_strip` 负责排版并绘制拼音、图标、译文、背景与高亮。候选和联想正文保留布局盒，按 `StripMeta.words` 传出的坐标、字号、主题颜色与 UTF-16 差异范围，由 `CandidateStrip` 用系统默认字体绘制。展开面板 `CandidateGrid` 用系统常规字重直接绘制「全部」和「单字」的候选正文。普通候选条和横屏分栏 `LandscapeGrid` 共用 `withCandidateStyle`，保留系统字体的原始字高，给中文、英文补全、数字、假名和其他文字候选按字号的 1.6% 加描边。描边不改变测量结果和点击区域，拼音、译文及纯表情保持原样。彩色 emoji 预留全角宽度，只画一次。
  真机结果见 [design/rendering.md](../design/rendering.md)「Android 候选条」。
- 长按候选在条下方弹出 CandidateMenu，避免旧版 Android 裁切输入法窗口外的内容。译文和操作分行，没译文时不预选任何操作。置顶和降权经 Session 写入独立排序表，删除仍走 Session::forget。
- `StripAction` 统一决定候选条右端的图标和点击操作。没有组句且首项是上屏联想或通讯录详情时，右端 × 复用「重输」收起本轮提示，保留上屏文字。撤销和横屏侧栏联想不占右端按钮。其余候选右端 ⌄ 打开 `CandidateGrid`，所有主题用各自的底板、键面和功能键色。顶部居中切换全部 / 单字，九键满足查询条件时追加整句 / 智能纠错，右上角收起。展开面板禁用双击识别，让相邻标签的快速点击分别生效。网格按字号和译文调整行列，`CandidateRows` 按实测宽度跨格并保留原下标，首屏和末行避开固定退格键。长按退格清空组句。
- 拼音侧栏与网格独立滚动。`Composer.gridPinyin` 在末音定下时保留这一组可改选的读音，改选时在引擎内先撤销定音。笔画筛选只在展开面板有效，首次点笔画时批量查首字笔顺，换候选帧时重新对应。退格优先撤销笔画。
- 中文全拼、九宫格、14 键和双拼由候选条显示完整的 `Frame.preedit`。输入框只显示 `preedit_pinned` 起点之前已选的词，起点按 Unicode 码点计，定音不会写入输入框。算式、码点和日语、注音、五笔保留原有的组合文字。
  `EditorComposition` 只记录实际发给应用的版本。输入框重启后按这些版本恢复组合文字，未选的拼音不会参与匹配或删除原文。
  应用清空消息时，`onUpdateSelection` 或重启连接的 `onStartInput` 检查选区是否从非零位置回到起点。`EditorComposition.wasCleared` 确认光标两侧均无文字后调用 `Composer.abandon`，不向应用提交剩余拼音。空框起拼、移至行首、读不到内容和主动撤回暂留词时保留组句。
- 分次选词留在组句里（Core 的 `hold_selections`，键盘设置开关，缺省开）：选词没吃完拼音时 `commit` 回空串，留着的词经 `Query::marked_text` 显示在拼音前面，退格由 Core 撤回、回车 `take_raw` 带上留着的词。
  空格在有候选时只选首选（留着就接着选），没有候选才原样上屏；标点、符号这类「顶首选」要结束组句，壳选首选后若还在组句就 `commitRaw`，留着的词连同剩下的拼音一起落下。
- 不在组句时光标前是「用户名@」，候选条列常见邮箱后缀（Core 的 `email_completions`，经 `Session::complete`）；中文组句中按 @，敲的字母原样落下当用户名。
- 光标前末尾是一道算式（数字键盘上直接上屏的 `3+4`、`3×4=`）时，同一条路给结果（Core 的 `calculation_completions`）：帧的 `replace` 是上屏前要删掉的字符数（换成结果那条），壳 `deleteSurroundingText` 后再上屏。壳只在光标前最后一个字是数字、`)` 或 `=` 时才问。

## 快捷输入

- `rq` / `sj` / `xq`、`v1+2`、`u4e00` 都是 Core 的快捷候选。手机上数字与运算符不在字母键盘上：帧带 `expression`（`Engine::expression_mode` 或 `unicode_entry`），为真时「123」「符号页」不顶首选，数字键盘上的数字与 `+ - * / ( ) . ^` 进缓冲区（× ÷ 换成 * /），`=` 上屏「算式=结果」那条。
- 九宫格是数字串，`77` 不认 `rq`；拼音列或长按把字母都定下来（缓冲区成了 `r'q`）才出。全拼出了「日期 / 时间 / 星期」时 Core 把同一组写法插在这个词后面、它的 emoji 之前（九宫格 `7474` 的「日期」常排第四，所以看前五个词）。

## 输入设置

键盘设置「输入」一节与 PC 的同名项对应，整份 `InputOptions` 经 `Session::set_options` 交给 Core，名字同 PC 配置：

- 模糊音：`[fuzzy]` 九条。
- 拼写纠错：`spelling_correction`（同 PC 的 `[general]`），`Engine::set_spelling_correction`。
- 零声母简写：`zero_initial_abbreviation`（同 PC 的 `[general]`，缺省关），`Engine::set_zero_initial_abbreviation`。
- 候选差异字高亮：`candidate_diff_highlight`（同 PC 的 `[general]`，缺省开），外观页控制，`Session::frame` 按它决定是否调用 `differs_from_lead`。
- 中文用全角标点：中文键盘的逗号句号与拼音列 ，。？！： 键带着对应的半角字符，上屏前经 `Engine::punctuate` 转换（引号成对、数字后的点保持半角）；关了出半角并 `note_passthrough`。
  符号页里的标点是明确挑的字符，不转换。
- 打拼音时也给英文词 / 中文排在英文词前面：`english_in_chinese` / `chinese_first`。
- 英文键盘给候选：只控制是否查询英文补全，直接上屏和输入框回车动作不受影响。
- 学习输入习惯：`learning`，即 `Engine::set_learning`；私密输入另走 `Session::set_private`，由输入框的 `IME_FLAG_NO_PERSONALIZED_LEARNING` 决定（浏览器无痕标签页会带），对应 PC 上应用声明的私密输入框。Core 的私密输入不学习、不记生词与例句、不发云端，输入统计照记（同 PC）。
- 繁体字形：`traditional_variant`（`taiwan` / `hongkong` / `standard`）。工具箱第二页的「繁体输入」仍是开关，开着时按这里的字形出（`Session::set_traditional` 用会话记着的字形）。
- 附加词库：`domains` / `disabled_dictionaries`，同 PC 的 `[dictionaries]`。会话每次交设置时按开关列出该挂的文件（路径、修改时间、大小），与上次一样就不动，变了重新 `set_extra_dictionaries`。
- 学习语言：`learning_language`（`off` 不显示译文）。装配时不装学习语言的释义表，壳交设置时 `Session::set_options` 按语言装（随包表叠个人释义表），语言变了才换，换前先 `flush_learning`。
  几门语言的释义表全部随包（`glossary-*.qj` 共约 65 MB），离线即换；等级表 `levels-en.tsv` / `levels-ja.tsv` 也随包。

PC 上只对实体键盘有意义的项（Shift + 字母、切换键、翻页键、高亮移动键、状态条、标点先上屏候选的开关）不搬到手机。

## 面板

`KeyboardMetrics` 将原先首行上方的 4 dp 余量留在末行下方，键盘总高度不变。`Toolbar` 将按钮中心下移 1.5 dp，计入首排键面上方的空隙。

空闲工具栏的圆形按钮由 `Toolbar` 绘制，两端固定按钮的中心各距边缘 31 dp。中间由 `ToolbarLayout` 统一计算按钮中心、点击位置和横滑范围，两端固定钮中心距减去横屏布局和悬浮按钮的宽度后，按至少 38 dp 的间距计算容量。放入 n 个工具需要 n + 1 段间距，只有放不下时才横滑。圆钮直径 32 dp，中心间距最多 42 dp。标准模式和右手模式紧靠收起键，左手模式紧靠「青」，相邻固定钮与工具的中心距也取一个格宽。换手时即使宽度不变，也按手位重算绘制和点击范围。工具格优先响应点击，剩余区域沿用两端各 62 dp 的入口，中间留白不触发工具。松手时把拖动位置或惯性终点对齐到最近一格。内联建议和撤销提示沿用中间区域。

工具箱（`FunctionPanel`）的标题、返回、设置和页码固定，只有卡片随横滑移动。`ToolboxLayout` 统一卡片和触点位置，按拖动距离和松手速度判断翻页方向，首尾循环。快捷开关和繁体开关经 `writeSettings` 写入，`InputPanel.updateToolbox` 就地更新按键手势与卡片状态，服务同步组字设置，保留当前页和窗口导航栏边距。全面屏适配引起的底部快捷键栏显隐在关闭工具箱时应用。

工具箱的四列卡片与「切换键盘」「定制工具栏」的五列宫格共用 `PanelView.GridLabels`。建面板时量出最宽的名称，按每格宽度减去 6 dp 间距统一缩小字号，宽度足够时用原字号。图标和点击范围不随字号改变。

面板盖住候选条与键盘那一整块，高度跟键盘走：工具箱（常用工具、键盘调整、快捷开关三页，繁体字形按键盘设置里选的）、定制工具栏（`ToolbarTool` 名字逗号分隔存 `toolbar`，没存过是缺省那八个，空串是全移除；面板里改的先留在面板上，点 ✓ 才写设置，免得每点一下都重建键盘）、键盘选择、分类符号、表情（Emoji / 颜文字，能接肤色的排出五档滑选）。
符号与表情从 Core 面板目录（`Native.panelCatalog`）取，手机壳按 `store/catalog/symbols.tsv` 补充四个置顶分类，保留原有分类中的符号。「常用」按用过的排（Core 的 `common_items` + `PanelUsage`），每次打开取一次。
符号网格一行四格，网格左右滑换分类，竖滑翻页。侧栏从上往下是锁定、四个可见的分类、返回。长按返回退格。表情面板保留原有的横排分类和删除键。

## 词库

- 领域词库是 `data/generated/dicts/` 的 11 本 `.qj`（约 7.5 MB），`stageData` 放进 `assets/data/dicts/`，`BundledData` 递归解到 `files/data/dicts/`；缺省只开成语，同 PC。
- 导入走 SAF（`ACTION_OPEN_DOCUMENT`，`*/*` 多选：TSV 与 Rime 文件的 MIME 各家文件管理器给得不一样）。壳按原文件名拷到缓存目录，Rust 的 `store::dictionaries` 交 `qingjian_dictionary::import` 转成 `.qj` 放进 `files/user/dicts/`，再删掉拷贝。导入与删除后改设置里的 `dictionaries_stamp`，开着的键盘重建、重交选项、会话按文件重挂。
- 「删除」直接删文件：PC 的「移除」是挪进 `removed/`，手机上用户碰不到这个目录，挪过去等于留垃圾。
- 有的厂商文件选择器按自己的文件索引列文件，`adb push` 进去的要先发 `MEDIA_SCANNER_SCAN_FILE` 广播才搜得到。
- 通讯录（#876，设计见 `docs/design/contacts.md`）：`contacts/ContactsSync` 在设置开着、有 `READ_CONTACTS` 时后台读 `Contacts` 与 `Data`（电话、邮箱）两张表，回主线程交 `Native.setContacts`；55 个联系人读加建词库约 20 ms。
  MIUI 上只给「仅在使用中允许」时，输入法服务在后台启动那次读到空结果（权限仍显示允许），所以读到零个不算读过，`onStartInputView` 里再读（`retryIfEmpty`）。
  shell 的 `content delete` 在 MIUI 上删不掉联系人（不报错、不生效），真机测试加的联系人要在通讯录 App 里删。

## 剪贴板与常用语

- 系统剪贴板复制了文字或图片由 `ClipboardWatcher` 记进历史：默认输入法读剪贴板不要权限；标了敏感的不记；可关、可设最多 100 / 500 / 1000 / 5000 条。
  监听在输入法没起来时收不到，所以键盘每次弹出也读一遍；同一份剪贴板按 `ClipDescription.timestamp` 只记一次（时间戳存在 `clipboard` prefs，进程重起也认得），不然用户删掉的那条只要还在系统剪贴板里，下次弹键盘又被记回来。
  存取在 Rust 侧 `qingjian_learning::ClipboardHistory`（`clipboard.jsonl`，图片另存 `clipboard-images/`）。
- 像代码的文字（Core `code::looks_like_code`）用等宽字体原样显示，「代码高亮」按 Core `code::highlight` 上色。
- 图片走 `commitContent` 发出去（`ClipboardImageProvider` 只读临时授权，`query` 要给 `OpenableColumns`，否则有的应用把 content:// 地址当文字插进去）；输入框不收图片就放回系统剪贴板。卡片展开后的「保存相册」与大图预览的「保存」走 `ClipboardImageSaver`（Android 10+ 写 `MediaStore.Images` `Pictures/Qingjian`，无需存储权限）。
- 拆词（Core `text_pieces` 切块）可点选或横滑连选，选着的实时放进输入框、处在编辑中，返回或完成确认上屏。
- 剪贴板卡片左滑删除：面板底子 `PanelView` 在落指后第一下拖动时定方向，横向多于纵向且子类 `swipeable` 认下才算横滑，否则照常给滚动；滑过面板宽度四成或往左一甩（1000 dp/s）就删。
  删除按列表下标；剪贴板一有新条目（系统复制、同步收完）面板整个重建，滑到一半被重建的那根手指收不到抬起，不会误删。
- 编辑剪贴板或常用语的浮动编辑框（`PhraseEditor`）自己当输入连接，光标就是 `Editable` 的 selection：点或拖动按排版换算到字的位置，按住空格左右滑发来的方向键在正文里逐字挪，组句中挪光标时调用 `onCursorMovedAway`，中文拼音只保留已经选好的词。
- 常用语（`PhraseBook`，`phrases.json`）按分组列，卡片带输入码；带输入码的挂成 Core 自定义短语，打码直接出。输入码最多 32 个字母，跟 Core 自定义短语的上限一致。

智能剪贴板默认跟随历史开关，手动设置后独立生效。复制验证码提示默认关闭。三项均关闭时 `ClipboardWatcher` 撤销监听，`capture` 直接返回。任一提示开启时，通过 JNI 调用 `Paste::detect`，验证码优先，明确上下文的验证码不写历史，裸数字沿用历史设置。敏感内容不写历史，只有开启验证码提示时才可提供遮盖的验证码操作。

`verification/Inbox` 按复制时间戳在内存中去重，有效期两分钟。普通提示只记类别和时间戳，点按时重新核对剪贴板、开关与输入框，提交原文。关闭、整段粘贴或开始输入后收起普通提示。DeliveryChip 分项粘贴保留同一次复制的有效期，只在点击时提取所选字段，电话框只允许手机号。工具栏中间的 `PasteChip` 给候选与系统填充让位，粘贴和关闭有各自的点击区。

## 内联自动填充

`method.xml` 声明 `supportsInlineSuggestions` 后，Android 11 通过 `InputMethodService.onCreateInlineSuggestionsRequest` 把候选数量、尺寸和样式规格交给自动填充服务。`InlineSuggestionsHost` 把受系统保护的 `InlineContentView` 放进工具栏中间的横向滚动区域，只替换中间工具，保留两端入口。胶囊高 40dp，宽度随内容且最多 240dp，窄屏再受中间区域限制；保留 inflate 回调给出的真实尺寸，不拉伸远端视图。背景与文字复用 `Palette`。验证码胶囊共用这段区域。

组句、临时提示和高度手柄优先显示；没有建议时恢复工具。异步加载用代际检查丢弃旧回调，占位容器保持服务返回的顺序。远端 Surface 不受父视图的 Canvas 裁剪影响，布局和滚动时必须同步 `InlineContentView.clipBounds`，完全离开可视区域时设为不可见，避免空裁剪使文字越过中间区域盖住两端入口。换输入框、重建和分离视图时清空宿主，青简不读取系统建议中的密码或账号。

## 隐私保护模式

`QingjianApp` 在初始化日志前读取 `privacy_mode`。首页切换时先通知 JNI 暂停日志及云端请求，再更新设置，让输入法取消录音、关闭翻译条并重设识别方、联想器和释义服务。剪贴板同步停掉局域网发现和服务，忽略已排队的旧回调。关闭保护前若同步原本开启，提示用户确认恢复。

语音与模型的连接测试、系统选中文字翻译、工具栏入口和同步设置均受保护。系统日志始终过滤 debug，保护期间同时暂停青简文件日志和 logcat。原有学习、统计、剪贴板历史、词库下载与更新流程保持不变。

## 翻译选中的文字

- PC 的「翻译选中文字」（快捷键读选区）在手机上改成系统文字选择菜单里的「青简翻译」：`ProcessTextActivity` 接 `ACTION_PROCESS_TEXT`，透明窗口 + 底部卡片（主题 `Theme.Qingjian.Sheet`），不进最近任务。
  原应用没给 `EXTRA_PROCESS_TEXT_READONLY` 时多一个「替换」，译文经 `setResult` 的 `EXTRA_PROCESS_TEXT` 交回去。
- 翻译走 `Engine::request_translation`，方向由 Core 按文字判断。Activity 不借输入法的引擎（输入法不一定是青简，也不该打断它的会话），另装一个轻量 Engine（`assemble_translation`：主词库 mmap + 学习语言释义表，几毫秒），用同一套 `setCloud` / `translate` / `pollTranslation` 出口。
- 失败（出错、回包解析不了、模型没给内容）由 `qingjian-predict` 的 worker 回一条空结果，壳当场显示红字「翻译失败」并只给「重试」，与译文分开，不必等超时；快捷翻译条的失败状态同样是红字。
- 自家 App 的输入框要列出文字处理项得在清单声明 `<queries>`（Android 11 起的包可见性）。有的厂商系统在青简试打框的选择菜单里只列「搜索 / 分享」，别的翻译应用也不出，真机上用 `am start -a android.intent.action.PROCESS_TEXT` 验的。

## 浮动编辑条与快捷翻译

- 常用语编辑框与快捷翻译条都是 `FloatingEditor`：开着时 Composer 的输入连接换成它的，键盘打的字进编辑条；打输入码时换英文全键盘。
  编辑条里打的字不进应用，开着时 `Engine::set_metered(false)`，不计今日字数。
- 快捷翻译：支持六种语言（中、英、日、西、越、德）任意双向语言对（`TranslateBar` 左侧 `[源语] ⇄ [目标语]` 行内选语种、点箭头一键互换，记进 prefs）；原文（不含组句中的拼音）停顿 450 ms 后经 `Engine::request_translation_between` 发云端，每 100 ms 取一次；
  译文用组合文字放进外面的输入框，改原文或换语言对跟着换，确定或回车落定，取消撤掉。
- 云端是 `qingjian-predict` 的 `CloudPredictor`，开 `rustls` feature（ring + `webpki-roots`，不用平台证书库）；云联想关着时配置只开翻译，平时打字不联网。
  `rustls` 的 crypto provider 要在 async-openai 建客户端之前装好，见 [crate-notes.md](crate-notes.md) 的 predict 一节。不记接口用量：用量文件靠文件锁合并，安卓上 `lock()` 不支持。
- 密钥由 `SecretStore` 用 Android Keystore 里生成的 AES-256 钥匙（不可导出、卸载即毁）做 AES-GCM 加密后只存密文；明文只在调 JNI 时临时拼进 JSON，Rust 侧不派生 `Debug`、不进日志。
  应用关了系统备份；快捷翻译、翻译选中的文字、释义兜底与云联想要联网（`INTERNET` 权限），「只在 Wi-Fi 下使用」读网络类型要 `ACCESS_NETWORK_STATE`。
- 释义兜底（键盘设置「云端大模型」里的开关，缺省关，同 PC 的 `CloudGlossFiller`）：会话 `set_gloss_fill` 用同一份云端配置起 `CloudGlossFiller`，Core 在上屏时判断「释义表查不到、不是私密输入」才发那个词；
  `Handle::operate` 每次操作前 `poll_glosses`，补好的释义当场进个人释义表（`user-glossary-<语言>.tsv`），下一帧就有译词。
  PC 上它随云联想一起开，手机上单独一个开关；PC 的「生词本整句翻译」（`vocabulary_translation`）会发整句，手机不开。
  服务在键盘重建、引擎装好、云端配置（`cloud` 那份 prefs）改了时同步；`Engine.setGlossFill` 按配置摘要去重，同一份不重交（每交一次 Rust 侧都另起一条线程）。
  云端没填好时设置页不放开关，换成一行说明。

## 云联想与整句补全

- 键盘设置「云端大模型」里的开关，缺省关，同 PC 的自动联想：`CloudSettings.predict` 打开 `PredictConfig` 的 `automatic` 与 `sentence`，两个云端词槽，停键 500 ms，两次请求至少隔 1 s，超时 10 s；生词本整句翻译不开。
- 会话 `refresh` 每次查完候选就 `request_prediction`（防抖在 worker 里），壳在一段组句的第一帧之后读光标前 64、后 32 个字交 `setSurrounding`，交了按带上下文的再要一次。
  组句中 Composer 每 150 ms `pollPrediction`，结果插在本地首选之后：先整句补全，再云端词，与本地重复的不要；选中整句走 `accept_prediction`。
- 九宫格敲的是数字，Core 用这次查询的拼音行（`QuerySnapshot.pinyin`，九宫格时取 `typed_display`）问云端，没查过这段就不发。
- 候选条的 `strip_cell` 给 `cloud` 候选前加小云朵、字用 `@cloud` 色（同 PC 候选窗）；展开的网格里同样画云朵（`PanelIcons.Icon.CLOUD`），字用 `Palette.cloud`。
- 「只在 Wi-Fi 下使用」缺省开：`service/CloudServices.sync` 在键盘建起、每次开始输入和云端配置改了时看 `Network.onWifi`（Wi-Fi 或有线，开 VPN 也认得出），不在就退回只翻译。
  打字途中换网络要到下次开始输入才跟上。快捷翻译与释义兜底不看这个开关。
- 工具框（快捷翻译、常用语编辑）开着时会话不发、不收联想（`set_metered(false)` 时 `tools_open`），快捷翻译的译文不被组句联想作废。

## App

启动页底部 tab 切 首页 / 生词本 / 我的，配色 `AppColors` 与键盘分开。首页是没切到青简时的切换卡、输入统计看板（`Native.statsDetail` 传 `off` 不读生词本：今天 / 近 7 天 / 累计、最近 30 天柱状图、四个比例）、常用功能与试打框；
二级页「键盘设置」「输入统计」（点看板进，「我的」里不再单列入口）「关于」。「我的」页的累计卡仍用 `Native.usageStats`。

- 生词本页（`Native.vocabulary`）一次交 `{language, filter, level, change}`：Rust 侧先改（标认识 / 删除，写回 `user-vocab.tsv`）再按筛选与等级列，最多 500 条，另给符合的总数。
  输入法进程里的生词本落盘前会合并文件（`VocabularyBook::refresh`），App 这边的改动不会被盖掉。搜索同 PC（`search`：不分大小写，词、带它上屏的中文、例句里有就算），在 Rust 侧筛；搜索框常驻，打字停 250 ms 后只重填下面的词表，不丢焦点。PC 生词本的时间线、导出不做。
- 「看到」次数：候选条每画一帧，`renderStrip` 把视口里（不算右端操作按钮）看得见的候选与译文交给 `Engine::note_displayed`，横滑后才露出来的不算，同桌面端只算当前一页。
- 输入统计（`Native.statsDetail`）的派生数与 PC 设置程序统计页调同一套函数（`qingjian_learning::figures`，见 crate-notes 的 `UsageStats`），两端「近 7 天」一致；PC 的一年日历改成最近 30 天柱状图，云服务用量不做（用量文件靠文件锁，安卓上不支持）。

## 独立版在线更新

- 只有 `-PforkRelease` 的 release 变体合并 `src/fork/AndroidManifest.xml`，包含安装来源权限、只读共享更新包的 FileProvider 和升级后清理缓存的接收器。普通构建不显示入口。
- `MainActivity` 进入前台时触发可选的每日检查，`AboutActivity` 提供手动入口。任务在进程内串行执行，页面恢复时重新绑定进度。安装授权由用户发起，安装仍走系统确认。不会在输入法服务中轮询。
- `UpdateClient` 只接受独立更新站的 HTTPS 地址，拒绝跳转。访问码由 `SecretStore` 加密，首次联网验证成功后保存。下载中断时对同一个版本文件最多重试两次，核对 Range 起点后续传。客户端先验证清单原文的 Ed25519 签名，再检查应用标识、架构、最低系统版本和数字版本码。APK 按独立版本文件名下载，核对长度、SHA-256、包名、版本和签名证书，交给系统前再验一次。
- 临时文件是 `cache/updates/update.part`，校验通过后改名为 `青简输入法.apk`。新清单替换旧包，系统发出 `MY_PACKAGE_REPLACED` 时删除已安装包。进程重建时重新验证缓存的签名清单，只复用七天内仍比当前版本新的包。用户词库在 `files/user/`，不参与清理。
- 发布步骤见[独立签名版](../../apps/android/README.md#dkv587-独立签名版)。401 时提示检查访问码。服务端只保留最后一个已发布的完整版本，上传中的分块对读取端不可见。

## 高级

- BackupArchive 个人备份用独立版本清单，白名单限制设置与文件。旧导出不能还原。临时目录校验 ZIP 和每项 CRC，单文件上限 32 MiB、总数据上限 128 MiB。恢复等正在装配的引擎完成，再在主线程卸载引擎、改名替换、同步提交设置。`RestoreJournal` 在应用私有目录保留原件和所选设置的原值。替换失败立即回滚，进程中断后在下次启动、读入偏好和装配引擎前继续回滚。备份不加密，只导入自己保管的文件。

手机首页「数据」页提供存储空间管理、导出数据、清空学习数据和诊断日志，不露文件路径。

- `StorageActivity` 在后台统计安装包和应用私有目录的文件长度。`StorageUsage` 用 ZIP 条目的压缩大小拆出内置资源与离线语音，`files/data` 的实际展开副本另计。不读取剪贴板或词库内容，不跟随软链接。
- 两个清理操作分别确认。仅清理超过 24 小时的词库导入副本、已知下载中间文件、日志分享压缩包和按 UTC 滚动的旧诊断日志。删除前核对真实路径、文件标识、大小和修改时间，只计入删除成功的字节。更新目录仍由 `AppUpdates` 管理。

- 导出：`ACTION_CREATE_DOCUMENT`（`application/zip`）让用户选位置，壳用 `ZipOutputStream` 把文件平铺写进去；打包哪些由 Rust 的 `store::learning::export_files` 定：
  学习数据目录顶层的 `.tsv` 与 `.json`（输入习惯各表、生词本与时间线、输入统计、常用语、面板常用、个人释义表）。
  剪贴板历史可能有密码、验证码，不带（同 PC 导出日志时抹掉密钥）；导入的词库与设置也不带。导出前 `Engine.flushAll` 让开着的引擎落盘。
- 清空：先勾输入习惯（`FrequencyLearner::files` 列出的词频与各侧车表）和 / 或生词本（`user-vocab.tsv` 与 `vocab-log.tsv`，全部语言，同 PC 生词本页的「清空」），再确认一次。
  输入统计、常用语、剪贴板、词库不动（PC 也没有清它们的入口）。
- App 与输入法同进程，引擎内存里的学习数据下次落盘会把删掉的写回去，所以 `Engine.clearLearning` 先把进程里开着的引擎（`Engine` 伴生对象里登记）落盘卸下，删文件，再重新装配；
  装配到一半被卸下的那次结果按 `generation` 作废。重装好之前按键原样上屏，`onEngineReady` 重交方案与选项。

## 外观

「我的 → 外观」对应 PC 设置程序的「外观」页，只搬主题、深浅色与字号；拼音显示位置、渲染引擎、字体、排布、过渡动画是桌面候选窗的事，不做（字体以后有人要再说）。

- 主题：列出 `qingjian-render` 内置主题和手机的「系统灰蓝」（`mist`）。`appearance::mobile_spec` 为「墨岩」沿用原配色并继承圆角组件，两个主题的无释义候选条也从相同的配置派生。存 `theme`（同 PC 的 `[general] theme`）。卡片上的候选条是渲染器用样例帧画的（`appearance::preview`，`Native.themePreview`），下面几排键按该主题的键盘配色画。
  预览在 App 进程里画，渲染器不能跨线程，放在 `thread_local` 里，壳只在主线程调，画过的按（主题, 深浅, 倍数, 字号档）缓存。
  `Themes.preview` 读取前 8 字节的宽高，核对像素长度后用零偏移的直接缓冲区填充位图，避免 Android 9 在释放带偏移的数组时闪退。
- 键盘配色：`Palette` 不写颜色，整份由 Rust 推（`qingjian_render::KeyboardColors`，规则见 [design/theme.md](../design/theme.md)「手机键盘」），`Native.keyboardPalette` 交 JSON，壳按（主题, 深浅）缓存。
  键盘、面板、浮动编辑条、长按气泡都吃这一份；候选条由会话的画笔按同一主题画（`Native.setAppearance`，引擎重装后 `Engine` 记着重交）。
- 深浅色：`appearance` 三选一（跟随系统 / 浅色 / 深色，同 PC），跟随系统时看 `uiMode`，系统切换时服务的 `onConfigurationChanged` 重建键盘。锁定浅色的主题（四个角色主题）以主题为准，`Palette.dark` 用 Rust 判断后的结果，候选条也按它画。
- 字号：四档（小 0.88 / 标准 / 大 1.15 / 特大 1.3），对应 PC 的候选字号与译文字号，手机上合成一项、按比例调（用户选的）。Rust 侧把主题的 `candidate` / `annotation` 字号乘上倍数交 `Theme::with_text_sizes`；
  候选条的词和联想词用 18 点、行高 23 点，按同一比例缩放（渲染器的 `font_ref`），译文截断宽度同比放大；条高按 `max(1, 倍数)` 放大，展开的候选网格同比缩放。键面上的字不跟（用户选的），另有「键面字号」（`key_text_size`，同样四档，`KeyPainter` 画字时乘倍数）。
- 震动强度（`haptic_strength`）：标准是原来的预置 TICK / CLICK，重一档是 CLICK / HEAVY_CLICK；预置效果不能缩放，轻一档用合成振动按 0.5 缩小 tick 原语，不支持时退回小振幅短震。

## 语音输入

设计见 [design/voice-and-swipe.md](../design/voice-and-swipe.md)。识别方有 Android SDK 的本地普通话与 Rust 侧的火山引擎豆包流式识别（`crates/qingjian-voice`）；「语音识别」页没配好时退回占位的 `UnavailableRecognizer`，三处入口都在工具栏的位置放一行可点的提示（`CandidateBarView.showNotice`，5 秒或出候选后收起），点了进设置页；快捷翻译没配云端同样。原来只弹 toast，一闪就过、也没有去设置的路，用户反馈像点了没反应。

- 入口都进 `voice/VoiceInput`：`KeyboardView` 按住空格 400 ms 不动问 `onVoiceHold`（开着「长按空格说话」时），开不起来退回挪光标；横向滑开一格（14 dp）先到就是挪光标。工具栏话筒与全面屏底栏语音键是点按进。
- 识别方式是 `VoiceRecognizer`（是否可用、要不要录音权限、开始、说完、取消，回调中间结果、最终结果、出错、音量）。两种服务共用 `Microphone`，用 `AudioRecord`（`VOICE_RECOGNITION` 源）录 16 kHz 单声道。离线首帧先读取 80 个采样（5 ms），后续帧和云端录音每 20 ms 读取 320 个采样。录音线程首帧到达后才提示就绪和轻震，响度按帧刷新。正常松手先交完末帧再发结束标记，取消立即丢弃。云端 `EngineRecognizer` 经 `Native.voiceFeed` 交 Rust、每 100 ms `pollVoice` 取结果；`voiceAvailable` 为真（配好了）时 `VoiceInput` 才选它。收尾（说完、出错、取消）一律在 `stop()` 里停录音线程，出错时也得停，不然麦克风一直开着。以后可加系统 `SpeechRecognizer`、切到系统语音输入法。
- `VoiceRoute` 只允许显式选中的服务启动。离线听写用 sherpa-onnx 1.13.2，`SpeechModels` 在单一工作线程按需加载一个识别器，流逐次释放，模型空闲 20 秒、切换、内存回收或服务销毁时释放。录音线程直接送入 `SpeechQueue`，上限 250 帧（约 5 秒），额外保留结束标记位置。流式识别按需合并已到的最多四帧，结束标记独立处理。整句识别按段保留原始采样，送模型前才转为浮点。取消时清空并唤醒工作线程。
- 内置 [Zipformer Small CTC](https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-small-ctc-zh-int8-2025-04-01) 从 APK 的 `assets/voice` 读取，首尾分别补 320 / 1000 ms 数字静音。可选 [X-ASR](https://k2-fsa.github.io/sherpa/onnx/x-asr/index.html) 用 160 ms 流式中英 int8 模型，清掉汉字之间的字元空格，补 1200 ms 尾静音以保留末字。整句 [SenseVoice](https://k2-fsa.github.io/sherpa/onnx/sense-voice/pretrained.html) 采用中文识别，12 秒后优先在静音处分段，每段不超过 20 秒，结束时统一上屏。
- X-ASR 原版和智能标点版的权重、词表必须配套使用。新包追加到 `SpeechPack` 枚举末尾，保留旧版导入请求码和用户选择。流式预览不显示字元分隔空格和模型标点，提前确认时取同帧原文。中文字数与时间戳一一对应时用制表符和换行标记至少 650 / 1150 ms 的字间停顿，混合英文或未对齐时跳过。正常结束在识别线程调用 `Native.formatDictation`，不复用云端配置、不改通用上屏逻辑。
- 语音页的「智能文本处理」只在本地离线模式显示。`DictationOption` 使用独立的五个布尔值，默认开启自动标点、数字和日期时间，重复语气词合并与末尾句号默认关闭。关掉自动标点后，末尾句号选项禁用且保留原值。
- 离线听写在识别线程把整理后的文本交给 `Native.correctDictation`，只读映射随包的 `zhangju-lite.qjm`，不借用主线程的 Engine 句柄。设置页的试用框走同一个入口。语音配置 `dictation_correction` 默认关，`dictation_correction_level` 默认 2，`dictation_correction_words` 存用户显式保存的条目。
- 校对产生改动时，普通上屏由 `VoiceUndo` 核对输入连接、光标和刚上屏的文本，点提示后仅选中并替换匹配的片段。原文按当前简繁设置转换，撤销不重复计数。不能核对文字的输入框不显示提示。直接执行动作、收起及提前采用预览不应用纠错，云端识别不走校对。
- Gradle 按 SHA-256 固定内置模型和推理库，构建缓存位于 `apps/android/.gradle/voice`。可选包仅在手动下载或导入时校验原包长度与 SHA-256，再解压白名单文件，改名安装到 `no_backup/speech/<sha256>`，完成后选用。失败或取消清理暂存区，进程重启也会清理。存储页单独确认删除，删除当前包切回内置模型。听写不下载、不存录音、不转云端。
- 中间结果用 `setComposingText` 放进输入框（走 `Composer.Host.connection`，快捷翻译、常用语编辑条开着时进编辑条）；最终结果经 `Session::commit_voice` → `Engine::commit_voice` 上屏，替换编辑中的那段。开始前组句先落下（同回车）。
- `VoicePanel`（`PanelKind.VOICE`）由 `InputPanel.openVoice` 盖上，不经 `openPanel`；返回键、换输入框、收起键盘、键盘重建都取消这一段。`VoicePads` 共用弧形按钮绘制和命中几何，`KeyboardView` 在移动和松手时传入面板坐标，悬浮缩放、单手与分栏沿用同一坐标系。松手后恢复键盘，听写层截住误触；普通结束已有临时结果时可以点空格提前按当前文字上屏，自动执行动作须等最终结果。右块写 `enterLabel`（快捷翻译条开着时用它的），执行动作走 `sendDefaultEditorAction`；多行框写「完成」。
- 录音权限：`MicrophonePermissionActivity` 透明窗口代为 `requestPermissions`（自己的任务、不进最近任务，免得把 App 带到前台），结果回调给入口，给了直接开始。拒绝了入口提示没有权限。
- 各主题空格键由 `KeyPainter` 按 `voice_hold_space` 在声纹与「青简」之间切换。选择本地离线后，语音页与键盘页共用这个开关。
- 配置：「联网服务 → 语音识别」（`VoiceSettingsActivity`）与键盘设置里的云端大模型分开，存在 `voice` 那份 prefs（`VoiceConfig`：服务、资源 ID、密钥密文）；密钥同样经 `SecretStore.seal` 用 Keystore 那把钥匙加密。服务监听这份 prefs，只有允许使用豆包时才解密密钥，由 `Engine.setVoice` 交 `{provider, api_key, resource_id}` 的 JSON 给 `Session::set_voice`（同一份不重交），「测试连接」走 `Native.voiceTest`（识别半秒静音，阻塞，后台线程调）。

## 滑行输入

设计见 [design/voice-and-swipe.md](../design/voice-and-swipe.md)「滑行」。解码在 Core（`ShapeDecoder` 按词表打分），壳只判定、记点、画线。`Session` 按在打什么给候选词：中文是主词库的音节串、英文模式与 `decodeSwipe`（字母直接上屏）是英文词表，两份都在第一次滑行时建（`OnceLock`）。

- `KeyboardView.swipeLayout` 由服务在 `showKeyboard` 里按当前键盘设（字母页，且是拼音全键盘、英文键盘或常用语编辑条的英文键盘）；还要设置里 `swipe_input` 开着。
- `SwipeTrail` 管一笔：第一根手指落在 `Key.Letter` 上就 `begin`，`ACTION_MOVE` 把历史点一起记上（快划时两帧之间隔得远，不记历史点拐角会被抹平），离起点 0.6 键宽转成滑行，这时撤掉这根手指的按下态（不画气泡）与长按计时。
- 抬手时 `toJson(slots)` 拼 `{points, keys}`（像素；键是所有字母键的中心与宽高），`Composer.onSwipe`：组句或该组句时 `Native.swipe` → `Session::swipe`（字母逐个 `engine.push`，最后刷一帧），英文直接上屏时 `Native.decodeSwipe` 拿字母串上屏，Shift 亮着首字母大写。
- 真机用 `adb shell input motionevent DOWN / MOVE / UP` 模拟（同一条 `adb shell` 里串起来，不然每步间隔太长会先触发长按）。

## 还没做

神经重排、用户主题（PC 主题目录里自己写的主题）。
