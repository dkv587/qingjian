//! 九键近邻整句的局部搭配。量词或短助词隔开动宾时，三元词图很容易只剩高频词占优。
use crate::sentence::{Conversion, LanguageModel, is_han};

fn bridge(text: &str) -> bool {
    matches!(text, "一下" | "一下子" | "好" | "完" | "了")
        || matches!(
            text.strip_prefix('一').unwrap_or(text),
            "个" | "份" | "张" | "件" | "本" | "杯" | "条" | "次"
        )
}

/// 只取最强的一处，避免多切出几个单字就能靠累加超过原路径。
pub(super) fn support(model: &dyn LanguageModel, path: &Conversion) -> f64 {
    let mut best: f64 = 0.0;
    for (at, word) in path.words.iter().enumerate().skip(1) {
        let right = word.text.as_str();
        if word.syllables.len() > 3 || !right.chars().all(is_han) {
            continue;
        }
        let prev = &path.words[at - 1];
        let across = at >= 2 && bridge(&prev.text);
        if !across && word.syllables.len() != 2 {
            continue;
        }
        let left = if across { &path.words[at - 2] } else { prev };
        let Some((index, last)) = left.text.char_indices().next_back() else {
            continue;
        };
        if !is_han(last) || (across && index > 0) {
            continue;
        }
        let stem = &left.text[index..];
        let Some(base) = model.log_prob(None, right) else {
            continue;
        };
        // 词表里既有「记得带」也有「带雨伞」，还原被切到前一个词里的末字。
        if let Some(joined) = model.log_prob(None, &format!("{stem}{right}"))
            && let Some(start) = model.log_prob(None, stem)
        {
            let cap = if across { 2.4 } else { 1.5 };
            best = best.max(((joined - start - base) * 0.4).min(cap));
        }
        // 直接相邻时词图已经计算过转移，补偿小于中间隔有量词的情况。
        if index == 0
            && let Some(pair) = model.log_prob(Some(stem), right)
        {
            let scale = if across { 0.6 } else { 0.25 };
            best = best.max(((pair - base) * scale).min(1.8));
        }
    }
    best
}
