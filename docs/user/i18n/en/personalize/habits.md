---
title: Typing habits
order: 5
description: "What Qingjian remembers from your typing, how old habits slowly fade, pinning, demoting and deleting candidates from the right-click menu, turning learning off and starting over."
---

Qingjian remembers your typing habits so that words you use often rank higher. Everything is recorded on your device and never uploaded.

## What it remembers

- Words you've picked, and which word you picked for a given stretch of pinyin; a word picked by its full pinyin also counts as picked for its abbreviation (pick 屎山 for `shishan` and it comes first for `ss` too).
- Which words you tend to type together, which sentence conversion adjusts to.
- When you type a single syllable, the first page of single characters also looks at the word before the cursor: after 我, `ba` brings up 把 first; after 好, 吧 first. If you skip the first candidate and pick the same character three times in a row for a syllable, it comes first next time. With Zhiyi on, Zhiyi picks by the preceding text instead.
- Words you build yourself. Pick 屎 and then 山 for `shishan`. If the combined word is new, Qingjian remembers it right away and prioritizes it for `shishan` and `ss`. This works for phrases of up to 20 characters.
- Words formed automatically. When the first suggested sentence combines several words of at least two characters each, Qingjian can remember a new phrase of up to six characters with a lower initial weight. For example, 交易 and 中心 can form 交易中心. Words you often enter one after the other can also form a phrase.
- AI candidates you've picked (recorded by the reading you typed).
- English words you've committed as typed.
- Mixed Chinese and English phrases shared by full pinyin and the nine-key layout. With learning and English candidates on, pick 部署 and then the suggestion `docker`. Type `bushudocker` or `28748362537` to find 部署docker. On Android, you can also switch to English before picking the suggestion. The new phrase usually appears after the first candidate and can move up with repeated use.
- Spelling corrections you've accepted; see [Sentences, abbreviations and correction](../input/sentence.md#Remembering-habitual-typos).

If you pick the wrong word, delete it and retype, that pick isn't remembered; see [Picked the wrong word](../getting-started/first-input.md#Picked-the-wrong-word).

## Slowly fading

By default, the ranking weight of an unused word halves after about 90 days. This includes words you built yourself and words saved by earlier versions. For a new phrase formed automatically, the weight halves after about 14 days. After three uses, including the first, the phrase follows the usual schedule.

This change in weight only affects candidate order.

## Candidate right-click menu

While typing pinyin, right-click a candidate (on macOS you can also Control-click). Depending on the candidate, the menu offers these items, which apply only to the letters you're typing now:

- **修改译文… (Edit translation…)**: correct the candidate's translation in your current learning language. The personal glossary overrides the bundled glossary and takes effect immediately.
- **模型重新生成译文 (Regenerate translation with AI)**: asks your configured cloud model to translate the candidate into the current learning language, then saves the result to your personal glossary. This is shown only when both a learning language and the cloud service are enabled; no request is sent from private input fields.
- **置顶 (Pin to top)**: from now on, typing the same letters puts this word first. It adds a top-weight entry to 自定义短语 (Custom phrases), where you can see it, change its weight or delete it; see [Custom phrases](phrases.md). Only the exact same letters count: abbreviated and full pinyin are separate.
- **取消置顶 (Unpin)**: deletes that custom phrase.
- **降权 (Demote)**: moves the word back one place; click again to move it further. Dictionary words can be demoted too.
- **取消降权 (Undo demote)**: puts it back where it was.
- **只上屏第一个字 / 第二个字 / 最后一个字 (Commit first / second / last character only)**: you want one character of a word rather than the whole word (`jiaoyizhongxin` but only 「易」). That character is committed, the pinyin is consumed up to its syllable, and the rest stays in the composition for the next pick. Only candidates of two or more characters offer these; a two-character candidate shows only "first character", which is then also the last.
- **删除 (Delete)**: words you've created and AI candidates you've picked are deleted entirely; dictionary words aren't deleted, but all records about them are cleared and their original ranking is restored. Sentences can be deleted too: the record of picking that sentence is cleared, and for sentences of 6 characters or fewer the word pairs inside it are cleared as well, so it no longer moves to the top.

The result is shown briefly beside the pinyin line (such as 已删除用户词「…」 "user word deleted") and disappears with the next key. While the menu is open, `Esc` only closes the menu.
Available on Windows and macOS; not yet on Linux.

## Managing individual entries on Android

Open **Qingjian → Candidates → Manage typing habits** to search by word or input code. Delete a learned entry, adjust a pin, restore a lowered word or manage exact matches under Blocked. Undo at the top reverses your most recent change on this page. See [Android settings](../platforms/android-settings.md).

## Turning learning off and starting over

- With 学习输入习惯 (Learn typing habits) turned off under 设置 → 候选 (Settings → Candidates), nothing new is recorded, though what's already remembered still affects ranking.
- Nothing typed in password fields or in input fields an app marks as private is ever recorded.
- To start over, delete the typing-habit files in the data folder; see [Data files and logs](../advanced/data-files.md#Data-files). On Android you can clear everything with one tap in the Qingjian app; see [Android: vocabulary book and settings](../platforms/android-settings.md#Exporting-and-clearing).
