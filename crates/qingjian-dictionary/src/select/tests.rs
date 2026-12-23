//! 同名词库、版本选择与自定义词库优先级。
use super::*;
use crate::Dictionary;

fn write_versioned_qj(path: &std::path::Path, line: &str, version: &str) {
    let dict = Dictionary::parse(line).unwrap();
    let meta = qingjian_format::Metadata {
        name: path.file_stem().unwrap().to_str().unwrap().to_owned(),
        version: version.to_owned(),
        ..Default::default()
    };
    dict.write_qj(path, &meta).unwrap();
}

#[test]
fn custom_general_keeps_secondary_and_deduplicates_with_bundled_and_downloads() {
    let root = std::env::temp_dir().join(format!(
        "qingjian-select-custom-general-{}",
        std::process::id()
    ));
    let _ = std::fs::remove_dir_all(&root);
    let (bundled, downloads, custom) = (
        root.join("bundled"),
        root.join("downloads"),
        root.join("custom"),
    );
    for d in [&bundled, &downloads, &custom] {
        std::fs::create_dir_all(d).unwrap();
    }
    let bundled_general = bundled.join(format!("{GENERAL_DICTIONARY}.qj"));
    let custom_general = custom.join(format!("{GENERAL_DICTIONARY}.qj"));
    let dl_law = downloads.join("law.qj");
    let custom_law = custom.join("law.tsv");
    write_versioned_qj(
        &bundled_general,
        "随包通用\tsui bao tong yong\t10\n",
        "1.0.1",
    );
    write_versioned_qj(
        &custom_general,
        "自定义通用\tzi ding yi tong yong\t10\n",
        "1.0.0",
    );
    write_versioned_qj(&dl_law, "下载法律\txia zai fa lv\t10\n", "1.0.1");
    std::fs::write(&custom_law, "自定义法律\tzi ding yi fa lv\t10\n").unwrap();

    let selected = select_extra_dictionaries(
        vec![(GENERAL_DICTIONARY.into(), bundled_general)],
        vec![("law".into(), dl_law)],
        vec![
            (GENERAL_DICTIONARY.into(), custom_general.clone()),
            ("law".into(), custom_law.clone()),
        ],
        |_| true,
        |_| false,
    );
    assert_eq!(
        selected.len(),
        2,
        "custom 同名 general 和 downloads 词库应去重不双挂"
    );
    let general = selected
        .iter()
        .find(|d| d.id == GENERAL_DICTIONARY)
        .unwrap();
    assert_eq!(general.path, custom_general);
    assert!(general.secondary, "custom/general.qj 仍必须标为补充词库");
    let law = selected.iter().find(|d| d.id == "law").unwrap();
    assert_eq!(law.path, custom_law);
    assert!(!law.secondary);

    let _ = std::fs::remove_dir_all(&root);
}

#[test]
fn custom_overrides_same_name_bundled_domain_only() {
    let root = std::env::temp_dir().join(format!(
        "qingjian-select-custom-bundled-only-{}",
        std::process::id()
    ));
    let _ = std::fs::remove_dir_all(&root);
    let (bundled, custom) = (root.join("bundled"), root.join("custom"));
    std::fs::create_dir_all(&bundled).unwrap();
    std::fs::create_dir_all(&custom).unwrap();

    let bundled_idioms = bundled.join("idioms.qj");
    let custom_idioms = custom.join("idioms.tsv");
    write_versioned_qj(&bundled_idioms, "随包成语\tsui bao cheng yu\t10\n", "1.0.1");
    std::fs::write(&custom_idioms, "自建成语\tzi jian cheng yu\t10\n").unwrap();

    let selected = select_extra_dictionaries(
        vec![("idioms".into(), bundled_idioms)],
        Vec::new(),
        vec![("idioms".into(), custom_idioms.clone())],
        |_| true,
        |_| true,
    );
    assert_eq!(selected.len(), 1, "同名 custom 应覆盖随包领域词库而不双挂");
    assert_eq!(selected[0].path, custom_idioms);
    assert!(!selected[0].secondary);

    let _ = std::fs::remove_dir_all(&root);
}

#[test]
fn custom_overrides_bundled_domain_with_newer_download() {
    let root = std::env::temp_dir().join(format!(
        "qingjian-select-custom-newer-dl-{}",
        std::process::id()
    ));
    let _ = std::fs::remove_dir_all(&root);
    let (bundled, downloads, custom) = (
        root.join("bundled"),
        root.join("downloads"),
        root.join("custom"),
    );
    for d in [&bundled, &downloads, &custom] {
        std::fs::create_dir_all(d).unwrap();
    }
    let bundled_idioms = bundled.join("idioms.qj");
    let dl_idioms = downloads.join("idioms.qj");
    let custom_idioms = custom.join("idioms.tsv");
    write_versioned_qj(&bundled_idioms, "随包成语\tsui bao cheng yu\t10\n", "1.0.0");
    write_versioned_qj(&dl_idioms, "下载成语\txia zai cheng yu\t10\n", "1.0.2");
    std::fs::write(&custom_idioms, "自建成语\tzi jian cheng yu\t10\n").unwrap();

    let selected = select_extra_dictionaries(
        vec![("idioms".into(), bundled_idioms)],
        vec![("idioms".into(), dl_idioms)],
        vec![("idioms".into(), custom_idioms.clone())],
        |_| true,
        |_| true,
    );
    assert_eq!(
        selected.len(),
        1,
        "有更新下载版时同名 custom 仍应只挂用户副本"
    );
    assert_eq!(selected[0].path, custom_idioms);

    let _ = std::fs::remove_dir_all(&root);
}

#[test]
fn custom_overrides_bundled_domain_with_non_newer_download() {
    let root = std::env::temp_dir().join(format!(
        "qingjian-select-custom-older-dl-{}",
        std::process::id()
    ));
    let _ = std::fs::remove_dir_all(&root);
    let (bundled, downloads, custom) = (
        root.join("bundled"),
        root.join("downloads"),
        root.join("custom"),
    );
    for d in [&bundled, &downloads, &custom] {
        std::fs::create_dir_all(d).unwrap();
    }
    let bundled_idioms = bundled.join("idioms.qj");
    let dl_idioms = downloads.join("idioms.qj");
    let custom_idioms = custom.join("idioms.tsv");
    write_versioned_qj(&bundled_idioms, "随包成语\tsui bao cheng yu\t10\n", "1.0.2");
    write_versioned_qj(
        &dl_idioms,
        "旧下载成语\tjiu xia zai cheng yu\t10\n",
        "1.0.1",
    );
    std::fs::write(&custom_idioms, "自建成语\tzi jian cheng yu\t10\n").unwrap();

    let selected = select_extra_dictionaries(
        vec![("idioms".into(), bundled_idioms)],
        vec![("idioms".into(), dl_idioms)],
        vec![("idioms".into(), custom_idioms.clone())],
        |_| true,
        |_| true,
    );
    assert_eq!(
        selected.len(),
        1,
        "下载版不比随包新时，同名 custom 同样应覆盖随包副本而不双挂"
    );
    assert_eq!(selected[0].path, custom_idioms);

    let _ = std::fs::remove_dir_all(&root);
}
