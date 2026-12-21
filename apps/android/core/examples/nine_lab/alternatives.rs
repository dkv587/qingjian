//! 九键整句备选。对比单独查看和占用手动纠错第三格，不改 Android 候选顺序。
use std::time::{Duration, Instant};

use qingjian_android::Session;
use qingjian_core::Engine;
use qingjian_core::nine_key::repair::{full_paths, suggest};
use qingjian_core::sentence::SpanCache;

use crate::{GROUPS, codes, mobile, rank, touch};

fn paths(engine: &Engine, keys: &str) -> Vec<String> {
    full_paths(engine, keys, &mut SpanCache::default())
        .into_iter()
        .map(|p| p.text)
        .collect()
}

// 两种打分的分数尺度不同，按名次交替选取，无需按样本调权重。
fn supplement(existing: &[String], a: &[String], b: &[String]) -> Vec<String> {
    let mut out = Vec::new();
    for i in 0..a.len().max(b.len()) {
        for text in [a.get(i), b.get(i)].into_iter().flatten() {
            if !existing.contains(text) && !out.contains(text) {
                out.push(text.clone());
            }
        }
    }
    out
}

pub(super) fn run(session: &mut Session, model: &Engine, frequency: &Engine, placement: bool) {
    println!(
        "group\tmode\tgoal\tkeys\tfirst\trank\tmodel\tfreq\tmixed\tmodel_rank\tfreq_rank\tmixed_rank\tms\trepair_rank\tinsert_rank\tconditional_rank\tdisagree"
    );
    for (group, cases) in GROUPS {
        for (seed, line) in cases.lines().enumerate() {
            let (letters, goal) = line.split_once('\t').unwrap();
            let keys = codes(letters);
            let mut inputs = vec![("clean", keys.clone())];
            if placement {
                inputs.extend(touch::examples(&keys, seed, group != "original"));
            }
            for (mode, keys) in inputs {
                let current = mobile(session, &keys);
                let start = Instant::now();
                let a = paths(model, &keys);
                let b = paths(frequency, &keys);
                let mixed = supplement(&current, &a, &b);
                let ms = start.elapsed().as_secs_f64() * 1000.;
                if mode == "clean" {
                    // 用两套独立引擎的实验结果校验手机实际使用的单引擎后台查询。
                    assert!(session.start_alternatives(), "{keys}");
                    let deadline = Instant::now() + Duration::from_secs(5);
                    let actual = loop {
                        if let Some(rows) = session.poll_repair() {
                            break rows;
                        }
                        assert!(Instant::now() < deadline, "timeout: {keys}");
                        std::thread::sleep(Duration::from_millis(2));
                    };
                    assert_eq!(actual, mixed[..mixed.len().min(3)], "{keys}");
                    session.cancel_repair();
                }
                let single = supplement(&current, &a, &[]);
                let plain = supplement(&current, &b, &[]);
                let disagree = matches!((a.first(), b.first()), (Some(x), Some(y)) if x != y);
                let placement_result = if placement {
                    let repair = suggest(model, &keys, || false);
                    let old = rank(&repair, goal);
                    let new = rank(&insert(&repair, &mixed), goal);
                    let conditional = if disagree { new } else { old };
                    format!("{old}\t{new}\t{conditional}")
                } else {
                    "\t\t".to_owned()
                };
                println!(
                    "{group}\t{mode}\t{goal}\t{keys}\t{}\t{}\t{}\t{}\t{}\t{}\t{}\t{}\t{ms:.3}\t{placement_result}\t{disagree}",
                    current.first().map_or("", String::as_str),
                    rank(&current, goal),
                    single.join("|"),
                    plain.join("|"),
                    mixed.join("|"),
                    rank(&single, goal),
                    rank(&plain, goal),
                    rank(&mixed, goal)
                );
            }
        }
    }
}

// 只让出第一屏最后一格，原第三项顺延。独立入口方案则不改原六条。
fn insert(repair: &[String], alternatives: &[String]) -> Vec<String> {
    let mut results = repair.to_vec();
    if let Some(item) = alternatives.iter().find(|item| !repair.contains(item)) {
        results.insert(results.len().min(2), item.clone());
        results.truncate(6);
    }
    results
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn insertion_keeps_the_first_two_and_skips_duplicates() {
        let old = ["甲", "乙", "丙", "丁", "戊", "己"].map(String::from);
        assert_eq!(insert(&old, &[]), old);
        let more = ["丁".into(), "庚".into()];
        assert_eq!(insert(&old, &more), ["甲", "乙", "庚", "丙", "丁", "戊"]);
        assert_eq!(insert(&[], &more), ["丁"]);
    }

    #[test]
    fn skip_existing_and_shared_results() {
        let current = ["甲".into(), "乙".into()];
        let a = ["甲".into(), "丙".into(), "丁".into()];
        let b = ["乙".into(), "丙".into(), "戊".into(), "己".into()];
        assert_eq!(supplement(&current, &a, &b), ["丙", "丁", "戊", "己"]);
        assert_eq!(supplement(&current, &[], &b), ["丙", "戊", "己"]);
    }
}
