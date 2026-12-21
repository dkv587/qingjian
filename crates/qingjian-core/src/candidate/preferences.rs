//! 按输入方案和当前输入码保存明确指定的排序，不更改词频或补造候选。
use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};

use super::{Candidate, CandidateKind};
use crate::Engine;

#[derive(Clone, Default, Serialize, Deserialize)]
pub struct Preferences(BTreeMap<String, BTreeMap<String, i8>>);

impl Preferences {
    fn key(engine: &Engine) -> Option<String> {
        let code = engine.composition().scope();
        if code.is_empty() || code.len() > 128 || engine.english_mode() || engine.is_private() {
            return None;
        }
        let scheme = if engine.is_nine_key() {
            format!("{:?}", engine.keypad())
        } else if engine.is_code_mode() {
            "code".into()
        } else if engine.is_zhuyin_mode() {
            "zhuyin".into()
        } else if engine.shuangpin().is_some() {
            "shuangpin".into()
        } else {
            "pinyin".into()
        };
        Some(format!("{scheme}:{code}"))
    }

    fn eligible(c: &Candidate) -> bool {
        matches!(
            c.kind,
            CandidateKind::Chinese | CandidateKind::Sentence | CandidateKind::Code
        )
    }

    pub fn order(&self, engine: &Engine, items: &mut [Candidate], limit: usize) {
        let Some(words) = Self::key(engine).and_then(|key| self.0.get(&key)) else {
            return;
        };
        // 先把置顶项带进显示范围，再在可见范围内降权，保留恢复排序的入口。
        items.sort_by_key(|c| {
            if Self::eligible(c) {
                std::cmp::Reverse(words.get(&c.text) == Some(&1))
            } else {
                std::cmp::Reverse(false)
            }
        });
        let visible = limit.min(items.len());
        items[..visible].sort_by_key(|c| Self::eligible(c) && words.get(&c.text) == Some(&-1));
    }

    pub fn for_input(&self, engine: &Engine) -> impl Fn(&Candidate) -> Option<i8> {
        let key = Self::key(engine);
        let words = key.as_ref().and_then(|k| self.0.get(k));
        move |c| {
            if !Self::eligible(c) || key.is_none() || engine.is_contact(&c.text) {
                return None;
            }
            Some(
                words
                    .and_then(|w| w.get(&c.text))
                    .copied()
                    .unwrap_or_default(),
            )
        }
    }

    pub fn set(&mut self, engine: &Engine, candidate: &Candidate, priority: i8) -> bool {
        let Some(key) = Self::key(engine) else {
            return false;
        };
        if self.for_input(engine)(candidate).is_none() || !(-1..=1).contains(&priority) {
            return false;
        }
        let words = self.0.entry(key.clone()).or_default();
        if priority == 1 {
            words.retain(|_, value| *value != 1);
        }
        if priority == 0 {
            words.remove(&candidate.text);
        } else {
            words.insert(candidate.text.clone(), priority);
        }
        if words.is_empty() {
            self.0.remove(&key);
        }
        true
    }
}
