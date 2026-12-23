//! 九键整句的末尾和句中备选。只比较完整读法，领先词、手动选词和半截拼音保留原顺序。
use crate::engine::{Engine, Learner, SENTENCE_CANDIDATES};
use crate::sentence::{Construction, Conversion, LanguageModel};

use super::context::Prefix;
use super::{collocation, dialogue, intent, usage};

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

/// 首位只比较完整读法。句中歧义需要局部证据，明显的句尾搭配也可以跨切分竞争。
fn reorder(model: &dyn LanguageModel, paths: &mut [Conversion], prefix: Option<&Prefix<'_>>) {
    let (first, rest) = paths.split_first_mut().expect("non-empty sentence paths");
    let ending = |p: &Conversion| {
        let mut words = p.words.iter().rev();
        let last = &words.next()?.text;
        let before = &words.next()?.text;
        model.log_prob_trigram(Some(before), Some(last), "</s>")
    };
    let hint = |p: &Conversion| {
        dialogue::ending(model, p).max(usage::support(prefix.map_or("", Prefix::previous), &p.text))
    };
    let support = |p: &Conversion| {
        let opening = prefix.map_or(0.0, |ctx| {
            ctx.continuation_bonus(&p.words[0].text, &p.words[1].text)
        });
        opening.max(collocation::support(model, p))
    };
    let base = ending(first);
    let mut best = first.score
        + support(first)
            .max(hint(first))
            .max(intent::support(&first.text));
    let mut winner = 0;
    for (i, p) in rest.iter_mut().enumerate() {
        let gain = ending(p).zip(base).map_or(0.0, |(end, base)| end - base);
        let cue = intent::support(&p.text);
        let local = hint(p).max(cue);
        let same_length = p.syllables.len() == first.syllables.len();
        // 短句尾可能被切成字数不同的词。只有相同起始词、强搭配且分差很小时跨长度竞争。
        let same_start = p.words.first() == first.words.first();
        let short_ending = same_start
            && p.syllables.len().abs_diff(first.syllables.len()) == 1
            && cue >= 2.5
            && first.score - p.score <= 1.5;
        if same_length || short_ending {
            let mut score = p.score;
            if nearby(&first.text, &p.text) {
                score += support(p).max(local);
            } else if same_start || cue >= 4.0 {
                score += cue;
            }
            if same_length && same_start && gain >= 0.5 {
                score += (gain * 0.5).min(1.5);
            }
            if score > best {
                winner = i + 1;
                best = score;
            }
        }
        // 末词罕见时，保留有明确搭配的解释作为备选。普通路径沿用收尾分。
        let extra = (gain * 0.5).clamp(-3.0, 1.5) + local;
        p.score += if cue > 0.0 { extra.max(cue) } else { extra };
    }
    paths[..=winner].rotate_right(1);
}

impl Engine {
    fn chosen_sentence(&self, p: &Conversion) -> bool {
        self.learner.has_choices() && self.learner.choice_weight(&p.syllables.concat(), &p.text) > 0
    }

    /// 跨词搭配最多占一个名额。时间加动作可能与一个短词同码，交通动作也常有多个合理解释。
    pub(super) fn include_construction(
        &self,
        keys: &str,
        paths: &mut Vec<Conversion>,
        construction: Construction,
        min_syllables: usize,
    ) {
        let Some(first) = paths.first() else { return };
        let alt = construction.path;
        if first.text == alt.text
            || alt.syllables.len() < min_syllables
            || !self.matches_reading(keys, &first.syllables)
            || !self.matches_reading(keys, &alt.syllables)
            || self.blocked.iter().any(|word| alt.text.contains(word))
        {
            return;
        }
        let gap = first.score - alt.score;
        let known = |p: &Conversion| self.chosen_sentence(p);
        let ambiguous = construction.ambiguous
            || first
                .text
                .split_once("那个")
                .is_some_and(|parts| alt.text.split_once("哪个") == Some(parts));
        let promote = !known(first)
            && (known(&alt)
                || (!ambiguous
                    && gap <= 9.0
                    && first.syllables.len().abs_diff(alt.syllables.len()) <= 1));
        if let Some(i) = paths.iter().position(|p| p.text == alt.text) {
            if promote {
                paths[..=i].rotate_right(1);
            }
            return;
        }
        if gap > 18.0 || (paths.len() == SENTENCE_CANDIDATES && paths.last().is_some_and(known)) {
            return;
        }
        // 保留「打车」「搭车」的原顺序。差距较大时仅补最后一格。
        let index = if promote {
            0
        } else if gap > 9.0 {
            2.min(paths.len())
        } else {
            1
        };
        paths.insert(index, alt);
        paths.truncate(SENTENCE_CANDIDATES);
    }

    pub(super) fn order_nine_sentences(
        &self,
        keys: &str,
        paths: &mut Vec<Conversion>,
        prefix: Option<&Prefix<'_>>,
        min_syllables: usize,
    ) {
        let Some(lead) = paths.first() else { return };
        let valid = |p: &Conversion| {
            p.word_count() >= 2
                && !p.has_placeholder()
                && self.matches_reading(keys, &p.syllables)
                && !self.blocked.iter().any(|word| p.text.contains(word))
        };
        // 只在补全与完整读法的起始词相同、分差很小时优先显示完整读法。
        // 无可靠整句时保留半截拼音原有的补全结果。
        if !self.matches_reading(keys, &lead.syllables) {
            if self.chosen_sentence(lead) {
                paths.truncate(1);
                return;
            }
            let completion = paths.remove(0);
            paths.retain(|p| {
                p.score >= completion.score - 1.5
                    && p.words.first() == completion.words.first()
                    && p.syllables.len() >= min_syllables
                    && valid(p)
            });
            if paths.is_empty() {
                paths.push(completion);
                return;
            }
        } else {
            paths.retain(valid);
        }
        let Some(first) = paths.first() else { return };
        let protected = self.chosen_sentence(first);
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
            // 最后一格先保留搭配明确的备选，其次再考虑不同位置的歧义。
            let different = |p: &Conversion| same_tail(p) != second;
            let preferred = paths[2..].iter().position(|p| {
                intent::support(&p.text) >= 4.0 || dialogue::ending(&*self.language_model, p) >= 3.0
            });
            // 前两项在同一位置变字时，优先补同一读音下不同词界的解释。
            let recut = |p: &Conversion| {
                second
                    && same_tail(p)
                    && p.syllables == paths[0].syllables
                    && p.words
                        .iter()
                        .map(|w| w.syllables.len())
                        .ne(paths[0].words.iter().map(|w| w.syllables.len()))
                    && nearby(&paths[0].text, &p.text)
            };
            if let Some(i) = preferred
                .or_else(|| paths[2..].iter().position(recut))
                .or_else(|| paths[2..].iter().position(different))
            {
                paths.swap(2, i + 2);
            }
        }
        paths.truncate(SENTENCE_CANDIDATES);
    }
}
