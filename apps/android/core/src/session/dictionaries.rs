//! 附加词库：设置里开着的随包领域词库与「我的词库」（导入的、词库页下载的）挂到 Engine 上，文件或开关变了才重挂。

use std::path::Path;
use std::time::SystemTime;

use qingjian_dictionary::{
    BASE_DICTIONARY, Dictionary, GENERAL_DICTIONARY, select_extra_dictionaries,
};

use super::Session;
use crate::options::InputOptions;
use crate::store::dictionaries::{domains_dir, downloaded_dir, files, imported_dir};

/// 挂着的一本：路径、修改时间、大小。同名重新导入时间与大小会变，据此重挂。
pub(super) type Mounted = (std::path::PathBuf, Option<SystemTime>, u64);

impl Session {
    /// 交设置时调：按开关列出该挂的文件，与上次挂的一样就不动；坏文件只记日志、跳过。
    pub(super) fn sync_dictionaries(&mut self, options: &InputOptions) {
        let enabled = |id: &str| !options.disabled_dictionaries.iter().any(|d| d == id);
        let domain_enabled = |id: &str| options.domains.iter().any(|d| d == id);
        let bundled = files(&domains_dir(&self.data_dir));
        let bundled_enabled = |id: &str| match id {
            BASE_DICTIONARY => false,
            GENERAL_DICTIONARY => enabled(id),
            _ => domain_enabled(id),
        };
        // 下载中心按发布名保存成语词库，随包文件沿用短名。先按原名检查下载开关。
        let mut downloads = files(&downloaded_dir(&self.user_dir));
        downloads.retain(|(id, _)| enabled(id));
        for (id, _) in &mut downloads {
            if id == "domain-idioms" {
                *id = "idioms".into();
            }
        }
        let custom = files(&imported_dir(&self.user_dir));
        // 同名时要读文件头比较版本。输入框切换期间，只检查文件状态及开关即可。
        let sources: Vec<_> = bundled
            .iter()
            .map(|(id, path)| (mounted(path.clone()), bundled_enabled(id)))
            .chain(
                downloads
                    .iter()
                    .chain(&custom)
                    .map(|(id, path)| (mounted(path.clone()), enabled(id))),
            )
            .collect();
        self.engine.set_blocked_words(options.blocked.clone());
        if sources == self.dictionary_sources {
            return;
        }
        self.repair_dictionaries = bundled
            .iter()
            .filter(|(id, _)| bundled_enabled(id))
            .map(|(_, path)| path.clone())
            .collect();
        let selected =
            select_extra_dictionaries(bundled, downloads, custom, enabled, domain_enabled);
        let loaded: Vec<Dictionary> = selected
            .iter()
            .filter_map(|item| {
                let mut dictionary = item.paths().find_map(open)?;
                dictionary.set_secondary(item.secondary);
                Some(dictionary)
            })
            .collect();
        tracing::info!(count = loaded.len(), "extra dictionaries loaded");
        self.engine.set_extra_dictionaries(loaded);
        self.dictionary_sources = sources;
    }
}

/// 文件现在的样子；文件不在时时间为 `None`、大小为 0。
pub(super) fn mounted(path: std::path::PathBuf) -> Mounted {
    let metadata = std::fs::metadata(&path).ok();
    let modified = metadata.as_ref().and_then(|m| m.modified().ok());
    let len = metadata.map_or(0, |m| m.len());
    (path, modified, len)
}

fn open(path: &Path) -> Option<Dictionary> {
    Dictionary::from_path(path)
        .inspect_err(
            |error| tracing::warn!(%error, file = %path.display(), "failed to load extra dictionary, skipping"),
        )
        .ok()
}

#[cfg(test)]
mod tests {
    use super::*;
    use qingjian_core::Engine;

    #[test]
    fn same_name_sources_keep_one_copy_without_changing_repair_or_blocked_words() {
        let root = std::env::temp_dir().join(format!("qj-mounted-{}", std::process::id()));
        let data = root.join("data");
        let user = root.join("user");
        let bundled = domains_dir(&data);
        let download = downloaded_dir(&user);
        let custom = imported_dir(&user);
        let dict = Dictionary::parse("你好\tni hao\t100\n").unwrap();
        for (dir, name, version) in [
            (&bundled, "general", "1.0.0"),
            (&bundled, "idioms", "1.0.1"),
            (&download, "base", "2.0.0"),
            (&download, "general", "1.1.0"),
            (&download, "domain-idioms", "1.0.0"),
            (&custom, "general", ""),
        ] {
            std::fs::create_dir_all(dir).unwrap();
            let meta = qingjian_format::Metadata {
                version: version.into(),
                ..Default::default()
            };
            dict.write_qj(&dir.join(format!("{name}.qj")), &meta)
                .unwrap();
        }
        let mut session = Session::new(Engine::new(dict), Default::default(), data, user);
        let mut options: InputOptions = serde_json::from_str(
            r#"{"full_width_punctuation":true,"english_in_chinese":true,"chinese_first":false,"domains":["idioms"]}"#
        ).unwrap();
        session.sync_dictionaries(&options);
        let versions = |session: &Session| {
            session
                .engine
                .extra_dictionaries()
                .iter()
                .map(|dict| dict.metadata().unwrap().version.clone())
                .collect::<Vec<_>>()
        };
        assert_eq!(versions(&session), ["", "1.0.1"]);
        assert!(session.engine.extra_dictionaries()[0].is_secondary());
        assert_eq!(
            session.repair_dictionaries,
            [bundled.join("general.qj"), bundled.join("idioms.qj")]
        );
        options.blocked = vec!["你好".into()];
        session.sync_dictionaries(&options);
        assert_eq!(session.engine.blocked_words(), ["你好"]);
        std::fs::remove_file(custom.join("general.qj")).unwrap();
        std::fs::write(custom.join("general.qj"), [0xff, 0xfe]).unwrap();
        session.sync_dictionaries(&options);
        assert_eq!(versions(&session), ["1.1.0", "1.0.1"]);
        assert!(session.engine.extra_dictionaries()[0].is_secondary());
        std::fs::remove_file(custom.join("general.qj")).unwrap();
        options.domains.clear();
        session.sync_dictionaries(&options);
        assert_eq!(versions(&session), ["1.1.0"]);
        assert_eq!(session.repair_dictionaries, [bundled.join("general.qj")]);
        options.disabled_dictionaries.push("general".into());
        session.sync_dictionaries(&options);
        assert!(versions(&session).is_empty() && session.repair_dictionaries.is_empty());
        std::fs::remove_dir_all(root).unwrap();
    }
}
