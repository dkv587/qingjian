//! 只从已选的短中文词和一个英文词学习。复用选择表的落盘、删除和撤回，不存输入框前文。
use crate::nine_key::Keypad;
use crate::sentence::is_han;
use crate::{Candidate, CandidateKind, Engine, Learner};

#[derive(Clone, Debug, PartialEq, Eq)]
pub(in crate::engine) struct MixedPick {
    pub(super) key: String,
    pub(super) alias: String,
    pub(in crate::engine) text: String,
}

fn parts(text: &str) -> Option<(&str, &str)> {
    let end = text.find(|c: char| !is_han(c))?;
    let (word, en) = text.split_at(end);
    ((2..=6).contains(&word.chars().count())
        && (2..=16).contains(&en.len())
        && en.bytes().all(|b| b.is_ascii_alphabetic()))
    .then_some((word, en))
}

impl MixedPick {
    fn from_parts(word: &str, syllables: &[String], en: &str) -> Option<Self> {
        let text = format!("{word}{en}");
        let (chinese, english) = parts(&text)?;
        if chinese != word
            || english != en
            || syllables.len() != word.chars().count()
            || syllables
                .iter()
                .any(|s| s.is_empty() || s.len() > 6 || !s.bytes().all(|b| b.is_ascii_lowercase()))
        {
            return None;
        }
        let letters = syllables.concat() + &en.to_ascii_lowercase();
        Some(Self {
            key: format!("~mix:{letters}"),
            alias: format!("~mix:{}", Keypad::Nine.codes(&letters)),
            text,
        })
    }
}

impl Engine {
    fn allow_mixed_memory(&self) -> bool {
        self.english_in_chinese
            && self.english_max_in_chinese > 0
            && self.can_learn()
            && !self.zhuyin
            && !self.is_code_mode()
            && self.shuangpin.is_none()
            && (!self.nine_key || self.keypad() == Keypad::Nine)
    }

    fn mixed_key(&self) -> Option<String> {
        let scope = self.composition.scope();
        if !(4..=52).contains(&scope.len())
            || self.composition.text() != scope
            || !self.held.is_empty()
            || self.english_mode
            || self.composition.single_chars()
            || !self.allow_mixed_memory()
            || self.aux_filter().is_some()
            || !scope.bytes().all(|b| {
                if self.nine_key {
                    (b'2'..=b'9').contains(&b)
                } else {
                    b.is_ascii_lowercase()
                }
            })
        {
            return None;
        }
        Some(format!("~mix:{scope}"))
    }

    fn after_chinese(&self, en: &str, before: Option<&str>) -> Option<MixedPick> {
        let last = self.recent_commits.last()?;
        if last.erased != 0
            || last.chosen.as_deref() != Some(&last.text)
            || self.is_contact(&last.text)
            || self.blocked.contains(&last.text)
            || self.blocked.iter().any(|w| w == en)
        {
            return None;
        }
        // 英文直输时只核对上一个已选中文词，禁止从编辑器中提取任意文字作为学习内容。
        let adjacent = match before {
            Some(s) => s.strip_suffix(' ').unwrap_or(s).ends_with(&last.text),
            None => self.chain.previous() == Some(last.text.as_str()),
        };
        if !adjacent {
            return None;
        }
        MixedPick::from_parts(&last.text, &last.syllables, en)
    }

    /// 安卓英文直输选词时，输入框已核实当前英文拼写和光标位置。
    pub fn note_english_completion(&mut self, candidate: &Candidate, before: &str) {
        if self.english_mode
            && self.composition.is_empty()
            && self.allow_mixed_memory()
            && candidate.kind == CandidateKind::English
            && let Some(pick) = self.after_chinese(&candidate.text, Some(before))
        {
            self.remember_mixed(&pick);
        }
    }

    pub(super) fn mixed_pick(&self, candidate: &Candidate) -> Option<MixedPick> {
        if self.english_mode || !self.held.is_empty() || !self.allow_mixed_memory() {
            return None;
        }
        match candidate.kind {
            CandidateKind::English => self.after_chinese(&candidate.text, None),
            CandidateKind::Sentence => {
                let (word, en) = parts(&candidate.text)?;
                let (tail, syllables) = candidate.syllables.split_last()?;
                if !tail.eq_ignore_ascii_case(en)
                    || self.is_contact(word)
                    || !self.matches_reading(self.composition.scope(), &candidate.syllables)
                {
                    return None;
                }
                MixedPick::from_parts(word, syllables, en)
            }
            CandidateKind::Generated => {
                let key = self.mixed_key()?;
                let (text, _) = self.learner.mixed_choice(&key)?;
                let (word, _) = parts(text)?;
                (text == candidate.text && !self.is_contact(word)).then(|| MixedPick {
                    key,
                    alias: String::new(),
                    text: text.to_owned(),
                })
            }
            _ => None,
        }
    }

    pub(super) fn remember_mixed(&mut self, pick: &MixedPick) {
        self.learner
            .record_choice(&pick.key, &pick.alias, &pick.text);
    }

    /// 仅完整按键串命中。第一次放在首选后面，重复确认才有机会排第一。
    pub(in crate::engine) fn offer_mixed(&self, items: &mut Vec<Candidate>) {
        if !self.learner.has_choices() {
            return;
        }
        let Some(key) = self.mixed_key() else { return };
        let Some((text, count)) = self.learner.mixed_choice(&key) else {
            return;
        };
        let Some((word, en)) = parts(text) else {
            return;
        };
        if self.is_contact(word)
            || self
                .blocked
                .iter()
                .any(|w| w == word || w == en || w == text)
            || count == 0
        {
            return;
        }
        let keep_first = items.first().is_some_and(|c| {
            (self.chinese_first && c.text.chars().all(is_han))
                || matches!(c.kind, CandidateKind::Custom(_) | CandidateKind::Shortcut)
                || self.is_contact(&c.text)
                || (c.kind == CandidateKind::Chinese
                    && self.matches_reading(self.composition.scope(), &c.syllables)
                    && (self.is_user_word(c)
                        || self.learner.choice_weight(&c.syllables.concat(), &c.text) > 0))
        });
        let index =
            usize::from(count < 2 || keep_first).max(self.english_min_position.saturating_sub(1));
        let candidate = if let Some(pos) = items.iter().position(|c| c.text == text) {
            if pos <= index {
                return;
            }
            items.remove(pos)
        } else {
            Candidate {
                kind: CandidateKind::Generated,
                text: text.to_owned(),
                syllables: vec![],
                reading: None,
                translation: None,
                aux_code: None,
            }
        };
        items.insert(index.min(items.len()), candidate);
    }
}
