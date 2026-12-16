//! 增强档用已有声调表生成仅相差一个字的三、四字词。原词在词表、候选接近或得分差不够时不动。

use crate::sentence::{LanguageModel, is_han};
use crate::zhuyin::tone::homophones;

use super::{improvement, sensitive};

pub(super) fn replacement(
    left: &str,
    right: &str,
    model: &dyn LanguageModel,
    checks: &mut usize,
) -> Option<(usize, String)> {
    let mut word: Vec<_> = right
        .chars()
        .take(4)
        .take_while(|&c| is_han(c) && !sensitive(c))
        .collect();
    if word.len() < 3 || left.ends_with(['姓', '叫']) {
        return None;
    }
    let mut best = None;
    let (mut top, mut second) = (0.0, 0.0);
    while word.len() >= 3 {
        let source: String = word.iter().collect();
        if model.log_prob(None, &source).is_some() {
            break;
        }
        let tail = &right[source.len()..];
        for index in 0..word.len() {
            let c = word[index];
            for &alt in homophones(c) {
                if alt == c || sensitive(alt) {
                    continue;
                }
                word[index] = alt;
                let target: String = word.iter().collect();
                word[index] = c;
                if model.log_prob(None, &target).is_none() {
                    continue;
                }
                if *checks >= 16 {
                    return None;
                }
                *checks += 1;
                let Some(gain) = improvement(left, tail, &source, &target, model) else {
                    continue;
                };
                if gain > top {
                    second = top;
                    top = gain;
                    best = Some((source.len(), target));
                } else {
                    second = second.max(gain);
                }
            }
        }
        word.pop();
    }
    best.filter(|_| top >= 9.0 && top - second >= 3.0)
}
