//! 在人工给定的末两词上，对比当前单词联想和由相同模型连续走两步的短语联想。
use qingjian_core::Engine;

const CONTEXTS: &[(&str, &str, &str)] = &[
    ("我", "马上", "就到"),
    ("今天", "晚上", "见"),
    ("明天", "早上", "好"),
    ("我们", "一起", "去吃饭"),
    ("你", "什么", "时候"),
    ("我", "现在", "在家"),
    ("你", "今天", "有空吗"),
    ("路上", "注意", "安全"),
    ("到家", "了", "告诉我"),
    ("稍等", "一下", "我看看"),
    ("我", "有点", "事情"),
    ("你", "在哪", "里"),
    ("下班", "以后", "一起走"),
    ("麻烦", "你", "了"),
    ("记得", "带", "雨伞"),
    ("回头", "再", "聊"),
];

pub(super) fn run(engine: &mut Engine) {
    println!("context\tgoal\tcurrent8\tcontext8\tpairs8");
    for &(a, b, goal) in CONTEXTS {
        engine.clear();
        engine.break_chain();
        engine.commit_follow_up(a);
        engine.commit_follow_up(b);
        let single = engine.follow_ups(8);
        let lm = engine.language_model();
        let mut ranked = Vec::new();
        let mut pairs = Vec::new();
        for word in engine.follow_ups(32) {
            let Some(p) = lm.log_prob_trigram(Some(a), Some(b), &word) else {
                continue;
            };
            for next in lm.successors(&word, 16) {
                if word.chars().count() + next.chars().count() > 4
                    || !next.chars().all(|c| ('一'..='龥').contains(&c))
                {
                    continue;
                }
                if let Some(q) = lm.log_prob_trigram(Some(b), Some(&word), &next) {
                    pairs.push((p + q, format!("{word}{next}")));
                }
            }
            ranked.push((p, word));
        }
        println!(
            "{a}{b}\t{goal}\t{}\t{}\t{}",
            single.join("|"),
            top(ranked),
            top(pairs)
        );
    }
}

fn top(mut items: Vec<(f64, String)>) -> String {
    items.sort_by(|a, b| b.0.total_cmp(&a.0));
    let mut out = Vec::new();
    for (_, value) in items {
        if !out.contains(&value) {
            out.push(value);
        }
        if out.len() == 8 {
            break;
        }
    }
    out.join("|")
}
