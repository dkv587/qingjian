//! 只枚举一次漏按或重复，不根据标准答案限制修改位置。记录误触发以免把正常输入改坏。
use qingjian_core::nine_key::repair::scored;

use qingjian_core::Engine;
use qingjian_core::sentence::SpanCache;

use super::full_paths;

fn suggest(engine: &Engine, keys: &str, cache: &mut SpanCache) -> Vec<String> {
    scored(engine, keys, cache, || false)
        .into_iter()
        .map(|(_, word)| word)
        .collect()
}

// 已有原串完整切法、末音仍在输入或短串时保留原候选。对照漏键、连按、正常前缀和简拼。
fn allowed(keys: &str) -> bool {
    if keys.len() < 10 {
        return false;
    }
    let (lattice, tail) =
        qingjian_core::nine_key::lattice(keys, qingjian_core::nine_key::Keypad::Nine);
    !tail.is_empty() || !lattice.has_complete_path()
}

pub(super) fn evaluate(engine: &Engine, margin: bool) {
    let mut cache = SpanCache::default();
    println!("goal\tmode\tkeys\tsuggested\trank\tms");
    for line in super::CASES.lines() {
        let (pinyin, goal) = line.split_once('\t').unwrap();
        let keys = super::codes(pinyin);
        let mut check = |tag: &str, text: &str| {
            let t = std::time::Instant::now();
            // 保留可解释为末尾没打完的前缀，只比较完整路径之间的分差。
            let results = if allowed(text) {
                suggest(engine, text, &mut cache)
            } else if margin
                && text.len() >= 10
                && let Some(original) = full_paths(engine, text, &mut cache).first()
            {
                scored(engine, text, &mut cache, || false)
                    .into_iter()
                    .filter(|(score, _)| *score > original.score + 6.0)
                    .map(|(_, text)| text)
                    .collect()
            } else {
                Vec::new()
            };
            let ms = t.elapsed().as_secs_f64() * 1000.0;
            println!(
                "{goal}\t{tag}\t{text}\t{}\t{}\t{ms:.3}",
                results.join("|"),
                super::rank(&results, goal)
            );
        };
        check("clean", &keys);
        // 用前半全拼、后半首字母的混输样本检查正常简拼是否误触发。
        if let Some(first) = full_paths(engine, &keys, &mut SpanCache::default()).first() {
            let mid = first.syllables.len() / 2;
            let mut mixed = first.syllables[..mid].concat();
            for syllable in &first.syllables[mid..] {
                mixed.push(syllable.chars().next().unwrap());
            }
            check("mixed", &super::codes(&mixed));
        }
        for end in 10..keys.len() {
            check("prefix", &keys[..end]);
        }
        errors(&keys, check);
    }
}

fn errors(keys: &str, mut check: impl FnMut(&str, &str)) {
    for at in [keys.len() / 3, keys.len() / 2, 2 * keys.len() / 3] {
        let mut missing = keys.to_owned();
        let digit = missing.remove(at);
        let mut extra = keys.to_owned();
        extra.insert(at, digit);
        check("missing", &missing);
        check("duplicate", &extra);
    }
}

// 手动查找不在打字时触发。同一批错码逐个和当前 Android 候选比较。
pub(super) fn manual(engine: &Engine) {
    let mut cache = SpanCache::default();
    let user = std::env::temp_dir().join(format!("qingjian-nine-manual-{}", std::process::id()));
    std::fs::create_dir(&user).unwrap();
    let mut session = super::android_session(&user);
    println!("goal\tmode\tkeys\tbase_rank\tsuggested\trank\tms");
    for line in super::CASES.lines() {
        let (pinyin, goal) = line.split_once('\t').unwrap();
        let keys = super::codes(pinyin);
        errors(&keys, |tag, text| {
            let base = super::mobile(&mut session, text);
            let t = std::time::Instant::now();
            let results = suggest(engine, text, &mut cache);
            let ms = t.elapsed().as_secs_f64() * 1000.0;
            println!(
                "{goal}\t{tag}\t{text}\t{}\t{}\t{}\t{ms:.3}",
                super::rank(&base, goal),
                results.join("|"),
                super::rank(&results, goal)
            );
        });
    }
    drop(session);
    std::fs::remove_dir_all(user).unwrap();
}

#[cfg(test)]
mod tests {
    use super::{allowed, errors};
    use crate::{CASES, codes};
    use qingjian_core::nine_key::repair::edits;
    use std::collections::HashSet;

    #[test]
    fn every_injected_error_can_be_reversed_without_looking_at_the_answer() {
        let mut inputs = HashSet::new();
        let mut modified = HashSet::new();
        for row in CASES.lines() {
            let (pinyin, goal) = row.split_once('\t').unwrap();
            assert!(!goal.is_empty() && pinyin.bytes().all(|b| b.is_ascii_lowercase()));
            let original = codes(pinyin);
            assert!(inputs.insert(original.clone()));
            errors(&original, |_, variant| {
                assert!(modified.insert(variant.to_owned()));
                assert!(edits(variant).contains(&original));
            });
        }
        assert_eq!(modified.len(), inputs.len() * 6);
    }

    #[test]
    fn conservative_gate_preserves_complete_spelling_and_unfinished_prefixes() {
        for row in CASES.lines() {
            let (letters, _) = row.split_once('\t').unwrap();
            let keys = codes(letters);
            for end in 1..=keys.len() {
                assert!(!allowed(&keys[..end]), "{letters} at {end}");
            }
        }
    }
}
