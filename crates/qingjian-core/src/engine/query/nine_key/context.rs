//! 九键只使用连续上屏的汉字词。模型有时把搭配收成一个整词，分开查二元转移会漏掉。
use crate::engine::Engine;
use crate::nine_key::Keypad;
use crate::sentence::{Context, LanguageModel, is_han};

pub(super) struct Prefix<'a> {
    model: &'a dyn LanguageModel,

    context: Context<'a>,

    previous: &'a str,

    base: Option<f64>,

    modifier: Option<&'a str>,

    combined: Option<(String, f64)>,
}

impl Engine {
    /// 应用已回报光标位置。仅核对前文，不从编辑框取词学习，也不丢弃退格重选的记录。
    pub fn verify_nine_context(&mut self, before: &str) {
        if !self.nine_key
            || self.keypad() != Keypad::Nine
            || !self.composition.is_empty()
            || self.is_private()
        {
            return;
        }
        let context = self.chain.context();
        let Some(previous) = context.previous else {
            return;
        };
        let matches = |tail: &str, word: &str| {
            tail.ends_with(word) || tail.ends_with(&self.traditional.convert(word))
        };
        let prefix = before
            .strip_suffix(previous)
            .or_else(|| before.strip_suffix(&self.traditional.convert(previous)));
        if prefix.is_none_or(|s| context.earlier.is_some_and(|earlier| !matches(s, earlier))) {
            self.chain.reset();
        }
    }

    pub(super) fn plain_nine_input(&self, keys: &str) -> bool {
        self.keypad() == Keypad::Nine
            && self.composition.text() == keys
            && !self.composition.single_chars()
            && self.held.is_empty()
            && self.aux_filter().is_none()
            && !self.fuzzy.any()
            && keys.bytes().all(|b| (b'2'..=b'9').contains(&b))
    }

    pub(super) fn nine_context_word(&self, word: &str) -> bool {
        !word.is_empty()
            && word.len() <= 24
            && word.chars().all(is_han)
            && !self.is_contact(word)
            && !self.blocked.iter().any(|v| word.contains(v))
    }

    pub(super) fn nine_context(&self) -> Option<Prefix<'_>> {
        if self.is_private() || self.language_model.is_empty() {
            return None;
        }
        let mut context = self.chain.context();
        let valid = |s: &str| self.nine_context_word(s);
        let previous = context.previous.filter(|s| valid(s))?;
        context.earlier = context.earlier.filter(|s| valid(s));
        let model = &*self.language_model;
        // 「难忘的」这类前词有时没作为整词收录。只借已上屏、同样合规的修饰语。
        let modifier = previous
            .strip_suffix('的')
            .and_then(|stem| {
                if stem.is_empty() {
                    context.earlier
                } else {
                    Some(stem)
                }
            })
            .filter(|stem| {
                stem.chars().count() >= 2 && valid(stem) && model.log_prob(None, stem).is_some()
            });
        let base = model.log_prob(None, previous);
        let combined = context.earlier.and_then(|earlier| {
            let pair = format!("{earlier}{previous}");
            if !valid(&pair) {
                return None;
            }
            let score = model.log_prob(None, &pair)?;
            Some((pair, score))
        });
        if base.is_none() && modifier.is_none() && combined.is_none() {
            return None;
        }
        Some(Prefix {
            modifier,
            model,
            context,
            previous,
            base,
            combined,
        })
    }
}

impl Prefix<'_> {
    /// 只有「前词+候选」在本地模型里整体出现且优于分开解释时才加分。
    fn joined_bonus(&self, word: &str, conditional: f64) -> f64 {
        if word.len() > 24 || !word.chars().all(is_han) {
            return 0.0;
        }
        let gain = |prefix: &str, base: f64| {
            self.model
                .log_prob(None, &format!("{prefix}{word}"))
                .map_or(0.0, |joined| {
                    ((joined - base - conditional) * 0.72).clamp(0.0, 5.4)
                })
        };
        let bonus = self.base.map_or(0.0, |base| gain(self.previous, base));
        self.combined
            .as_ref()
            .map_or(bonus, |(p, base)| bonus.max(gain(p, *base)))
    }

    /// 前两词也可能合成一个更具体的语境，如「我们」和「一起」。只补相对句首
    /// 和原转移都有明确提升的部分，与整词搭配取最大值，不重复加分。
    fn linked_bonus(&self, word: &str, conditional: f64, start: f64) -> f64 {
        let linked = self
            .modifier
            .or_else(|| self.combined.as_ref().map(|(pair, _)| pair.as_str()));
        let gain = linked
            .and_then(|left| self.model.log_prob(Some(left), word))
            .map_or(0.0, |next| {
                ((next - start.max(conditional) - 1.0) * 0.6).clamp(0.0, 2.5)
            });
        self.joined_bonus(word, conditional).max(gain)
    }

    pub(super) fn word_bonus(&self, word: &str, conditional: f64) -> f64 {
        let Some(start) = self.model.log_prob(None, word) else {
            return self.joined_bonus(word, conditional);
        };
        let bonus = self.linked_bonus(word, conditional, start);
        // 整词本身就是强接续、且模型认为可以在此收尾时，保留它相对合并词的优势。
        if conditional - start > 1.5
            && let Some(end) = self
                .model
                .log_prob_trigram(Some(self.previous), Some(word), "</s>")
        {
            return bonus.max((end + 2.0).clamp(0.0, 0.75));
        }
        bonus
    }

    pub(super) fn previous(&self) -> &str {
        self.previous
    }

    /// 有些补充词不在模型词表，但前文接首字、首字接末字均有明确搭配。
    /// 两段都优于各自的句首概率，且能自然收尾时，才允许把它作为备选。
    pub(super) fn split_support(&self, word: &str) -> Option<f64> {
        let mut chars = word.chars();
        let first = chars.next()?;
        let last = chars.next()?;
        if chars.next().is_some()
            || !is_han(first)
            || !is_han(last)
            || self.model.log_prob(None, word).is_some()
        {
            return None;
        }
        let (left, right) = word.split_at(first.len_utf8());
        let a =
            self.model.log_prob(Some(self.previous), left)? - self.model.log_prob(None, left)?;
        if a < 1.5 {
            return None;
        }
        let b = self.model.log_prob(Some(left), right)? - self.model.log_prob(None, right)?;
        let end = self
            .model
            .log_prob_trigram(Some(left), Some(right), "</s>")?;
        (b >= 1.5 && end > -2.5).then_some(a.min(b) + end)
    }

    /// 连打多词时，前文和首词可能合成模型里的一个词。只补第二词相对原转移的正增益。
    pub(super) fn continuation_bonus(&self, first: &str, second: &str) -> f64 {
        if first.chars().count() != 1 || !first.chars().chain(second.chars()).all(is_han) {
            return 0.0;
        }
        let pair = format!("{}{first}", self.previous);
        if self.model.log_prob(None, &pair).is_none() {
            return 0.0;
        }
        let next = |p: &str| self.model.log_prob(Some(p), second);
        next(&pair)
            .zip(next(first))
            .map_or(0.0, |(combined, old)| (combined - old).clamp(0.0, 1.25))
    }

    /// 词图原来按句首计算首词。只补差值，避免重复计算词频，且限制上文的影响。
    pub(super) fn initial_bonus(&self, word: &str) -> f64 {
        let Some(start) = self.model.log_prob(None, word) else {
            return 0.0;
        };
        let Some(conditional) =
            self.model
                .log_prob_trigram(self.context.earlier, self.context.previous, word)
        else {
            return 0.0;
        };
        (conditional - start + self.linked_bonus(word, conditional, start)).clamp(-1.0, 2.0)
    }
}
