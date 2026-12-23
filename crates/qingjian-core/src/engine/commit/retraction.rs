//! 退格撤回：删掉的上屏重打成别的词时，把那次记的学习退回去。

use crate::correction::edit_distance;
use crate::engine::input_log::{InputLogEntry, InputLogger};
use crate::engine::learning::Learner;
use crate::engine::{EXPLICIT_TRANSITION_WEIGHT, Engine};
use crate::sentence;

impl Engine {
    /// 输入框已核实删除。把手机的重选限制在刚才的词和下一次选择之间。
    pub fn retry_deleted_word(&mut self, original: &str, keys: &str, erased: usize) {
        let last = self.recent_commits.pop();
        self.break_chain();
        let Some(mut last) = last else { return };
        if !self.nine_key
            || self.learner.muted()
            || last.erased != 0
            || erased == 0
            || erased > last.chars
            || last.input.is_empty()
            || self.is_contact(original)
            || last.text
                != self
                    .traditional
                    .restore(original)
                    .as_deref()
                    .unwrap_or(original)
            || keys.is_empty()
            || keys.len() > 128
        {
            return;
        }
        last.erased = erased;
        last.retry_keys = Some(keys.into());
        self.recent_commits.push(last);
    }

    pub(in crate::engine) fn cancel_retry(&mut self) {
        if self
            .recent_commits
            .last()
            .is_some_and(|c| c.retry_keys.is_some())
        {
            self.recent_commits.pop();
        }
    }

    /// 手机按实际数字键串比对，避免同一串数字的不同读音（如 ni / mi）无法撤销。
    fn apply_mobile_retry(&mut self, text: &str, syllables: &[String]) -> bool {
        if !self
            .recent_commits
            .last()
            .is_some_and(|c| c.retry_keys.is_some())
        {
            return false;
        }
        let last = self.recent_commits.pop().unwrap();
        // 混输词的英文部分没有逐字拼音。仅已核实整段删除且原键串完全匹配时撤销。
        if last.mixed.is_some()
            && last.erased == last.chars
            && self.nine_key
            && !self.learner.muted()
            && last.retry_keys.as_deref() == Some(self.composition.scope())
        {
            if last.text != text {
                self.unrecord_commit(&last);
            }
            return true;
        }
        if !self.nine_key
            || self.learner.muted()
            || syllables.is_empty()
            || last.syllables.len() != last.chars
            || syllables.len() != last.erased
        {
            return true;
        }
        let kept = last.chars - last.erased;
        let suffix: String = last.text.chars().skip(kept).collect();
        if suffix == text {
            return true;
        }
        let keypad = self.keypad();
        let codes = |keys: &str| {
            keys.chars()
                .filter_map(|c| {
                    if keypad.is_code(c) {
                        Some(c)
                    } else {
                        keypad.code_of(c)
                    }
                })
                .collect::<String>()
        };
        let original = codes(last.retry_keys.as_deref().unwrap());
        let new_keys = codes(self.composition.scope());
        let same_keys = if kept == 0 {
            original == new_keys
        } else {
            let tail = keypad.codes(&last.syllables[kept..].concat());
            original.ends_with(&tail) && tail == new_keys
        };
        if same_keys && !new_keys.is_empty() {
            self.unrecord_commit(&last);
        }
        true
    }

    /// 最近删掉的上屏里有一次是同一段拼音（或它的前缀，或纠错后的读音与删掉那次完全一致）、这次却选了别的词：把那次记的学习退回去。
    /// 删掉几个词再从头重打是常事（「沃德 书」删掉重打成「我的 书」），所以往前找最近一次删干净的同段拼音；
    /// 重打后选的还是同一个词就不算选错，只把那条记录丢掉。这次的拼音与删掉的哪次都对不上时，删掉的那些当作在改别处，全忘掉。
    pub(in crate::engine) fn apply_retraction(
        &mut self,
        input: &str,
        reading: &str,
        text: &str,
        syllables: &[String],
    ) {
        if self.apply_mobile_retry(text, syllables) {
            return;
        }
        // 上屏的词只删了尾部，接着补上另一个词（你比我 → 帮我）：按「替换词」纠正。
        // 只有被删掉的那段键本来也能打出新选的词时才算选错——简拼 `nbw` 删掉「比我」后打 `bw`
        // 选「帮我」，`bw` 本来就能打出「帮我」；全拼 `nibiwo` 删掉「biwo」后换词是改了说法，不算选错。
        // 补选的还是被删的那个词（`nbw` 删「比我」再打 `bw` 选回「比我」）说明当初没选错，不算替换。
        // 只退回错选那次的学习、记「前文 → 新词」的转移；不做降权——用户多数时候只是改了主意，
        // 全局压低被删的词会误伤别的句子。
        let partial = self
            .recent_commits
            .last()
            .filter(|c| c.erased > 0 && c.erased < c.chars && !c.syllables.is_empty())
            .cloned();
        if let Some(last) = partial {
            let erased = last.erased.min(last.syllables.len());
            let kept = last.syllables.len() - erased;
            let suffix_key_len = if kept == 0 {
                0
            } else {
                self.align(&last.input, &last.syllables[..kept]).consumed
            };
            let suffix_key = &last.input[suffix_key_len.min(last.input.len())..];
            let suffix_chars = erased.min(last.text.chars().count());
            let suffix: String = last
                .text
                .chars()
                .rev()
                .take(suffix_chars)
                .collect::<Vec<_>>()
                .into_iter()
                .rev()
                .collect();
            if suffix != text && self.keys_spell(suffix_key, syllables) {
                self.recent_commits.pop();
                let prefix: String = last
                    .text
                    .chars()
                    .take(last.text.chars().count().saturating_sub(suffix_chars))
                    .collect();
                tracing::debug!("correcting a partially deleted phrase");
                self.logger.record(InputLogEntry::Retract {
                    of: last.log_id,
                    text: suffix.clone(),
                    chosen: text.to_owned(),
                });
                self.unrecord_commit(&last);
                let previous = sentence::segment_text(&prefix, &*self.language_model)
                    .and_then(|clauses| clauses.last().and_then(|words| words.last()).cloned())
                    .or_else(|| prefix.chars().last().map(|c| c.to_string()));
                if let Some(previous) = previous {
                    self.learner.record_transition(
                        sentence::Context {
                            previous: Some(&previous),
                            earlier: None,
                        },
                        text,
                        EXPLICIT_TRANSITION_WEIGHT,
                    );
                }
                return;
            }
        }
        let Some(index) = self.recent_commits.iter().rposition(|c| {
            c.is_erased()
                && (c.same_input(input)
                    || (!reading.is_empty() && c.input == reading)
                    || (!syllables.is_empty()
                        && !is_retyped(&c.input, input)
                        && self.keys_spell(&c.input, syllables)))
        }) else {
            // 删掉的那次拼音与这次相近但不同（wode 删了重打 wodi）：重打了键，记进输入日志给敲错纠正当样本；学习不动
            if let Some(erased) = self
                .recent_commits
                .iter()
                .rev()
                .find(|c| c.is_erased() && is_retyped(&c.input, input))
            {
                self.logger.record(InputLogEntry::Retype {
                    before: erased.input.clone(),
                    after: input.to_owned(),
                    of: erased.log_id,
                });
            }
            self.recent_commits.retain(|c| !c.is_erased());
            return;
        };
        let last = self.recent_commits.remove(index);
        if last.text == text {
            return;
        }
        tracing::debug!(retracted = %last.text, chosen = %text, "retracting learning from previous commit");
        self.logger.record(InputLogEntry::Retract {
            of: last.log_id,
            text: last.text.clone(),
            chosen: text.to_owned(),
        });
        self.unrecord_commit(&last);
    }

    /// 把一次上屏记下的学习退回去。普通撤回与「只删词尾后替换」共用。
    fn unrecord_commit(&mut self, last: &super::LastCommit) {
        if let Some(pick) = &last.mixed {
            self.learner
                .unrecord_choice(&pick.key, &pick.alias, &pick.text);
        }
        if let Some(skipped) = &last.skipped {
            self.learner
                .restore_choice(&skipped.reading, &skipped.text, skipped.amount);
        }
        if let Some(chosen) = &last.chosen {
            self.learner.unrecord(chosen);
        }
        if let Some(choice) = &last.choice {
            self.recent_picks.unnote(&last.input, &choice.text);
            self.learner
                .unrecord_choice(&last.input, &choice.reading, &choice.text);
            if !choice.abbreviation.is_empty() {
                self.learner
                    .unrecord_choice(&choice.abbreviation, "", &choice.text);
            }
        }
        for transition in &last.transitions {
            self.learner.unrecord_transition(
                transition.context(),
                &transition.word,
                transition.times,
            );
        }
        for (typed, intended) in &last.typos {
            self.learner.unrecord_typo(typed, intended);
        }
        if let Some(phrase) = &last.phrase {
            let choice = &phrase.choice;
            if phrase.created {
                self.learner.forget(&choice.text);
                *self.correction_cache.borrow_mut() = None;
            } else {
                self.learner
                    .unrecord_choice(&phrase.key, &choice.reading, &choice.text);
                if !choice.abbreviation.is_empty() {
                    self.learner
                        .unrecord_choice(&choice.abbreviation, "", &choice.text);
                }
            }
        }
    }
}

/// 删掉重打的键串算不算「同一段拼音打错了」：都够长、不相等，编辑距离不超过 [`RETYPE_MAX_EDITS`]。
/// 差得更多的是在改别的内容，不算。
fn is_retyped(before: &str, after: &str) -> bool {
    before.len() >= RETYPE_MIN_LETTERS
        && after.len() >= RETYPE_MIN_LETTERS
        && before != after
        && edit_distance(before, after) <= RETYPE_MAX_EDITS
}

/// 跨上屏重打的键串最少几个字母才算数。
const RETYPE_MIN_LETTERS: usize = 3;

/// 跨上屏重打最多差几处编辑。
const RETYPE_MAX_EDITS: usize = 2;
