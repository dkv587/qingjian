//! 九键触屏错码对照。只改实验里的搜索范围，每个请求与手机一样使用独立格子缓存。
use std::collections::BTreeSet;
use std::time::Instant;

use qingjian_core::Engine;
use qingjian_core::nine_key::repair::{edits, eligible, full_paths, scored};
use qingjian_core::sentence::SpanCache;

use crate::{CASES, codes, rank};

const EXTRA: &str = include_str!("extra.tsv");

// 数字 1 为分词键。只允许共边的字母键，3 和 4、6 和 7 不跨行相邻。
fn neighbors(key: u8) -> impl Iterator<Item = u8> {
    (b'2'..=b'9').filter(move |other| {
        let (a, b) = (key - b'1', other - b'1');
        (a / 3).abs_diff(b / 3) + (a % 3).abs_diff(b % 3) == 1
    })
}

fn variants(keys: &str) -> BTreeSet<String> {
    let mut set = BTreeSet::new();
    if !eligible(keys) {
        return set;
    }
    let mut buf = keys.as_bytes().to_vec();
    for i in 0..buf.len() {
        let key = buf[i];
        for other in neighbors(key) {
            buf[i] = other;
            set.insert(String::from_utf8(buf.clone()).unwrap());
        }
        buf[i] = key;
        if i > 0 && buf[i - 1] != key {
            buf.swap(i - 1, i);
            set.insert(String::from_utf8(buf.clone()).unwrap());
            buf.swap(i - 1, i);
        }
    }
    set
}

// 只用于造题。旧集保持原来的漏按、连按位置，新增集特意覆盖首尾。
// 换序遇到重复数字时取最近尚未使用的有效边界。
pub(super) fn examples(keys: &str, seed: usize, extra: bool) -> Vec<(&'static str, String)> {
    let n = keys.len();
    let at = if extra {
        [0, n / 2, n - 1]
    } else {
        [n / 3, n / 2, n * 2 / 3]
    };
    let mut out = Vec::new();
    let mut boundaries: Vec<_> = keys
        .as_bytes()
        .windows(2)
        .enumerate()
        .filter_map(|(i, w)| (w[0] != w[1]).then_some(i))
        .collect();
    for (offset, i) in at.into_iter().enumerate() {
        let mut shortened = keys.to_owned();
        let key = shortened.remove(i);
        let mut repeated = keys.to_owned();
        repeated.insert(i, key);
        out.push(("missing", shortened));
        out.push(("duplicate", repeated));

        let mut changed = keys.as_bytes().to_vec();
        let options: Vec<_> = neighbors(changed[i]).collect();
        changed[i] = options[(seed + offset) % options.len()];
        out.push(("neighbor", String::from_utf8(changed).unwrap()));
        if let Some(j) = boundaries.iter().copied().min_by_key(|j| j.abs_diff(i)) {
            boundaries.retain(|&k| k != j);
            let mut swapped = keys.as_bytes().to_vec();
            swapped.swap(j, j + 1);
            out.push(("swap", String::from_utf8(swapped).unwrap()));
        }
    }
    let mut seen = BTreeSet::new();
    out.retain(|(_, text)| seen.insert(text.clone()));
    out
}

type Suggestions = Vec<(f64, String)>;

fn best(mut scores: Suggestions, limit: usize) -> Suggestions {
    scores.sort_by(|a, b| b.0.total_cmp(&a.0));
    let mut seen = BTreeSet::new();
    scores
        .into_iter()
        .filter(|(_, text)| seen.insert(text.clone()))
        .take(limit)
        .collect()
}

// 第一条仍由旧规则决定。其余位置依分数排序，翻页后仍能找回旧的二、三名。
fn pages(base: &[(f64, String)], mut added: Suggestions) -> Suggestions {
    added.retain(|(_, word)| !base.iter().any(|(_, old)| old == word));
    let mut rows = base.to_vec();
    rows.extend(best(added, 6 - base.len()));
    let fixed = usize::from(!base.is_empty());
    rows[fixed..].sort_by(|a, b| b.0.total_cmp(&a.0));
    rows
}

fn texts(items: &[(f64, String)]) -> Vec<String> {
    items.iter().map(|(_, text)| text.clone()).collect()
}

fn compare(engine: &Engine, group: &str, mode: &str, keys: &str, goal: &str) {
    let start = Instant::now();
    let current = scored(engine, keys, &mut SpanCache::default(), || false);
    let base_ms = start.elapsed().as_secs_f64() * 1000.;

    // 实验独立从空缓存开始，原改法和新改法各搜一遍，第二至第五条路径已由同一次搜索算出。
    let start = Instant::now();
    let mut cache = SpanCache::default();
    let mut old = Vec::new();
    let mut added = Vec::new();
    let mut alternate = Vec::new();
    for (variants, primary) in [(edits(keys), &mut old), (variants(keys), &mut added)] {
        for variant in variants {
            let mut paths = full_paths(engine, &variant, &mut cache).into_iter();
            if let Some(path) = paths.next() {
                primary.push((path.score, path.text));
                alternate.extend(paths.map(|p| (p.score, p.text)));
            }
        }
    }
    let old = best(old, 3);
    let mut extra = added.clone();
    extra.extend(alternate);
    let paged = pages(&old, extra);
    let total_ms = start.elapsed().as_secs_f64() * 1000.;
    assert_eq!(current, old, "baseline changed at {keys}");

    let base = texts(&old);
    let mut all = old;
    all.extend(added.clone());
    let combined = texts(&best(all, 3));
    added.retain(|(_, word)| !base.contains(word));
    let more = texts(&best(added, 3));
    let mut rows = texts(&paged);
    assert!(base.iter().all(|text| rows.contains(text)));
    assert!(base.is_empty() || base.first() == rows.first());
    let pinned_rank = rank(&rows, goal);
    // 只在纠错面板里调换前两项，首屏集合不变。仅允许得分最高的主路径超越旧首项。
    if rows.first() != combined.first() && rows.get(1) == combined.first() && rows.len() >= 2 {
        rows.swap(0, 1);
    }
    // 实验算法保留作独立对照，逐条核对产品最终返回的文字与顺序。
    assert_eq!(
        rows,
        qingjian_core::nine_key::repair::suggest(engine, keys, || false),
        "{mode} {keys}"
    );
    println!(
        "{group}\t{mode}\t{goal}\t{keys}\t{}\t{}\t{}\t{}\t{}\t{}\t{base_ms:.3}\t{total_ms:.3}\t{}\t{}\t{pinned_rank}",
        rank(&base, goal),
        rank(&combined, goal),
        rank(&more, goal),
        base.join("|"),
        combined.join("|"),
        more.join("|"),
        rank(&rows, goal),
        rows.join("|")
    );
}

pub(super) fn run(engine: &Engine) {
    println!(
        "group\tmode\tgoal\tkeys\told_rank\tcombined_rank\tmore_rank\told\tcombined\tmore\told_ms\ttotal_ms\tpaged_rank\tpaged\tpinned_rank"
    );
    for (group, data) in [("original", CASES), ("extra", EXTRA)] {
        for (i, line) in data.lines().enumerate() {
            let (letters, goal) = line.split_once('\t').unwrap();
            for (mode, keys) in examples(&codes(letters), i, group == "extra") {
                compare(engine, group, mode, &keys, goal);
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn two_pages_keep_original_results_and_remove_duplicates() {
        let original = vec![(3., "甲".into()), (2., "乙".into()), (1., "丙".into())];
        let added = vec![
            (7., "乙".into()),
            (6., "丁".into()),
            (5., "丁".into()),
            (4., "戊".into()),
            (3., "己".into()),
            (2., "庚".into()),
        ];
        assert_eq!(
            texts(&pages(&original, added.clone())),
            ["甲", "丁", "戊", "己", "乙", "丙"]
        );
        assert_eq!(texts(&pages(&[], added)), ["乙", "丁", "戊", "己", "庚"]);
        assert!(pages(&[], vec![]).is_empty());
    }

    #[test]
    fn physical_layout() {
        assert_eq!(neighbors(b'2').collect::<Vec<_>>(), b"35");
        assert_eq!(neighbors(b'5').collect::<Vec<_>>(), b"2468");
        assert_eq!(neighbors(b'6').collect::<Vec<_>>(), b"359");
        assert!(variants("64'2").is_empty());
        assert!(!variants("66").contains("66"));
        assert!(variants("26").contains("62"));
    }

    #[test]
    fn all_errors_reversible_and_unique() {
        let mut clean = BTreeSet::new();
        let mut errors = BTreeSet::new();
        for (group, data) in crate::GROUPS {
            for (i, line) in data.lines().enumerate() {
                let (letters, goal) = line.split_once('\t').unwrap();
                assert!(!goal.is_empty() && letters.bytes().all(|c| c.is_ascii_lowercase()));
                let original = codes(letters);
                assert!(clean.insert(original.clone()));
                let cases = examples(&original, i, group != "original");
                assert_eq!(cases.len(), 12);
                for (mode, keys) in cases {
                    assert!(errors.insert(keys.clone()), "{keys} {goal}");
                    let recovered = match mode {
                        "neighbor" | "swap" => variants(&keys),
                        _ => edits(&keys),
                    };
                    assert!(recovered.contains(&original), "{keys} {goal}");
                }
            }
        }
        assert_eq!(clean.len(), 144);
        assert_eq!(errors.len(), 1728);
        assert!(errors.is_disjoint(&clean));
    }
}
