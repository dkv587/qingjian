//! 只在用户明确调整排序时写入，替换成功后再切换内存中的顺序。
use std::{fs, path::Path};

use super::Session;
use crate::frame::Frame;
use qingjian_core::candidate::Preferences;

const FILE: &str = "candidate-priorities.json";

impl Session {
    pub(super) fn load_priorities(dir: &Path) -> Preferences {
        fs::read(dir.join(FILE))
            .ok()
            .and_then(|data| serde_json::from_slice(&data).ok())
            .unwrap_or_default()
    }

    pub fn set_priority(&mut self, index: usize, value: i8) -> Frame {
        let mut next = self.priorities.clone();
        let changed = self
            .candidates
            .items
            .get(index)
            .is_some_and(|word| next.set(&self.engine, word, value));
        if changed && save(&self.user_dir, &next) {
            self.priorities = next;
            self.refresh(String::new())
        } else {
            let mut frame = self.frame(String::new());
            frame.notice = "habit.failed".into();
            frame
        }
    }

    pub fn block_candidate(&mut self, index: usize) -> Frame {
        let mut next = self.priorities.clone();
        let eligible = self.candidates.items.get(index).filter(|c| {
            !self.engine.is_private() && !self.engine.is_contact(&c.text) && c.kind.forgettable()
        });
        let ok = eligible.is_some_and(|c| next.change(Preferences::BLOCKED, &c.text, 0, -2))
            && save(&self.user_dir, &next);
        if ok {
            self.priorities = next;
        }
        let mut frame = self.refresh(String::new());
        frame.notice = if ok { "habit.blocked" } else { "habit.failed" }.into();
        frame
    }
}

pub(super) fn save(dir: &Path, preferences: &Preferences) -> bool {
    let write = || -> std::io::Result<()> {
        fs::create_dir_all(dir)?;
        qingjian_core::storage::write_atomic(&dir.join(FILE), |file| {
            serde_json::to_writer(file, preferences).map_err(std::io::Error::other)
        })
    };
    write()
        .inspect_err(|error| tracing::warn!(%error, "cannot save candidate preferences"))
        .is_ok()
}
