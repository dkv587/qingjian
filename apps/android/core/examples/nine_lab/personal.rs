//! 同码词交替上屏。每组独立学习，交换强弱偏好再测一次。
use super::{codes, rank};
use qingjian_core::{Candidate, Engine};
use qingjian_learning::FrequencyLearner;

fn query(engine: &mut Engine, before: &str, keys: &str) -> Vec<Candidate> {
    engine.clear();
    engine.break_chain();
    engine.history_mut().clear();
    for word in before.split_whitespace() {
        engine.commit_follow_up(word);
    }
    engine.set_input(keys);
    engine.query().unwrap().candidates.items
}

fn pick(engine: &mut Engine, before: &str, word: &str, keys: &str) {
    let items = query(engine, before, keys);
    let chosen = items
        .iter()
        .find(|c| c.text == word)
        .unwrap_or_else(|| panic!("{before} {keys} 没有候选 {word}"));
    assert_eq!(engine.commit(chosen), word);
    assert!(engine.composition().is_empty());
}

pub(super) fn run(mut engine: Engine) {
    println!("keys\tcommon\tbefore\tgoal\tinitial\tonce\trank\tfirst\tother\tplain");
    for line in include_str!("personal.tsv").lines() {
        let fields: Vec<_> = line.split('\t').collect();
        let &[letters, a, first, b, second] = fields.as_slice() else {
            panic!("格式错误 {line}");
        };
        let keys = codes(letters);
        for (common, usual, before, goal) in [(a, first, b, second), (b, second, a, first)] {
            engine = engine.with_learner(Box::<FrequencyLearner>::default());
            for _ in 0..6 {
                pick(&mut engine, common, usual, &keys);
            }
            let initial = query(&mut engine, before, &keys)[0].text.clone();
            pick(&mut engine, before, goal, &keys);
            let once = query(&mut engine, before, &keys)[0].text.clone();
            pick(&mut engine, before, goal, &keys);
            let words = query(&mut engine, before, &keys)
                .into_iter()
                .map(|c| c.text)
                .collect::<Vec<_>>();
            println!(
                "{keys}\t{usual}\t{before}\t{goal}\t{initial}\t{once}\t{}\t{}\t{}\t{}",
                rank(&words, goal),
                words[0],
                query(&mut engine, common, &keys)[0].text,
                query(&mut engine, "", &keys)[0].text
            );
        }
    }
}
