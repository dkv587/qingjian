//! 附加词库挑选：按开关和版本选择随包、下载与自定义目录中的同名词库。

use std::collections::{HashMap, HashSet};
use std::path::{Path, PathBuf};

use crate::{BASE_DICTIONARY, GENERAL_DICTIONARY, dictionary_version, is_newer_version};

/// 经开关、版本择新与去重后最终决定挂载的一本附加词库。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SelectedDictionary {
    /// 词库文件名主干（去扩展名）。
    pub id: String,

    /// 最终挂载的文件路径。
    pub path: PathBuf,

    /// 是否作为补充词库（低于主词库一档，对应 `general`）。
    pub secondary: bool,

    // 仅保留被替换的已启用副本，打开首选文件失败时按相反顺序回退。
    replaced: Vec<PathBuf>,
}

impl SelectedDictionary {
    fn replace(&mut self, path: PathBuf) {
        self.replaced.push(std::mem::replace(&mut self.path, path));
    }

    /// 按优先级提供同名文件，调用方只加载首个可用的副本。
    pub fn paths(&self) -> impl Iterator<Item = &Path> {
        std::iter::once(&self.path)
            .chain(self.replaced.iter().rev())
            .map(PathBuf::as_path)
    }
}

/// 从随包、下载、自定义三类目录中挑出最终要挂载的附加词库：
/// - `bundled`：跳过 `base`；`general` 按 `is_enabled`，其余领域词库按 `is_domain_enabled`，未开启的记入禁用集。
/// - `downloads`：跳过 `base`、跳过随包已禁用或显式关闭的词库；与随包或前序下载副本同名时，仅当 `.qj` 元数据版本严格更新时替换。
/// - `custom`（用户自行导入）：仅受 `is_enabled` 控制，不因文件名与随包同名或无版本号被跳过；
///   统一覆盖同名的随包或下载副本，并保留 `secondary = (id == GENERAL_DICTIONARY)`。
pub fn select_extra_dictionaries(
    bundled: Vec<(String, PathBuf)>,
    downloads: Vec<(String, PathBuf)>,
    custom: Vec<(String, PathBuf)>,
    is_enabled: impl Fn(&str) -> bool,
    is_domain_enabled: impl Fn(&str) -> bool,
) -> Vec<SelectedDictionary> {
    let mut selected: Vec<SelectedDictionary> = Vec::new();
    let mut positions: HashMap<String, usize> = HashMap::new();
    let mut bundled_disabled: HashSet<String> = HashSet::new();

    for (id, path) in bundled {
        if id == BASE_DICTIONARY {
            continue;
        }
        let enabled = if id == GENERAL_DICTIONARY {
            is_enabled(&id)
        } else {
            is_domain_enabled(&id)
        };
        if !enabled {
            tracing::debug!(name = %id, "bundled dictionary off, skipped");
            bundled_disabled.insert(id);
            continue;
        }
        let index = selected.len();
        positions.insert(id.clone(), index);
        let secondary = id == GENERAL_DICTIONARY;
        selected.push(SelectedDictionary {
            id,
            path,
            secondary,
            replaced: Vec::new(),
        });
    }

    for (id, path) in downloads {
        if id == BASE_DICTIONARY {
            tracing::info!(
                file = %path.display(),
                "bundled base dictionary already loaded, skipping downloaded base copy"
            );
            continue;
        }
        if bundled_disabled.contains(&id) || !is_enabled(&id) {
            tracing::debug!(name = %id, file = %path.display(), "downloaded dictionary disabled, skipped");
            continue;
        }
        if let Some(&index) = positions.get(&id) {
            let current_path = &selected[index].path;
            let current_version = dictionary_version(current_path).unwrap_or_default();
            let candidate_version = dictionary_version(&path).unwrap_or_default();
            if is_newer_version(&candidate_version, &current_version) {
                tracing::info!(
                    name = %id,
                    old = %current_path.display(),
                    old_version = %current_version,
                    new = %path.display(),
                    new_version = %candidate_version,
                    "downloaded dictionary is newer, replacing previous copy"
                );
                selected[index].replace(path);
            } else {
                tracing::debug!(
                    name = %id,
                    kept = %current_path.display(),
                    kept_version = %current_version,
                    skipped = %path.display(),
                    skipped_version = %candidate_version,
                    "existing dictionary is not older than downloaded copy, skipped"
                );
            }
            continue;
        }
        let index = selected.len();
        positions.insert(id.clone(), index);
        let secondary = id == GENERAL_DICTIONARY;
        selected.push(SelectedDictionary {
            id,
            path,
            secondary,
            replaced: Vec::new(),
        });
    }

    for (id, path) in custom {
        if !is_enabled(&id) {
            tracing::debug!(name = %id, file = %path.display(), "custom dictionary disabled, skipped");
            continue;
        }
        let secondary = id == GENERAL_DICTIONARY;
        if let Some(&index) = positions.get(&id) {
            tracing::info!(
                name = %id,
                replaced = %selected[index].path.display(),
                custom = %path.display(),
                "custom dictionary overrides duplicate copy"
            );
            selected[index].replace(path);
            continue;
        }
        let index = selected.len();
        positions.insert(id.clone(), index);
        selected.push(SelectedDictionary {
            id,
            path,
            secondary,
            replaced: Vec::new(),
        });
    }

    selected
}

#[cfg(test)]
mod tests;
