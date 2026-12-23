//! 逐步上屏前文，再在同一输入链打九键。与无前文时按同样的键作对照。
use super::{codes, rank};
use qingjian_core::Engine;

pub(super) fn run(engine: &mut Engine) {
    println!("before\tgoal\tkeys\tplain_rank\trank\tplain\tfirst\tfirst5");
    let cases = if std::env::args().any(|a| a == "--usage") {
        include_str!("usage.tsv")
    } else if std::env::args().any(|a| a == "--holdout") {
        include_str!("contrast.tsv")
    } else {
        include_str!("context.tsv")
    };
    for line in cases.lines() {
        let mut fields = line.split('\t');
        let before = fields.next().unwrap();
        let keys = codes(fields.next().unwrap());
        let goal = fields.next().unwrap();
        let mut trial = |context: &str| {
            engine.clear();
            engine.break_chain();
            engine.history_mut().clear();
            for word in context.split_whitespace() {
                engine.commit_follow_up(word);
            }
            engine.set_input(&keys);
            engine
                .query()
                .unwrap()
                .candidates
                .items
                .into_iter()
                .map(|c| c.text)
                .take(60)
                .collect::<Vec<_>>()
        };
        let plain = trial("");
        let contextual = trial(before);
        println!(
            "{before}\t{goal}\t{keys}\t{}\t{}\t{}\t{}\t{}",
            rank(&plain, goal),
            rank(&contextual, goal),
            plain.first().map_or("", String::as_str),
            contextual.first().map_or("", String::as_str),
            contextual[..contextual.len().min(5)].join("|")
        );
    }
}
