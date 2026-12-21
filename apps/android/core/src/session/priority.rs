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
        if self
            .candidates
            .items
            .get(index)
            .is_some_and(|word| next.set(&self.engine, word, value))
        {
            let tmp = self.user_dir.join("candidate-priorities.tmp");
            let save = || -> std::io::Result<()> {
                fs::create_dir_all(&self.user_dir)?;
                fs::write(&tmp, serde_json::to_vec(&next)?)?;
                fs::rename(&tmp, self.user_dir.join(FILE))
            };
            match save() {
                Ok(()) => self.priorities = next,
                Err(error) => tracing::warn!(%error, "cannot save candidate priorities"),
            }
        }
        self.refresh(String::new())
    }
}
