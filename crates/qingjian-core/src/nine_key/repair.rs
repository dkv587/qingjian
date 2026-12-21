//! 九键整句备选与手动纠错。只读词库与现有整句模型，不触及用户的组句、学习和候选排序。
use std::collections::BTreeSet;

use qingjian_dictionary::SyllablePattern;

use crate::Engine;
use crate::nine_key::{self, Keypad};
use crate::sentence::{
    Conversion, LanguageModel, LatticeEdge, NoLanguageModel, Personal, SearchInput, SpanCache,
    convert_lattice_paths,
};

/// 编辑次数随长度线性增加，限制一次请求的耗时与词图缓存。已选音节和显式分隔符不改。
pub fn eligible(keys: &str) -> bool {
    (2..=48).contains(&keys.len()) && keys.bytes().all(|key| matches!(key, b'2'..=b'9'))
}

/// 枚举一次漏按或连按的逆操作，相同的串只搜一次。
pub fn edits(keys: &str) -> BTreeSet<String> {
    let mut out = BTreeSet::new();
    if !eligible(keys) {
        return out;
    }
    for i in 0..=keys.len() {
        if i >= 2 && keys.as_bytes()[i - 2] == keys.as_bytes()[i - 1] {
            let mut shorter = keys.to_owned();
            shorter.remove(i - 1);
            out.insert(shorter);
        }
        for digit in '2'..='9' {
            let mut longer = keys.to_owned();
            longer.insert(i, digit);
            out.insert(longer);
        }
    }
    out
}

/// 漏按、连按基准，供离线评测使用。各取最优整句，跨改法按分数排序去重。
/// 仅用于用户主动查找，切勿混入正常查询。每种改法之间都能取消。
pub fn scored(
    engine: &Engine,
    keys: &str,
    cache: &mut SpanCache,
    cancelled: impl Fn() -> bool,
) -> Vec<(f64, String)> {
    let mut scores = Vec::new();
    for variant in edits(keys) {
        if cancelled() {
            return Vec::new();
        }
        if let Some(best) = full_paths(engine, &variant, cache).into_iter().next() {
            scores.push((best.score, best.text));
        }
    }
    scores.retain(|(_, word)| allowed(engine, word));
    best(scores, 3)
}

/// 九键上共边的字母键。1 是分词键，排除斜角和跨行的 3/4、6/7。
fn neighbors(key: u8) -> impl Iterator<Item = u8> {
    (b'2'..=b'9').filter(move |other| {
        let (a, b) = (key - b'1', other - b'1');
        (a / 3).abs_diff(b / 3) + (a % 3).abs_diff(b % 3) == 1
    })
}

fn touch_edits(keys: &str) -> BTreeSet<String> {
    let mut out = BTreeSet::new();
    if !eligible(keys) {
        return out;
    }
    let mut buf = keys.as_bytes().to_vec();
    for i in 0..buf.len() {
        let key = buf[i];
        for other in neighbors(key) {
            buf[i] = other;
            out.insert(String::from_utf8(buf.clone()).expect("ASCII keypad"));
        }
        buf[i] = key;
        if i > 0 && buf[i - 1] != key {
            buf.swap(i - 1, i);
            out.insert(String::from_utf8(buf.clone()).expect("ASCII keypad"));
            buf.swap(i - 1, i);
        }
    }
    out
}

type Scores = Vec<(f64, String)>;

fn allowed(engine: &Engine, word: &str) -> bool {
    !engine
        .blocked_words()
        .iter()
        .any(|w| word.contains(w.as_str()))
}

fn best(mut scores: Scores, limit: usize) -> Scores {
    scores.sort_by(|a, b| b.0.total_cmp(&a.0));
    let mut results = Vec::new();
    for (score, word) in scores {
        if !results.iter().any(|(_, text)| text == &word) {
            results.push((score, word));
        }
        if results.len() == limit {
            break;
        }
    }
    results
}

/// 仅供手动九键纠错。一次请求内共享词图缓存，翻页直接复用结果。
pub fn suggest(engine: &Engine, keys: &str, cancelled: impl Fn() -> bool) -> Vec<String> {
    let mut cache = SpanCache::default();
    let mut original = Vec::new();
    let mut touch = Vec::new();
    let mut alternate = Vec::new();
    for (changes, primary) in [
        (edits(keys), &mut original),
        (touch_edits(keys), &mut touch),
    ] {
        for variant in changes {
            if cancelled() {
                return Vec::new();
            }
            for (index, path) in full_paths(engine, &variant, &mut cache)
                .into_iter()
                .enumerate()
            {
                if !allowed(engine, &path.text) {
                    continue;
                }
                if index == 0 {
                    primary.push((path.score, path.text));
                } else {
                    alternate.push((path.score, path.text));
                }
            }
        }
    }
    merge(original, touch, alternate)
}

// 漏按和连按原有的三条都留在两页内。其他读法只补空位，不单凭次优路径抢走首项。
fn merge(original: Scores, mut touch: Scores, alternate: Scores) -> Vec<String> {
    let mut rows = best(original, 3);
    let reserved = rows.len();
    let lead = touch
        .iter()
        .min_by(|a, b| b.0.total_cmp(&a.0))
        .filter(|(score, _)| rows.first().is_some_and(|(first, _)| score > first))
        .map(|(_, word)| word.clone());
    touch.extend(alternate);
    touch.retain(|(_, word)| !rows.iter().any(|(_, old)| old == word));
    rows.extend(best(touch, 6 - reserved));
    let fixed = usize::from(reserved > 0);
    rows[fixed..].sort_by(|a, b| b.0.total_cmp(&a.0));
    if let Some(lead) = lead
        && rows.get(1).is_some_and(|(_, text)| *text == lead)
    {
        rows.swap(0, 1);
    }
    rows.into_iter().map(|(_, text)| text).collect()
}

/// 同码整句。模型与词频分数不可直接比较，按名次交替取。显示端在字形转换和去重后取前三条。
pub fn alternatives(engine: &Engine, keys: &str, cancelled: impl Fn() -> bool) -> Vec<String> {
    editable_alternatives(engine, keys, "", cancelled).0
}

/// 与整句备选共用同一次模型搜索，第二项按首选字符位置给出可替换的原文整句。
pub fn editable_alternatives(
    engine: &Engine,
    keys: &str,
    first: &str,
    cancelled: impl Fn() -> bool,
) -> (Vec<String>, nine_key::Edits) {
    if !eligible(keys) || cancelled() {
        return (Vec::new(), nine_key::Edits::default());
    }
    let model = full_paths(engine, keys, &mut SpanCache::default());
    if cancelled() {
        return (Vec::new(), nine_key::Edits::default());
    }
    let freq = paths_with_model(engine, keys, &NoLanguageModel, &mut SpanCache::default());
    let mut results = Vec::new();
    for i in 0..model.len().max(freq.len()) {
        for path in [model.get(i), freq.get(i)].into_iter().flatten() {
            if allowed(engine, &path.text) && !results.contains(&path.text) {
                results.push(path.text.clone());
            }
        }
    }
    let mut changes = nine_key::Edits::default();
    for path in model.iter().chain(&freq) {
        changes.remember(path);
    }
    changes.rows = nine_key::replacement::choices(engine, &model, &mut changes, first, cancelled);
    (results, changes)
}

/// 只找完整音节的整句路径。不同词库或模型不能共用缓存。
pub fn full_paths(engine: &Engine, keys: &str, cache: &mut SpanCache) -> Vec<Conversion> {
    paths_with_model(engine, keys, engine.language_model(), cache)
}

fn paths_with_model(
    engine: &Engine,
    keys: &str,
    model: &dyn LanguageModel,
    cache: &mut SpanCache,
) -> Vec<Conversion> {
    let (lattice, tail) = nine_key::lattice(keys, Keypad::Nine);
    if !tail.is_empty() || !lattice.has_complete_path() {
        return Vec::new();
    }
    let syllables: Vec<_> = lattice
        .edges()
        .iter()
        .enumerate()
        .map(|(start, row)| {
            row.iter()
                .filter(|edge| edge.position.complete)
                .map(|edge| {
                    (
                        edge.next,
                        nine_key::complete_syllables(&keys[start..edge.next], Keypad::Nine),
                    )
                })
                .collect::<Vec<_>>()
        })
        .collect();
    let graph: Vec<_> = syllables
        .iter()
        .map(|row| {
            row.iter()
                .filter(|(_, list)| !list.is_empty())
                .map(|(end, list)| LatticeEdge {
                    to: *end,
                    patterns: list.iter().map(|s| SyllablePattern::complete(s)).collect(),
                    penalty: 0.0,
                    aux: None,
                })
                .collect::<Vec<_>>()
        })
        .collect();
    let dicts = std::iter::once(engine.dictionary())
        .chain(engine.extra_dictionaries())
        .collect::<Vec<_>>();
    let input = SearchInput::new(&dicts, model, Personal::NONE, |_| 0, |_, _| 0.0);
    convert_lattice_paths(&input, &graph, 16, 5, cache)
        .into_iter()
        .filter(|c| {
            !c.has_placeholder()
                && c.syllables
                    .iter()
                    .flat_map(|s| s.chars())
                    .map(|ch| Keypad::Nine.code_of(ch))
                    .eq(keys.chars().map(Some))
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn alternatives_only_use_exact_keys_and_respect_blocking() {
        let mut engine = Engine::new(
            qingjian_dictionary::Dictionary::parse("你好\tni hao\t12000\n你号\tni hao\t5000\n")
                .unwrap(),
        );
        assert_eq!(alternatives(&engine, "64426", || false), ["你好", "你号"]);
        for keys in ["6426", "644426", "64'426", "ni426"] {
            assert!(alternatives(&engine, keys, || false).is_empty());
        }
        assert!(alternatives(&engine, "64426", || true).is_empty());
        engine.set_blocked_words(vec!["好".into()]);
        assert_eq!(alternatives(&engine, "64426", || false), ["你号"]);
    }

    #[test]
    fn missing_and_repeated_keys_produce_only_complete_unblocked_words() {
        let mut engine =
            Engine::new(qingjian_dictionary::Dictionary::parse("你好\tni hao\t12000\n").unwrap());
        let mut cache = SpanCache::default();
        for keys in ["6426", "644426"] {
            let words = scored(&engine, keys, &mut cache, || false);
            assert_eq!(words.len(), 1);
            assert_eq!(words[0].1, "你好");
        }
        assert!(scored(&engine, "6426", &mut cache, || true).is_empty());
        engine.set_blocked_words(vec!["好".into()]);
        assert!(scored(&engine, "6426", &mut cache, || false).is_empty());
    }

    #[test]
    fn touch_changes_are_single_and_do_not_cross_rows() {
        assert_eq!(neighbors(b'2').collect::<Vec<_>>(), b"35");
        assert_eq!(neighbors(b'4').collect::<Vec<_>>(), b"57");
        assert_eq!(neighbors(b'5').collect::<Vec<_>>(), b"2468");
        assert_eq!(neighbors(b'6').collect::<Vec<_>>(), b"359");
        assert!(touch_edits("64'2").is_empty());
        assert!(!touch_edits("66").contains("66"));
        assert!(touch_edits("26").contains("62"));
        assert!(!touch_edits("26").contains("59"));
    }

    #[test]
    fn all_four_repairs_respect_cancellation_and_blocked_words() {
        let mut engine =
            Engine::new(qingjian_dictionary::Dictionary::parse("你好\tni hao\t12000\n").unwrap());
        for keys in ["6426", "644426", "65426", "64246"] {
            assert_eq!(suggest(&engine, keys, || false), ["你好"]);
        }
        assert!(suggest(&engine, "65426", || true).is_empty());
        engine.set_blocked_words(vec!["好".into()]);
        assert!(suggest(&engine, "64246", || false).is_empty());
    }

    #[test]
    fn six_distinct_results_preserve_old_choices_and_protect_the_top_two() {
        let old = vec![(5., "甲".into()), (2., "乙".into()), (1., "丙".into())];
        let new = vec![
            (9., "丁".into()),
            (8., "丁".into()),
            (6., "戊".into()),
            (4., "己".into()),
        ];
        let other = vec![(8., "乙".into()), (7., "庚".into())];
        assert_eq!(
            merge(old.clone(), new, other),
            ["丁", "甲", "庚", "戊", "乙", "丙"]
        );
        assert_eq!(
            merge(old, vec![(5., "丁".into())], vec![]),
            ["甲", "丁", "乙", "丙"]
        );
        assert!(merge(vec![], vec![], vec![]).is_empty());
    }

    #[test]
    fn only_insert_one_key_or_undo_a_repeat() {
        let variants = edits("644");
        assert!(variants.contains("64"));
        assert!(variants.contains("6424"));
        assert!(!variants.contains("44"));
        assert_eq!(variants.len(), 30);
        assert!(edits("64").iter().all(|v| v.len() == 3));
        for invalid in ["", "2", "ni", "你", "64'42", "640", &"6".repeat(49)] {
            assert!(edits(invalid).is_empty());
        }
    }
}
