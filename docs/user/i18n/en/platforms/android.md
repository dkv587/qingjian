---
title: "Android: keyboard and typing"
order: 3
description: "Qingjian for Android (preview): enabling it, keyboard types, candidates and glosses, dates and calculations, voice input, swipe typing and the floating keyboard."
---

Qingjian for Android includes a lightweight on-device sentence model. It ships as an arm64 APK for Android 8.0 and later: download `qingjian-<version>-android-arm64.apk` from [GitHub Releases](https://github.com/qingjian-team/qingjian/releases/latest) and open it on the phone to install; when the system asks, allow your browser or file manager to install unknown apps. For a new version, download the new APK and install it over the old one; your typing habits and settings are kept. To build it yourself, follow the instructions in the `apps/android` folder of the source repository.
Pinyin conversion, dictionaries, learning and statistics all happen on the phone; only translation, gloss filling, cloud suggestions and cloud voice input go online, and they require a provider you enter yourself.

The other two pages in this group: [Android: tools and AI](android-tools.md), [Android: vocabulary book and settings](android-settings.md).

## Enabling it

Open the 青简 (Qingjian) app; the card at the top of the home screen gives two steps: enable Qingjian in the system settings, then switch to Qingjian as the current input method.
The 试一试 (Try it) box on the home screen lets you try typing right away.

## Keyboard

- The Qingjian mark at the left end of the toolbar opens the function panel, and the right end hides the keyboard. The row in between is yours to arrange: in the function panel, 常用功能 → 定制工具栏 (Common → Customize toolbar), the top row shows what's on the toolbar now; tap the "−" at the top right of a tool to remove it. Below are all the tools (emoji, switch keyboard, voice, symbols, clipboard, translate, keyboard height, saved phrases, switch input method, settings), with those already placed highlighted; tap one that isn't placed to add it to the end, or one that is to remove it, and the toolbar follows the order you added them. 恢复默认 (Restore defaults) at the top right goes back to the original layout. When you're done, tap ✓ at the top left to save and return to the keyboard; the system back button leaves without saving. The row grows to fill the space between the two fixed buttons. Swipe sideways to see more tools when they no longer fit.
- Tap the keyboard icon in the toolbar to choose an input method: pinyin 9-key, pinyin 26-key, double pinyin, Wubi (86 edition), Zhuyin (Dachen), English 26-key, Japanese romaji (beta).
- Pressing the 中英 key switches between Chinese and another language, and the small text in the key's corner is the language it will switch to; long-press it to choose another language.
- On the 9-key keypad, the column on the left lists the pinyin that share the keys while you type; tap one to fix that syllable. When you're not typing, it holds common punctuation, so the 9-key bottom row has no separate comma and period keys and the space bar is wider.
- When typing a full sentence on the 9-key keypad, you can tap an alternative reading directly in the candidate bar. For example, in 帮我取一下快递 (pick up the parcel for me), the keyboard considers 取 and 快递 together even with 一下 between them. The last one or two words you entered also help rank the next word. For example, `48494` can suggest 回忆 (memories) after 童年 (childhood) and 会议 (meeting) after 参加 (attend). Clearing the field resets this context. This works offline without an extra model download.
- Tap Shift once to capitalize only the next letter; tap it twice quickly to lock capitals, and once more to unlock. The Shift key is lit for a single capital, and lit with a small dot at its top right when locked.
- 123 opens the number keyboard; 符 on the Chinese keyboard opens categorized symbols, and !?# on the English keyboard opens a page of common symbols.
- Input fields for phone numbers, numbers, dates and times open the number keyboard directly; 返回 (Back) still switches to letters, and moving to another field brings back the keyboard you had.
- The digit or symbol in a key's corner: swipe up on the key to commit it (the 9-key keypad gives digits), with no need to long-press. On the Chinese keyboard, marks like `;` `?` `!` follow the 中文标点 (Chinese punctuation) setting and come out full-width. Only the direction counts: up and to the left or right works, even past the key's edges, and you always get the key you pressed; sideways, downward or curving swipes don't count. Turn it off under 设置 → 键盘 → 手势 → 上滑输入 (Settings → Keyboard → Gestures → Swipe up for symbols); on by default.
- Swipe up on the delete key to delete all the text before the cursor (up to 5000 characters); 撤销 (Undo) appears on the candidate bar and puts it back in one tap, and goes away as soon as you keep typing. While typing pinyin, the swipe only clears the pinyin; once holding delete has started repeating, swiping up no longer counts. Turn it off under 设置 → 键盘 → 手势 → 上划删除键清空 (Settings → Keyboard → Gestures → Swipe up on delete to clear); on by default.
- Long-press a letter for a bubble (capital, corner symbol, lowercase) and slide left or right to pick one before lifting; lifting without sliding commits the corner symbol. To get the capital on a plain long press, turn on 设置 → 键盘 → 手势 → 长按出大写 (Settings → Keyboard → Gestures → Long press for capitals); off by default.
- The categorized symbol panel has an even number of symbols per row, so paired brackets and quotes (【】《》“”) stay on the same row.
- While typing pinyin, tap the pinyin row above the candidates to put the cursor there; the letters you type and delete go in at that spot, so you can add a missed letter or fix a wrong one. With the cursor in the middle, candidates cover only the pinyin before it; after you pick one, carry on with the rest. With the cursor at the start, Delete removes from the end. When double pinyin shows full pinyin in that row, the cursor stops between syllables (the boundary nearest your tap); when it shows the keys you typed, it stops between keys. On the 9-key keyboard it stops between keys, and the pinyin on both sides of the cursor keeps the reading it had before you moved it (tap after ni in `ni'hao` and it still reads ni and hao); the digits you type go in at the cursor. Hold the pinyin row and drag left or right to move the cursor one step at a time with your finger, with a light vibration at each step.
- Hold the space bar and slide left or right to move the cursor one character per step. At either end of the text, the cursor stops. You can slide back or keep typing without tapping the field again. While typing pinyin, tap the pinyin row to move within it. Select a candidate or press Enter to resume sliding. Turn it off under 设置 → 键盘 → 手势 → 空格滑动移动光标 (Settings → Keyboard → Gestures → Slide space to move cursor); on by default.
- The Enter key shows Send, Search, Go and so on depending on the input field.
- **Keyboard → Gestures → Hold Send for a new line** is off by default. When enabled, tap Send to send as usual. Hold for about 0.4 seconds until the key shows Enter and release to insert a new line. Slide off to cancel. This only applies when the app requests Send and you are done composing. Some apps ignore new lines. Qingjian never retries a new line as a Send action.
- English keyboard: the candidate bar offers English words, and you tap the one you want; space, digits, punctuation and Enter commit the letters as typed rather than a candidate, so verification codes, model numbers and similar letter strings can just be typed. You can tap Shift for capitals mid-word too.
- The small initials and finals on double pinyin keys can be turned off with 键上显示声韵母 (Show initials and finals on keys) under 设置 → 输入 (Settings → Input), shown when double pinyin is chosen.
- Microsoft double pinyin's `;` (ing) sits at the bottom left where Shift was: tap it for `;`, swipe up for Shift (swipe twice quickly to lock capitals; the `;` key lights up like Shift and gets a small dot when locked), and the second row has 9 keys as in full pinyin. Other schemes that use `;` (Sogou, Ziguang) still have an extra `;` key at the end of the second row.
- 设置 → 键盘 → 按键 → 布局 (Settings → Keyboard → Keys → Layout) switches from 默认 (Default) to 左手便捷 (Left-handed) (左手布局 (Left-handed layout) in the keyboard's function panel does the same): the symbol panel's categories run down the left column and 返回 (Back) is at the bottom left, leaving only delete and lock in the right column.
- In password and email fields, keys go straight in without pinyin input, and nothing is learned.
- URL fields such as a browser's address bar take Chinese as usual; punctuation stays half-width, and typing `.` or `/` while composing commits the letters as typed (`github.com`).
- In input fields an app marks as private (such as a browser's incognito tab) you can type as usual, but typing habits aren't learned, new words aren't recorded, and translation, gloss filling and cloud suggestions send nothing.

## Candidates and glosses

- In the candidate bar, expanded panel and landscape grid, a small visual gap separates adjacent Chinese characters and Latin letters or digits. Choosing a suggestion such as 我的ID preserves its original spacing and capitalization. When space runs out, the expanded panel and landscape grid keep both ends of long model numbers or email addresses visible.
- Each candidate has a gloss in your learning language below it, orange for new words; see [Glosses beside candidates](../learning/translation.md). The learning language can be English, Japanese, Spanish, Vietnamese, German, or none.
- On the nine-key keypad, a supplementary dictionary word picked at least twice can compete with main dictionary words for the same full reading. For instance, choosing 还没 twice for `424634` helps it move ahead of 海内. At the start of a sentence, word frequency also helps rank complete words.
- When you type a full sentence on the nine-key keypad, Qingjian uses clues such as times, measure words and traffic conditions to distinguish phrases like 明天早上八点见 and 现在八点了. If you select words as you go, it can also use the last one or two selections. After 珍贵的, typing huiyi is more likely to suggest 回忆 before 会议. This runs on your device. Private input skips the previous selections.
- With learning enabled, the nine-key keypad learns which words you often select together on this device. For example, if you often choose 会议 after 参加 and repeatedly choose 回忆 after 童年, typing `48494` can put a different word first in each case. This works with complete readings. Pinning a word takes priority. Selecting a syllable manually, turning learning off or typing in a private field skips this adjustment.
- For complete sentences on the nine-key keypad, Qingjian checks how the noun fits the action. For example, typing yifushoulema favors 衣服收了吗, while niyoushoulema can still give you 你又瘦了吗. When several words are ambiguous, Qingjian checks how they fit together in phrases such as 收到了谢谢 and 你要热的还是冰的. If you meant 发车 and the first suggestion uses 打车, look for an alternative in the regular candidate bar. You can still choose a syllable or another candidate before committing the text.
- Short replies on the nine-key keypad take natural sentence endings into account. Typing shoudaole on its own favors 收到了. Continue with yingxiang and you can still select 受到了影响. For questions such as 饭好了吗, Qingjian also considers how well 饭 and 好 fit together.
- With learning enabled, repeatedly choosing the same complete word over a learned first suggestion in one input session reduces that suggestion’s priority for its reading. This skips single changes of mind, pinned or lowered candidates and private fields. Undoing a mistaken pick also restores the former suggestion’s priority.
- On the nine-key keypad, hold 重输 to bring back the last complete selection. With learning on, picking another word of the same length for the same keys undoes just the mistaken pick. This also works if you immediately delete the end of the word and replace it with an equal-length alternative for the same digits. Cancelling or choosing the same word keeps the earlier count.
- Hold a Chinese candidate in the bar or the expanded All or Single characters view. Slide onto Pin, Lower, Block or Forget and release. Release in place in the expanded view to cancel. Pinning and lowering apply to that input code. Blocking hides exact matches across codes and suggestions. Longer phrases, contacts and saved shortcuts stay available.

- Long-press a candidate to pop up its glosses; slide your finger onto a gloss and release to commit it; slide out of the bubble to cancel.
- Candidates that can be deleted (words you've created, words learned, English words) have an extra 删除 (Delete) at the end of the bubble: it deletes a word you created, or clears the learning records for that word. For a candidate with no gloss, the bubble only has 删除, and you need to slide up into the bubble to select it.
- The ⌄ at the right end of the candidate bar expands all candidates; tap 单字 (Single) at the top to list only single characters, and tap 全部 (All) or collapse to see everything again.
- With 设置 → 词库 → 通讯录 (Settings → Dictionaries → Contacts) on, typing a name's pinyin or initials brings people from your contacts onto the first page, marked with a small person icon; after you commit a name, the candidate bar offers that person's phone numbers and email addresses, committed only when tapped and gone as soon as you keep typing; pressing delete or 重输 (Clear) then only dismisses them and leaves the committed name alone.
- When you pick a stretch of pinyin in several steps, the words picked first stay in the input box and the whole stretch is committed together once done; if you pick wrong, the delete key undoes the last pick so you can pick again. Enter commits them together with the remaining pinyin as typed. If you don't want this, turn off 整段确认后上屏 (Commit split selections together) under 设置 → 输入 (Settings → Input).
- After you pick a word, the candidate bar offers words likely to follow it (一起 or 都 after 我们), first the ones you usually type next, then common pairings; tap one to commit it, and the next batch follows, so you can keep tapping.
  Space, Enter, digits and punctuation work as usual and never pick a suggestion; they go away as soon as you keep typing or move the cursor. Turn this off under 设置 → 输入 → 上屏后联想 (Settings → Input → Suggest the next word); on by default.

## Dates and calculations

- Type `rq`, `sj` or `xq` for today's date, the current time or the day of the week; when you type `riqi`, `shijian` or `xingqi`, the same forms follow right after 日期, 时间 or 星期.
- The pinyin column on the left of the 9-key keypad lists every syllable and single letter the first few keys can spell, longest first: `643` gives nie, mie, ni, mi and m, n, o; tap ni and the rest is read after ni. A syllable you pick stays intact. For example, `chao` won't split into `c'hao` as you keep typing.
- With mixed Chinese and English input enabled, typing `965` (wo and the start of the next syllable) gives priority to Chinese candidates. You can still pick `XML`.
- Syllables you've fixed in the pinyin column are underlined on the pinyin line. The delete key first takes back words already picked; if the end (or the spot right before a cursor you moved by tapping the pinyin line) is a fixed syllable, it's first unfixed and turned back into its keys so you can pick again (`ni'hao` becomes `ni` plus the three keys of hao), then keys are deleted one by one. After that the pinyin line and candidates still read it the way you picked (`ni` stays ni rather than turning into mi).
- Interjections can be picked from the column too: `64` → ng gives 嗯, `46` → hm gives 噷, `464` → hng gives 哼; a lone `6` picked as n or m also offers 嗯 or 呣.
- On the 9-key keypad, digits like `77` aren't taken as `rq`; tap r and then q in the pinyin column on the left to get the date. `7474` (riqi) also brings the date forms when it gives 日期.
- On the full keyboard, type `v`, tap 123, then type a calculation such as `v1+2`; the candidates give `3` and `1+2=3`. `v123` gives Chinese numerals and the amount forms.
- After typing `3+4` directly on the number keyboard and committing it, the candidate bar offers `7` and `3+4=7`: tap `7` to replace the expression with the result, or `3+4=7` to append `=7`. After typing `3×4=`, the candidates offer `12`. Dates (`2026-10-19`) and phone numbers aren't treated as calculations.

## Voice input

First choose a recognition service under 设置 → 语音识别 (Settings → Speech recognition) in the Qingjian app. Speech input is off by default. Updating keeps your selection.

- Choose **On device · Mandarin** for offline dictation, including in privacy mode. The model is bundled with the app. No key is required. Audio stays in memory and the recognizer never falls back to the cloud. Formatting and proofreading run locally when dictation finishes.
  - **Offline proofreading → Smart correction** works with all local speech packs. It starts off. No extra model is required.
  - **Use personal words** is a separate opt-in. It protects up to 256 frequently used personal words. Standard and Enhanced levels can correct a single character with the same pronunciation and tone after cues such as 联系 or 打开. Ambiguous matches are skipped. Privacy mode, private text fields and turning off learning pause the personal word list.
  - In **Try correction**, enter just the misheard word, such as 张凝. Tap **Check → Remember correction**, enter 张宁 and tap **Save correction**. Use 2–6 Chinese characters on each side, excluding numbers and time or currency units. Edit or remove the pair in **Custom vocabulary**. These explicit rules take priority at all levels. Dictation and ordinary edits never create rules automatically.
  - When the app lets Qingjian verify the last insertion, a correction notice appears for about five seconds. It shows a short change such as 清减 → 青简 when space permits. Tap **Undo** to restore the original wording with numbers and punctuation preserved. Changing fields or moving the cursor invalidates the action.
- Doubao streaming recognition requires a network connection and pauses in privacy mode. Enable it in the Volcano Engine console, create an API key and enter it here, choose the billing type you signed up for (hourly or concurrent), and tap 测试连接 (Test connection) to check.

These settings are separate from the 云端大模型 (Cloud LLM) used for translation, and don't affect each other; the key is stored encrypted on the phone. Without a recognition service, tapping a voice entry point shows a line in place of the toolbar; tap it to open the 语音识别 (Speech recognition) page.

- Three entry points: hold the space bar for a moment (设置 → 键盘 → 手势 → 长按空格说话 (Settings → Keyboard → Gestures → Hold space to talk), on by default), the microphone in the toolbar, and the voice key in the bottom bar on full-screen phones. The first time, the system asks whether to allow Qingjian to use the microphone.
- If the microphone permission prompt closes the keyboard, reopen it and tap the microphone or hold space again.
- Once recording starts, the panel shows the speech service, elapsed time and volume. For offline dictation, start speaking as soon as the timer appears. The first words may take a moment to appear while the model loads. Streaming results appear underlined in the text field and the panel shows the most recent words. The panel omits this preview for private fields, direct input and keyboard editors. Sentence recognition inserts text when you finish.
- Holding the space bar: release to finish; slide onto 撤回输入 (Withdraw) on the left and release to discard that part; slide onto the area on the right and release to finalize and immediately perform the field's action (Send in a chat box). Sliding left and right while holding the space bar still moves the cursor.
- Tapping in: tap the microphone or keyboard icon below when you've finished to return to the keyboard; tap ⌄ to finish and close the keyboard; tap Withdraw to discard the dictation before changing fields. Switching fields stops the microphone but the app may keep intermediate text.
- Only Doubao sends audio to Volcano Engine and incurs data and service charges. Recognized text counts toward your typing statistics like typed text, and is converted to Traditional Chinese when Traditional output is on.

## Swipe typing

With 设置 → 键盘 → 手势 → 滑行输入 (Settings → Keyboard → Gestures → Swipe typing) on (off by default), on the full pinyin keyboard and the English keyboard you can slide your finger across a word's letters without lifting it, and when you release, the word that best matches the shape is recognized: the pinyin keyboard recognizes pinyin (swipe nihao for 你好; a single syllable works too), and the English keyboard recognizes English words.
Letters you pass on a straight line and doubled letters (the ll in hello) don't need special detours. The recognized letters bring up candidates as if tapped; when the English keyboard has no candidates, the word is committed directly (first letter capitalized if Shift is lit, all capitals when locked).

- Only pinyin and English words in the dictionary are recognized; type new words outside it by tapping.
- Words with nearly the same shape (to and too, pinyin z and zh) are chosen by how common they are; if it's wrong, backspace and try again or tap to correct it.
- The first swipe after turning it on prepares the word list first and is a little slower.
- The 9-key keypad, double pinyin, Wubi, Zhuyin and Japanese don't support swipe typing.

## Landscape keyboard

Chinese input opens in split view by default in landscape. Tap a common word on the left or type on the right. As you type, the left pane shows candidates. Scroll vertically for more choices and tap to select.

- Tap the arrows between the panes to swap sides. Use the layout button on the toolbar or **Keyboard → Landscape** to switch between Split and Full width. Qingjian remembers both the layout and the side you chose.
- The floating button next to the layout button floats the keyboard in landscape only for this app. Tap the top-right arrows to dock it again. To float in both orientations, use the toolbox.
- English input, number and password fields, and narrow windows use full width. Portrait keeps its own height and one-handed settings.

## Floating keyboard

Tap the Qingjian logo and choose **Floating keyboard** on the second toolbox page. You can also add it to the toolbar. The keyboard follows your theme, works in both orientations and lets you tap the app outside its bounds.

- Drag the top bar to move it or either bottom corner to resize it proportionally. Each app remembers its own size and position for portrait and landscape.
- Tap the half circle to cycle through 0%, 20%, 40% and 60% transparency. The top-right arrows restore your normal or one-handed layout and keep pending pinyin in the candidate bar. The toolbar chevron only hides the keyboard.
- Under **Settings → Keyboard → Floating keyboard**, change transparency, default size or glosses. Changing the default size resets custom sizes but keeps positions. Glosses are off by default and new words are not recorded while glosses are off.
- The list includes apps where you typed in landscape or enabled floating. The main switch pauses floating for all apps. Apps selected in the old gaming mode stay landscape-only until you turn them off and on again.

## Not yet supported

Custom themes.

## Autofill and verification codes

On Android 11 and later, compatible password managers show autofill suggestions as capsules in the middle of the toolbar. They temporarily replace the tool buttons; swipe left or right to see more. The Qingjian menu and hide-keyboard button remain available at the ends. Tap a suggestion to let Android fill the fields. The app and password manager must also support inline autofill.

When Settings → Clipboard → Verification codes → Suggest copied codes is enabled, copied verification codes and TOTP codes appear in the toolbar for ordinary text and numeric fields, independently of clipboard history recording. Sensitive copies show only “Paste verification code” until tapped. A consumed copy is not offered again; replacing the clipboard or two minutes passing clears it. Password, private, email and URL fields are excluded.

Copied-code suggestions are off by default. While disabled, clipboard history follows its existing rules. When both history recording and code suggestions are off, Qingjian does not read the system clipboard. With suggestions enabled, text explicitly labeled as a verification code stays out of history; standalone numbers such as years and amounts, including grouped digits, still follow your history setting. Content marked sensitive by the system is always excluded from history. Qingjian does not read SMS messages or notifications or request access to them.
