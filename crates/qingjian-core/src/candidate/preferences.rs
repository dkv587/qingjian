//! 按输入方案和当前输入码保存明确指定的排序，不更改词频或补造候选。
use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};

use super::{Candidate, CandidateKind};
use crate::Engine;

#[derive(Clone, Default, Serialize, Deserialize)]
pub struct Preferences(BTreeMap<String, BTreeMap<String, i8>>);

impl Preferences {
    // 排序按「方案:输入码」保存。跨方案的精确屏蔽独立存一行，兼容旧备份。
    pub const BLOCKED: &str = "blocked";

    pub fn entries(&self) -> impl Iterator<Item = (&str, &str, i8)> {
        self.0.iter().flat_map(|(scope, words)| {
            words
                .iter()
                .map(move |(word, value)| (scope.as_str(), word.as_str(), *value))
        })
    }

    pub fn blocked(&self, word: &str) -> bool {
        self.0
            .get(Self::BLOCKED)
            .is_some_and(|words| words.contains_key(word))
    }

    /// 仅当指定条目还没有变化时才解除或恢复，避免撤销覆盖后来的操作。
    pub fn change(&mut self, scope: &str, word: &str, from: i8, to: i8) -> bool {
        if word.trim().is_empty()
            || word.chars().any(char::is_control)
            || (!scope.contains(':') && scope != Self::BLOCKED)
            || (scope == Self::BLOCKED && ![0, -2].contains(&to))
            || (scope != Self::BLOCKED && !(-1..=1).contains(&to))
            || from == to
        {
            return false;
        }
        let row = self.0.get(scope);
        if row.and_then(|r| r.get(word)).copied().unwrap_or_default() != from
            || (to == 1 && row.is_some_and(|r| r.values().any(|v| *v == 1)))
        {
            return false;
        }
        let row = self.0.entry(scope.to_owned()).or_default();
        if to == 0 {
            row.remove(word);
            if row.is_empty() {
                self.0.remove(scope);
            }
        } else {
            row.insert(word.to_owned(), to);
        }
        true
    }

    pub fn filter(&self, engine: &Engine, items: &mut Vec<Candidate>) {
        if self.0.contains_key(Self::BLOCKED) {
            items.retain(|c| {
                matches!(c.kind, CandidateKind::Custom(_))
                    || engine.is_contact(&c.text)
                    || !self.blocked(&c.text)
            });
        }
    }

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
