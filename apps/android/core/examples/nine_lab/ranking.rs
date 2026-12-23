//! --ranking 逐键走 Android 会话，输出每次查询的耗时及最终候选，用固定离线样例对照。
use std::time::Instant;

use super::{GROUPS, codes, rank};
use qingjian_android::Session;

pub(super) fn run(session: &mut Session) {
    for key in "64426".chars() {
        session.push(key);
    }
    println!("group\tgoal\tkeys\trank\tfirst\tfirst5\tus");
    let holdout = std::env::args().any(|a| a == "--holdout");
    let spoken = std::env::args().any(|a| a == "--spoken");
    let intent = std::env::args().any(|a| a == "--intent");
    let pairs = std::env::args().any(|a| a == "--pairs");
    for (group, cases) in GROUPS.into_iter().chain([
        ("errands", include_str!("errands.tsv")),
        ("short", include_str!("short.tsv")),
        ("holdout", include_str!("holdout.tsv")),
        ("pairs", include_str!("pairs.tsv")),
        ("intent", include_str!("intent.tsv")),
        ("spoken", include_str!("spoken.tsv")),
    ]) {
        if (group == "spoken") != spoken
            || (group == "holdout") != holdout
            || (group == "pairs") != pairs
            || (group == "intent") != intent
        {
            continue;
        }
        for line in cases.lines() {
            let (pinyin, goal) = line.split_once('\t').unwrap();
            let keys = codes(pinyin);
            session.reset();
            let mut times = Vec::with_capacity(keys.len());
            let mut frame = session.clear();
            for key in keys.chars() {
                let start = Instant::now();
                frame = session.push(key);
                times.push(start.elapsed().as_micros().to_string());
            }
            let words: Vec<_> = frame.candidates.into_iter().map(|c| c.text).collect();
            println!(
                "{group}\t{goal}\t{keys}\t{}\t{}\t{}\t{}",
                rank(&words, goal),
                words.first().map_or("", String::as_str),
                words[..words.len().min(5)].join("|"),
                times.join(",")
            );
        }
    }
}

/// 保留选择记录、断开输入链，检查前一次选词对同音句首的影响。
pub(super) fn sequence(session: &mut Session) {
    println!("commits\tgoal\trank\tfirst\tfirst5");
    for count in 0..=3 {
        if count > 0 {
            let rows = super::mobile(session, &codes("shoudaolexiexie"));
            let index = rows.iter().position(|word| word == "收到了谢谢").unwrap();
            assert_eq!(session.select(index).commit, "收到了谢谢");
        }
        for (spelling, goal) in [
            ("shoudaolebangzhu", "受到了帮助"),
            ("shoudaoleyingxiang", "受到了影响"),
            ("shoudaoleguli", "受到了鼓励"),
            ("shoudaolexiaoxi", "收到了消息"),
            ("shoudaoleliwu", "收到了礼物"),
            ("shoudaoleyoujian", "收到了邮件"),
        ] {
            let rows = super::mobile(session, &codes(spelling));
            println!(
                "{count}\t{goal}\t{}\t{}\t{}",
                rank(&rows, goal),
                rows[0],
                rows[..rows.len().min(5)].join("|")
            );
        }
    }
}

/// 主词库高频词。保留同码目标，避免只测每串数字最容易的一项。
pub(super) fn words(learned: bool) {
    use super::{DATA, engine, query};
    use qingjian_core::Learner;
    use qingjian_dictionary::Dictionary;
    use qingjian_learning::FrequencyLearner;
    use std::cmp::Reverse;
    use std::collections::BTreeSet;
    use std::path::Path;

    let path = if learned {
        "dicts/general.qj"
    } else {
        "dict.qj"
    };
    let dict = Dictionary::from_path(Path::new(DATA).join(path)).unwrap();
    let mut hits: Vec<_> = dict
        .entries()
        .filter(|h| {
            (2..=4).contains(&h.text.chars().count())
                && h.syllables()
                    .all(|s| s.bytes().all(|b| b.is_ascii_lowercase()))
        })
        .collect();
    hits.sort_by_key(|h| (Reverse(h.frequency), h.text, h.pinyin));
    let mut engine = engine(true, false);
    println!("goal\tkeys\trank\tfirst\tfirst5");
    // 固定词表与按键，模拟同一读音上连续两次选中一个补充词。冷启动结果另跑 --words。
    let mut seen = BTreeSet::new();
    let mut learner = FrequencyLearner::default();
    let inputs: Vec<_> = hits
        .iter()
        .filter_map(|hit| {
            let reading = hit.syllables().collect::<String>();
            let keys = codes(&reading);
            if learned {
                if !seen.insert(keys.clone()) {
                    return None;
                }
                for _ in 0..2 {
                    learner.record_choice(&reading, "", hit.text);
                }
            }
            Some((hit, keys))
        })
        .take(if learned { 500 } else { 4000 })
        .collect();
    if learned {
        engine = engine.with_learner(Box::new(learner));
    }
    for (hit, keys) in inputs {
        let words = query(&mut engine, &keys);
        println!(
            "{}\t{keys}\t{}\t{}\t{}",
            hit.text,
            rank(&words, hit.text),
            words.first().map_or("", String::as_str),
            words[..words.len().min(5)].join("|")
        );
    }
}
