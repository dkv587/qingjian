//! 离线听写的二次校对。只比较列出的易混词，不自由生成句子，也不改动数字、符号或拉丁字母。

mod homophone;
mod rules;
#[cfg(test)]
mod tests;

use crate::sentence::{LanguageModel, is_han, score_text_trigram};

/// 强度 1 只处理确定的错词，2、3 用静态模型复核易混词；0 或未知值原样返回。
pub fn correct_dictation(
    text: &str,
    level: u8,
    vocabulary: &str,
    model: &dyn LanguageModel,
) -> String {
    if !(1..=3).contains(&level) || text.len() > 8192 {
        return text.to_owned();
    }
    let vocabulary = if valid_dictation_vocabulary(vocabulary) {
        vocabulary
    } else {
        ""
    };
    let mut custom: Vec<_> = entries(vocabulary).collect();
    custom.sort_by_key(|(from, _)| std::cmp::Reverse(from.len()));
    // 自定义正词和已有的正确写法优先保护，包括从词中间开始的重叠命中。
    let mut protected = vec![false; text.len()];
    let mut custom_match = vec![false; text.len()];
    for &(term, word) in &custom {
        for (i, _) in text.match_indices(word) {
            protected[i..i + word.len()].fill(true);
        }
        for (i, _) in text.match_indices(term) {
            custom_match[i..i + term.len()].fill(true);
        }
    }
    let expand = level == 3 && !model.is_empty() && text.chars().count() <= 96;
    let mut out = String::with_capacity(text.len());
    let mut end = 0;
    let mut checks = 0;
    for (i, c) in text.char_indices() {
        if i < end {
            continue;
        }
        if !is_han(c) || protected[i] {
            out.push(c);
            continue;
        }
        let (left, right) = text.split_at(i);
        let eligible =
            |from: &str| right.starts_with(from) && !protected[i..i + from.len()].contains(&true);
        let change = custom
            .iter()
            .copied()
            .find(|(from, _)| eligible(from))
            .or_else(|| {
                rules::CLEAR.iter().copied().find(|(from, _)| {
                    eligible(from) && !custom_match[i..i + from.len()].contains(&true)
                })
            })
            .or_else(|| {
                if level < 2 || model.is_empty() || checks >= 16 {
                    return None;
                }
                let (from, to) = rules::proposal(left, right)?;
                if !eligible(from) || custom_match[i..i + from.len()].contains(&true) {
                    return None;
                }
                checks += 1;
                let gain = improvement(left, &right[from.len()..], from, to, model)?;
                (gain >= if level == 2 { 3.0 } else { 1.5 }).then_some((from, to))
            });
        if let Some((from, to)) = change {
            out.push_str(to);
            end = i + from.len();
        } else if expand
            && checks < 16
            && let Some((len, to)) = homophone::replacement(left, right, model, &mut checks)
            && !protected[i..i + len].contains(&true)
            && !custom_match[i..i + len].contains(&true)
        {
            out.push_str(&to);
            end = i + len;
        } else {
            out.push(c);
        }
    }
    out
}

// 只比较相同的局部上下文，遇到数字、标点即止。两边任一无法评分就保留原文。
fn improvement(
    left: &str,
    right: &str,
    from: &str,
    to: &str,
    model: &dyn LanguageModel,
) -> Option<f64> {
    let start = left
        .char_indices()
        .rev()
        .take(8)
        .take_while(|(_, c)| is_han(*c))
        .last()
        .map_or(left.len(), |(i, _)| i);
    let prefix = &left[start..];
    let suffix: String = right.chars().take(8).take_while(|c| is_han(*c)).collect();
    let score = |word: &str| score_text_trigram(&format!("{prefix}{word}{suffix}"), model);
    Some(score(to)? - score(from)?)
}

fn entries(input: &str) -> impl Iterator<Item = (&str, &str)> {
    input
        .split(['，', ',', '；', ';', '\n'])
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .take(65)
        .map(|term| {
            let (from, to) = term.split_once(['=', '＝']).unwrap_or((term, term));
            (from.trim(), to.trim())
        })
}

fn sensitive(c: char) -> bool {
    "零〇一二三四五六七八九十百千万亿两幺点年月日号时分秒元角块圆毛壹贰叁肆伍陆柒捌玖拾佰仟萬億"
        .contains(c)
}

fn safe_term(s: &str) -> bool {
    (2..=20).contains(&s.chars().count()) && s.chars().all(|c| is_han(c) && !sensitive(c))
}

/// 设置页保存前校验。允许单独写一个保护词，或指定“识别结果=正确写法”。
pub fn valid_dictation_vocabulary(input: &str) -> bool {
    if input.len() > 8192 {
        return false;
    }
    let mut seen = std::collections::HashSet::new();
    for (from, to) in entries(input) {
        let valid = if from == to {
            (2..=20).contains(&from.chars().count()) && from.chars().all(is_han)
        } else {
            safe_term(from) && safe_term(to)
        };
        if !valid || !seen.insert(from) || seen.len() > 64 {
            return false;
        }
    }
    true
}
