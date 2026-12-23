//! 九键整句和纠错共用一个可取消的查询。工作线程只重开随包的只读映射，不加载个人文件。
use std::path::{Path, PathBuf};
use std::sync::{Arc, Weak, mpsc};

use qingjian_core::nine_key::{Edits, Keypad, repair};
use qingjian_core::{CandidateKind, Engine, TraditionalVariant};
use qingjian_dictionary::{Dictionary, GENERAL_DICTIONARY};
use qingjian_lm::LanguageModelFiles;

use super::Session;
use crate::frame::Frame;

type SearchResult = (Vec<String>, Edits);

pub(super) struct Repair {
    keys: String,
    same_keys: bool,
    first: String,
    changes: Edits,
    receiver: mpsc::Receiver<SearchResult>,
    results: Vec<String>,
    // 离开面板、编辑、切输入框或销毁会话时，旧任务自动失效。
    _live: Arc<()>,
}

fn search(
    data: &Path,
    dictionaries: &[PathBuf],
    blocked: Vec<String>,
    keys: &str,
    preview: Option<(String, TraditionalVariant, Option<qingjian_core::Candidate>)>,
    live: Weak<()>,
) -> Option<SearchResult> {
    let cancelled = || live.strong_count() == 0;
    let model = LanguageModelFiles::find_lite(data)?.load().ok()?;
    let dict = Dictionary::from_path(data.join("dict.qj")).ok()?;
    let mut engine = Engine::new(dict).with_language_model(Box::new(model));
    let mut extras = Vec::new();
    for path in dictionaries {
        if cancelled() {
            return None;
        }
        if path.parent() == Some(data.join("dicts").as_path())
            && let Ok(mut dict) = Dictionary::from_path(path)
        {
            dict.set_secondary(path.file_stem().is_some_and(|s| s == GENERAL_DICTIONARY));
            extras.push(dict);
        }
    }
    engine.set_extra_dictionaries(extras);
    engine.set_blocked_words(blocked);
    Some(if let Some((first, variant, lead)) = preview {
        engine.set_traditional(variant);
        let (rows, mut changes) = repair::editable_alternatives(&engine, keys, &first, cancelled);
        if let Some(lead) = lead {
            changes.include_lead(&engine, &lead, cancelled);
        }
        (rows, changes)
    } else {
        (repair::suggest(&engine, keys, cancelled), Edits::default())
    })
}

impl Session {
    pub fn can_repair(&self) -> bool {
        let input = self.engine.composition();
        self.engine.is_nine_key()
            && self.engine.keypad() == Keypad::Nine
            && !self.engine.english_mode()
            && !self.engine.is_private()
            && self.kana.is_none()
            && input.cursor() == input.text().len()
            && repair::eligible(input.text())
            && self.engine.held_text().is_empty()
    }

    pub fn cancel_repair(&mut self) {
        self.repair = None;
    }

    pub fn start_repair(&mut self) -> bool {
        self.start_search(false)
    }

    pub fn start_alternatives(&mut self) -> bool {
        self.start_search(true)
    }

    fn start_search(&mut self, same_keys: bool) -> bool {
        self.cancel_repair();
        if !self.can_repair() {
            return false;
        }
        let keys = self.engine.composition().text().to_owned();
        let data = self.data_dir.clone();
        let dictionaries = self.repair_dictionaries.clone();
        let blocked = self.engine.blocked_words().to_vec();
        let (sender, receiver) = mpsc::channel();
        let live = Arc::new(());
        let token = Arc::downgrade(&live);
        let first = self
            .candidates
            .items
            .first()
            .filter(|c| {
                same_keys && matches!(c.kind, CandidateKind::Chinese | CandidateKind::Sentence)
            })
            .map(|c| c.text.clone())
            .unwrap_or_default();
        let preview = same_keys.then(|| {
            let lead = self
                .candidates
                .items
                .first()
                .and_then(|c| self.engine.editable_lead(c));
            (first.clone(), self.engine.traditional(), lead)
        });
        let job = Repair {
            first,
            changes: Edits::default(),
            keys: keys.clone(),
            same_keys,
            receiver,
            results: Vec::new(),
            _live: live,
        };
        let spawned = std::thread::Builder::new()
            .name("nine-repair".into())
            .spawn(move || {
                if let Some(results) = search(&data, &dictionaries, blocked, &keys, preview, token)
                {
                    let _ = sender.send(results);
                }
            });
        if spawned.is_err() {
            return false;
        }
        self.repair = Some(job);
        true
    }

    /// None 为仍在计算。只显示字形转换后的结果，原文留在会话里供点选。
    pub fn poll_repair(&mut self) -> Option<Vec<String>> {
        let Some(job) = self.repair.as_mut() else {
            return Some(Vec::new());
        };
        match job.receiver.try_recv() {
            Ok((results, changes)) => {
                job.changes = changes;
                // 繁体转换可能把不同原文显示成同一条。同步去重，保留点击时对应的原文。
                let mut shown = Vec::new();
                for raw in results {
                    let text = self.engine.repair_output(&raw);
                    if job.same_keys && self.candidates.items.iter().any(|c| c.text == text) {
                        continue;
                    }
                    if self.priorities.blocked(&text) {
                        continue;
                    }
                    if !shown.contains(&text)
                        && !self
                            .engine
                            .blocked_words()
                            .iter()
                            .any(|w| text.contains(w.as_str()))
                    {
                        shown.push(text);
                        job.results.push(raw);
                        if job.same_keys && shown.len() == 3 {
                            break;
                        }
                    }
                }
                return Some(shown);
            }
            Err(mpsc::TryRecvError::Empty) => return None,
            Err(mpsc::TryRecvError::Disconnected) => {}
        }
        Some(
            job.results
                .iter()
                .map(|s| self.engine.repair_output(s))
                .collect(),
        )
    }

    /// 换字项和备选句分开编号，界面只回传所选位置和下标。
    pub(crate) fn replacement_preview(&self) -> Option<(&str, Vec<Vec<String>>)> {
        let job = self.repair.as_ref()?;
        if job.changes.rows.is_empty() {
            return None;
        }
        let rows = job
            .changes
            .rows
            .iter()
            .map(|row| row.iter().map(|s| self.engine.repair_output(s)).collect())
            .collect();
        Some((&job.first, rows))
    }

    pub fn select_repair(&mut self, index: usize) -> Frame {
        self.choose_result(index, None)
    }

    pub fn select_replacements(&mut self, picks: &[i32]) -> Frame {
        self.choose_result(0, Some(picks))
    }

    fn choose_result(&mut self, index: usize, picks: Option<&[i32]>) -> Frame {
        if self.can_repair()
            && let Some(job) = self.repair.as_ref()
            && job.keys == self.engine.composition().text()
            && let Some(commit) = (match picks {
                Some(picks)
                    if job.same_keys
                        && self
                            .candidates
                            .items
                            .first()
                            .is_some_and(|c| c.text == job.first) =>
                {
                    job.changes.apply(&mut self.engine, &job.first, picks)
                }
                Some(_) => None,
                None => job
                    .results
                    .get(index)
                    .map(|text| job.changes.accept(&mut self.engine, text)),
            })
        {
            let keys = job.keys.clone();
            let mut frame = self.refresh(commit.clone());
            frame.retry_keys = keys;
            self.offer_follow_ups(&commit, &mut frame);
            return frame;
        }
        self.frame(String::new())
    }
}

#[cfg(test)]
mod tests;
