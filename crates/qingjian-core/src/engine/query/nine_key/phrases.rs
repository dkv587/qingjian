//! 九键整句的末尾和句中备选。只比较完整读法，领先词、手动选词和半截拼音保留原顺序。
use crate::engine::{Engine, Learner, SENTENCE_CANDIDATES};
use crate::sentence::{Conversion, LanguageModel};

use super::collocation;
use super::context::Prefix;

/// 局部搭配只能改动一处，且最多改两个连续的字。
fn nearby(original: &str, candidate: &str) -> bool {
    if original.chars().count() != candidate.chars().count() {
        return false;
    }
    let mut differences = original
        .chars()
        .zip(candidate.chars())
        .enumerate()
        .filter_map(|(at, (a, b))| (a != b).then_some(at));
    let Some(first) = differences.next() else {
        return true;
    };
    differences.all(|at| at == first + 1)
}

/// 首位只允许有明确依据的同音节数路径竞争。备选可以照顾自然的停顿，
/// 但不要因为用户还没打完一句话就降低原首选的得分。
fn reorder(model: &dyn LanguageModel, paths: &mut [Conversion], prefix: Option<&Prefix<'_>>) {
    let (first, rest) = paths.split_first_mut().expect("non-empty sentence paths");
    let ending = |p: &Conversion| {
        let mut words = p.words.iter().rev();
        let last = &words.next()?.text;
        let before = &words.next()?.text;
        model.log_prob_trigram(Some(before), Some(last), "</s>")
    };
    let support = |p: &Conversion| {
        let opening = prefix.map_or(0.0, |ctx| {
            ctx.continuation_bonus(&p.words[0].text, &p.words[1].text)
        });
        opening.max(collocation::support(model, p))
    };
    let base = ending(first);
    let mut best = first.score + support(first);
    let mut winner = 0;
    for (i, p) in rest.iter_mut().enumerate() {
        let gain = ending(p).zip(base).map_or(0.0, |(end, base)| end - base);
        if p.syllables.len() == first.syllables.len() {
            let mut score = p.score;
            if nearby(&first.text, &p.text) {
                score += support(p);
            }
            if p.words.first() == first.words.first() && gain >= 0.5 {
                score += (gain * 0.5).min(1.5);
            }
            if score > best {
                winner = i + 1;
                best = score;
            }
        }
        p.score += (gain * 0.5).clamp(-3.0, 1.5);
    }
    paths[..=winner].rotate_right(1);
}

impl Engine {
    pub(super) fn order_nine_sentences(
        &self,
        keys: &str,
        paths: &mut Vec<Conversion>,
        prefix: Option<&Prefix<'_>>,
    ) {
        paths.retain(|p| {
            p.word_count() >= 2
                && !p.has_placeholder()
                && self.matches_reading(keys, &p.syllables)
                && !self.blocked.iter().any(|word| p.text.contains(word))
        });
        let Some(first) = paths.first() else { return };
        let protected = self.learner.has_choices()
            && self
                .learner
                .choice_weight(&first.syllables.concat(), &first.text)
                > 0;
        if !protected && paths.len() > 1 {
            reorder(&*self.language_model, paths, prefix);
        }
        paths[1..].sort_by(|a, b| b.score.total_cmp(&a.score));
        // 路径只有少数几条。倒序删除重复文本，无需拷贝句子。
        for at in (1..paths.len()).rev() {
            if paths[..at].iter().any(|p| p.text == paths[at].text) {
                paths.remove(at);
            }
        }
        // 备选分别照顾句中和句尾的歧义，避免三条全在同一个地方变字。
        if paths.len() > SENTENCE_CANDIDATES {
            let same_tail = |p: &Conversion| p.words.last() == paths[0].words.last();
            let second = same_tail(&paths[1]);
            if let Some(i) = paths[2..].iter().position(|p| same_tail(p) != second) {
                paths.swap(2, i + 2);
            }
        }
        paths.truncate(SENTENCE_CANDIDATES);
    }
}
