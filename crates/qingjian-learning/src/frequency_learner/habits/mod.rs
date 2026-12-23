//! 按词管理个人学习记录。删除和撤销都只操作目标条目。
#[cfg(test)]
mod tests;
mod undo;
pub use undo::HabitUndo;

use super::{FrequencyLearner, RAW_MARK};
use qingjian_core::Learner;
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "lowercase")]
pub enum Habit {
    Word {
        word: String,
        code: String,
    },
    Code {
        word: String,
        code: String,
        scheme: String,
    },
    Chosen {
        word: String,
    },
    English {
        word: String,
    },
    Typo {
        code: String,
        word: String,
    },
}

impl FrequencyLearner {
    /// 只从个人造词表选取，普通输入统计、通讯录和还在观察期的自动词都不参与。
    pub fn dictation_words(&self, allowed: impl Fn(&str) -> bool) -> String {
        let mut words: Vec<_> = self
            .words
            .keys()
            .filter(|w| {
                qingjian_core::voice::eligible_dictation_word(w)
                    && !self.provisional(w)
                    && allowed(w)
            })
            .map(|word| (std::cmp::Reverse(self.weight(word)), word.as_str()))
            .collect();
        if words.len() > 256 {
            words.select_nth_unstable(256);
            words.truncate(256);
        }
        words
            .into_iter()
            .map(|(_, word)| word)
            .collect::<Vec<_>>()
            .join("\n")
    }

    /// 同一词可能按全拼、简拼、读音分开记过。按词汇总时避免重复计次。
    pub fn habits(&self) -> Vec<(Habit, u32)> {
        let mut counts: BTreeMap<&str, u32> = self
            .counts
            .iter()
            .map(|(word, decay)| (word.as_str(), decay.count))
            .collect();
        for row in self.choices.values() {
            for (word, count) in row {
                if word != RAW_MARK {
                    counts
                        .entry(word)
                        .and_modify(|n| *n = (*n).max(*count))
                        .or_insert(*count);
                }
            }
        }
        let mut entries = Vec::new();
        for (word, code) in &self.words {
            entries.push((
                Habit::Word {
                    word: word.clone(),
                    code: code.clone(),
                },
                counts.remove(word.as_str()).unwrap_or(0),
            ));
        }
        for ((scheme, word), code) in self.code_words.iter() {
            entries.push((
                Habit::Code {
                    scheme: scheme.clone(),
                    word: word.clone(),
                    code: code.clone(),
                },
                0,
            ));
        }
        for (word, entry) in self.english.values() {
            counts.remove(word.as_str());
            entries.push((Habit::English { word: word.clone() }, entry.count));
        }
        for (word, count) in counts {
            entries.push((
                Habit::Chosen {
                    word: word.to_owned(),
                },
                count,
            ));
        }
        for (typed, row) in &self.typos {
            for (intended, entry) in row {
                entries.push((
                    Habit::Typo {
                        code: typed.clone(),
                        word: intended.clone(),
                    },
                    entry.count,
                ));
            }
        }
        entries
    }

    pub fn remove_habit(&mut self, habit: Habit) -> Option<HabitUndo> {
        let mut undo = HabitUndo {
            habit,
            automatic: false,
            count: None,
            english: None,
            choices: vec![],
            transitions: Default::default(),
        };
        match &undo.habit {
            Habit::Typo { code, word } => {
                let row = self.typos.get_mut(code)?;
                undo.count = Some(row.remove(word)?);
                if row.is_empty() {
                    self.typos.remove(code);
                }
                self.typos_dirty = true;
            }
            Habit::Code { scheme, word, code } => {
                if !self
                    .code_words
                    .iter()
                    .any(|((s, w), c)| s == scheme && w == word && c == code)
                {
                    return None;
                }
                self.code_words.remove(scheme, word);
            }
            Habit::Chosen { word } | Habit::Word { word, .. } | Habit::English { word } => {
                match &undo.habit {
                    Habit::Word { code, .. } if self.words.get(word) == Some(code) => {
                        undo.automatic = self.auto_words.remove(word);
                        self.words.remove(word);
                        self.words_dirty = true;
                        self.rebuild_words();
                    }
                    Habit::English { .. } => {
                        let key = word.to_ascii_lowercase();
                        let (spelling, count) = self.english.get(&key)?;
                        if spelling != word {
                            return None;
                        }
                        undo.english = Some(*count);
                        self.forget_english(word);
                    }
                    Habit::Chosen { .. } if !self.words.contains_key(word) && word != RAW_MARK => {}
                    _ => return None,
                }
                undo.count = self.counts.remove(word);
                self.dirty |= undo.count.is_some();
                self.choices.retain(|key, row| {
                    if let Some(count) = row.remove(word) {
                        undo.choices.push((key.clone(), count));
                    }
                    !row.is_empty()
                });
                self.choices_dirty |= !undo.choices.is_empty();
                if matches!(undo.habit, Habit::Chosen { .. })
                    && undo.count.is_none()
                    && undo.choices.is_empty()
                {
                    return None;
                }
                undo.transitions = self.ngram.snapshot_word(word);
                self.ngram_dirty |= self.ngram.forget_word(word) > 0;
            }
        }
        Some(undo)
    }

    pub fn restore_habit(&mut self, undo: HabitUndo) {
        match undo.habit {
            Habit::Typo { code, word } => {
                if let Some(count) = undo.count {
                    self.typos
                        .entry(code)
                        .or_default()
                        .entry(word)
                        .or_insert(count);
                    self.typos_dirty = true;
                }
            }
            Habit::Code { scheme, word, code } => {
                if !self
                    .code_words
                    .iter()
                    .any(|((s, w), _)| *s == scheme && *w == word)
                {
                    self.code_words.learn(&scheme, &word, &code);
                }
            }
            ref item => {
                let word = match item {
                    Habit::Word { word, code } => {
                        if !self.words.contains_key(word) {
                            if undo.automatic {
                                self.auto_words.insert(word.clone());
                            }
                            self.words.insert(word.clone(), code.clone());
                            self.words_dirty = true;
                        }
                        word
                    }
                    Habit::English { word } => {
                        if let Some(entry) = undo.english {
                            self.english
                                .entry(word.to_ascii_lowercase())
                                .or_insert((word.clone(), entry));
                            self.english_dirty = true;
                            self.rebuild_english();
                        }
                        word
                    }
                    Habit::Chosen { word } => word,
                    _ => unreachable!(),
                };
                if let Some(count) = undo.count {
                    self.counts.entry(word.clone()).or_insert(count);
                    self.dirty = true;
                }
                if matches!(item, Habit::Word { .. }) {
                    self.rebuild_words();
                }
                for (key, count) in undo.choices {
                    self.choices
                        .entry(key)
                        .or_default()
                        .entry(word.clone())
                        .or_insert(count);
                    self.choices_dirty = true;
                }
                if !undo.transitions.is_empty() {
                    self.ngram.restore_words([&undo.transitions]);
                    self.ngram_dirty = true;
                }
            }
        }
    }
}
